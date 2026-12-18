package ember.editor.browsersdt

import ember.editor.actions.ActionText
import ember.editor.core.*
import ember.editor.documentcontrol.{DocumentEditorView, ViewLayer}
import ember.editor.page.PageView
import ember.editor.sdt.*
import org.scalajs.dom

import scala.scalajs.js

/** The regions over one view of the editor.
  *
  *   - The region with the caret has a frame in every place it stands, with what it says as its
  *     name, so that an author sees what a change is about to change. Only where the layout says
  *     something of it: a page that is nothing but the rest looks like a document.
  *   - The rest has a line above it with its name, where the layout has more than the rest.
  *   - A region whose place was deleted is asked about in a bar below the document.
  */
private[browsersdt] final class RegionLayer(shown: DocumentEditorView, text: ActionText)
    extends ViewLayer(shown, "regions", "ember-region-layer"):

  PageStyles.install(owner)

  // ---------------------------------------------------------------------------------------------
  // The frames
  // ---------------------------------------------------------------------------------------------

  protected def draw(): Unit =
    root.replaceChildren()
    val page = session.document
    if available && page.contains(RegionRestNode.fixedId) then
      cutTo(visible, RegionLayer.Room)
      val around = page.childrenOf(page.rootId)
      if around.exists(_ != RegionRestNode.fixedId) then
        elementOf(RegionRestNode.fixedId).foreach(line)
      RegionNode.atCaret(page, session.selection).foreach { region =>
        val places = RegionPlaces.of(page).find(_.key == region.key)
        places.filter(_.state == RegionState.Placed).foreach { found =>
          val name = Some(found.words(page)).filter(_.nonEmpty).getOrElse(text("region-blank"))
          found.places.flatMap(elementOf).zipWithIndex.foreach { (element, at) =>
            frame(element, Option.when(at == 0 || found.places.length == 1)(name))
          }
        }
      }
    ask()

  private def frame(around: dom.Element, name: Option[String]): Unit =
    val box = around.getBoundingClientRect()
    // A hidden region has no box.
    if box.width > 0 || box.height > 0 then
      val edges = element("div", "ember-region-frame")
      place(edges, box.left - 3, box.top - 3)
      edges.style.width = s"${box.width + 6}px"
      edges.style.height = s"${box.height + 6}px"
      root.appendChild(edges)
      name.foreach { words =>
        val label = element("span", "ember-region-name")
        label.textContent = words
        place(label, box.left - 3, box.top - 3 - RegionLayer.Room)
        root.appendChild(label)
      }

  private def line(rest: dom.Element): Unit =
    val box = rest.getBoundingClientRect()
    if box.width > 0 then
      val rule = element("div", "ember-region-rest")
      rule.textContent = text("region-rest")
      place(rule, box.left, box.top - 1)
      rule.style.width = s"${box.width}px"
      root.appendChild(rule)

  // ---------------------------------------------------------------------------------------------
  // A region whose place is gone
  // ---------------------------------------------------------------------------------------------

  private var asked = Option.empty[(Vector[RegionKey], dom.HTMLElement)]
  private var kept  = false

  // The answer is about one edit.
  keep(session.onCommit(commit => if commit.documentChanged then kept = false))

  private def ask(): Unit =
    val keys = if available && !kept then ReturnedRegions.in(session) else Vector.empty
    if asked.map(_._1).getOrElse(Vector.empty) != keys then
      unask()
      if keys.nonEmpty then
        val names = keys.map(PageEditing.nameOf(session.document, _, text)).mkString(", ")
        val bar   = element("div", "ember-region-question")
        bar.setAttribute("role", "status")
        val words = element("span", "ember-region-question__text")
        words.textContent = text("region-returned", names)
        bar.appendChild(words)
        val delete = button("ember-region-question__button", text("region-returned-delete")) { () =>
          remove(keys)
        }
        delete.setAttribute("data-region-action", "delete")
        val keep = button("ember-region-question__button", text("region-returned-keep")) { () =>
          kept = true
          redraw()
          Right(())
        }
        keep.setAttribute("data-region-action", "keep")
        bar.appendChild(delete)
        bar.appendChild(keep)
        shown.container.appendChild(bar)
        asked = Some(keys -> bar)

  private def unask(): Unit =
    asked.foreach((_, bar) => if bar.parentNode != null then bar.parentNode.removeChild(bar))
    asked = None

  /** Deletes the regions, as one step with the edit that took their places. */
  private def remove(keys: Vector[RegionKey]): Either[EditorError, Unit] =
    keys.foldLeft[Either[EditorError, Unit]](Right(())) { (done, key) =>
      done.flatMap(_ =>
        session
          .dispatch(
            TransactionMeta
              .labelled(RegionCommands.Delete.name)
              .withHistory(HistoryPolicy.Merge)
          )(RegionCommands.Delete, key)
          .map(_ => ())
      )
    }

  // ---------------------------------------------------------------------------------------------
  // An input method
  // ---------------------------------------------------------------------------------------------

  // What it wrote into the layout becomes content when it is done: after the editor's own listener
  // took the text, which is on the same element.
  listen[dom.Event](surface, "compositionend", capture = false) { _ =>
    dom.window.setTimeout(
      () =>
        if !isDisposed && available && Regions.freeText(session.document).nonEmpty then
          session
            .dispatch(
              TransactionMeta
                .labelled(RegionCommands.Settle.name)
                .withHistory(HistoryPolicy.Merge)
            )(RegionCommands.Settle, ())
            .left
            .foreach(error => editor.announce(error.message)),
      0
    ): Unit
  }

  shown.view match
    case paged: PageView => keep(paged.onLayout(() => redraw()))
    case _               => ()

  redraw()

  override def dispose(): Unit =
    unask()
    super.dispose()

private[browsersdt] object RegionLayer:

  /** How much room a region's name takes above it, in pixels. */
  val Room: Double = 18
