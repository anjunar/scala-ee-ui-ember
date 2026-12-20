package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.Runtime
import ember.editor.actions.ActionText
import ember.editor.addin.{AddInHtml, PartNode, PartType}
import ember.editor.core.*
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorView, ViewLayer}
import ember.editor.html.RenderProfile
import ember.editor.input.WriteIntent
import ember.editor.page.PageView
import ember.editor.toolbar.ToolbarFailure
import ember.editor.ui.ViewPlace
import org.scalajs.dom

import scala.scalajs.js
import scala.util.control.NonFatal

/** The add-ins over one view of the editor: a click selects a part, the selected one has a frame
  * with its name, its settings and a delete button, a double click or Enter opens the settings, and
  * a pane stands beside the document.
  *
  * Nothing is written into the document's elements: the frame stands in a layer of the page's body
  * over them, clipped to what the editor shows.
  */
private[browseraddin] final class PartLayer(
    shown: DocumentEditorView,
    addIns: BrowserAddIns,
    editing: AddInEditing,
    state: AddInState,
    windows: PartWindows,
    text: ActionText
) extends ViewLayer(shown, "addins", "ember-part-layer"):

  AddInStyles.install(owner)

  private def selected: Option[PartNode] = PartContexts.selected(session)

  private def told(result: Either[EditorError, Unit]): Unit =
    result.left.foreach(error => editor.announce(error.message))

  // ---------------------------------------------------------------------------------------------
  // Selecting
  // ---------------------------------------------------------------------------------------------

  /** The part an element of the surface shows, if it shows one. What is in a part is inert, so an
    * event never comes from inside it.
    */
  private def partAt(target: dom.EventTarget): Option[PartNode] = target match
    case element: dom.Element =>
      Option(element.closest(s"[${AddInHtml.PartAttribute}]"))
        .filter(surface.contains)
        .flatMap(found => Option(found.getAttribute("data-ember-node")))
        .flatMap(id => session.document.node(NodeId(id)))
        .collect { case part: PartNode => part }
    case _ => None

  /** Selects a part as a node, in the document and in the browser: a selection the browser does not
    * hold would come back from it as a range.
    */
  private def select(id: NodeId): Unit =
    if !selected.exists(_.id == id) then
      session.update(_.select(NodeSelection(Set(id))): Unit): Unit
    focusDocument()

  private def focusDocument(): Unit =
    if !session.isDisposed then
      shown.selection.scope.focus()
      shown.selection.write(session.selection, WriteIntent.Explicit): Unit

  listen[dom.MouseEvent](surface, "mousedown", capture = true) { event =>
    if event.button == 0 && !event.shiftKey && available then
      partAt(event.target).foreach { part =>
        // The browser would put its caret beside the element, or into it.
        event.preventDefault()
        select(part.id)
      }
  }

  // A menu opened on a part is about the part: whoever shows one finds it selected.
  listen[dom.MouseEvent](surface, "contextmenu", capture = true) { event =>
    if available then partAt(event.target).foreach(part => select(part.id))
  }

  // A double click: the browser's own event, and two clicks within half a second, since Firefox may
  // tell of none where the press before it was taken.
  private var clicked = Option.empty[(NodeId, Double)]

  listen[dom.MouseEvent](surface, "click", capture = false) { event =>
    if event.button == 0 && available then
      val now = js.Date.now()
      partAt(event.target) match
        case Some(part) if clicked.exists((id, at) => id == part.id && now - at < 500) =>
          clicked = None
          activate(event, part)
        case found => clicked = found.map(_.id -> now)
  }

  listen[dom.MouseEvent](surface, "dblclick", capture = false) { event =>
    if event.button == 0 && available then partAt(event.target).foreach(activate(event, _))
  }

  private def activate(event: dom.Event, part: PartNode): Unit =
    event.preventDefault()
    if opened.isEmpty && formOf(part).isDefined then told(open(part.id))

  listen[dom.KeyboardEvent](surface, "keydown", capture = true) { event =>
    val plain = !event.shiftKey && !event.ctrlKey && !event.altKey && !event.metaKey
    if event.key == "Enter" && plain && available && !event.defaultPrevented then
      selected.filter(formOf(_).isDefined).foreach { part =>
        event.preventDefault()
        event.stopPropagation()
        told(open(part.id))
      }
  }

  // ---------------------------------------------------------------------------------------------
  // The settings
  // ---------------------------------------------------------------------------------------------

  // How the settings that are open are closed.
  private var opened = Option.empty[() => Unit]

  private def formOf(part: PartNode): Option[OpenForm[?]] = OpenForm.of(addIns, session, part)

  /** Opens the settings of a part: in the editor's inspector if it has one, else, and for a form
    * the application takes for itself, in a window of the application or in a dialog.
    */
  private def open(id: NodeId): Either[EditorError, Unit] =
    session.document.node(id).collect { case part: PartNode => part } match
      case None       => Left(ToolbarFailure(text("no-part")))
      case Some(part) =>
        formOf(part) match
          case None       => Left(ToolbarFailure(text("no-settings")))
          case Some(form) =>
            editor.inspector.filterNot(_ => windows.takes(form.form)) match
              case Some(inspector) =>
                if !selected.exists(_.id == id) then select(id)
                inspector.show(focus = true)
              case None => show(form, part)
            Right(())

  private def show[S](form: OpenForm[S], part: PartNode): Unit =
    closeSettings()
    val settings = new PartSettings[S](
      form.part,
      form.form,
      form.change(editor, text, part.id, _),
      () =>
        closeSettings()
        if !session.isDisposed then
          editor.refreshCommands()
          focusDocument()
    )
    try
      opened = editor.owner
        .flatMap(owner => windows.open(settings)(using owner))
        .orElse(Some(dialogOf(settings)))
    catch
      case NonFatal(error) =>
        settings.closed()
        editor.announce(text("not-available"))
        dom.console.error(s"The form of `${part.payload.key}` failed: $error")

  /** The settings in the editor's own dialog. */
  private def dialogOf(settings: PartSettings[?]): () => Unit =
    val host  = owner.createElement("div")
    val place = ViewPlace.of(host, editor.owner)
    val made  = new PartDialog(settings, text)
    val close = () =>
      made.hide()
      if made.isBound && !made.isDisposed then Runtime.unmount(made)
      place.dispose()
      Option(host.parentNode).foreach(_.removeChild(host)): Unit
    shown.container.appendChild(host)
    try
      place.mount(made): Unit
      made.show()
      close
    catch
      case NonFatal(error) =>
        close()
        throw error

  private def closeSettings(): Unit =
    opened.foreach { close =>
      opened = None
      close()
    }

  keep(state.settingsOpenWith(open))

  // ---------------------------------------------------------------------------------------------
  // The pane
  // ---------------------------------------------------------------------------------------------

  private var pane = Option.empty[(String, PaneFrame, ViewPlace, dom.Element)]

  private def showPane(): Unit =
    if pane.map(_._1) != state.pane then
      val focused = pane.exists(_._4.contains(owner.activeElement))
      closePane()
      for
        id    <- state.pane
        found <- editing.panes.collectFirst { case (`id`, found) => found }
      do
        val aside = owner.createElement("aside")
        aside.setAttribute("class", "ember-part-pane")
        aside.setAttribute("aria-label", found.title)
        aside.setAttribute("data-ember-pane", id)
        Option(surface.parentNode).foreach(_.insertBefore(aside, surface.nextSibling))
        shown.container.classList.add("ember-part-side")
        val place   = ViewPlace.of(aside, editor.owner)
        val context = new PaneContext(
          editor,
          () => state.showPane(None),
          () => Option.unless(available)(text("not-available"))
        )
        val view = new PaneFrame(found, context, text("pane-close"))
        pane = Some((id, place.mount(view), place, aside))
      if focused && pane.isEmpty then focusDocument()

  private def closePane(): Unit =
    pane.foreach { (_, view, place, aside) =>
      pane = None
      if view.isBound && !view.isDisposed then Runtime.unmount(view)
      place.dispose()
      Option(aside.parentNode).foreach(_.removeChild(aside))
      shown.container.classList.remove("ember-part-side")
    }

  keep(
    state.onPane { () =>
      showPane()
      if !session.isDisposed then editor.refreshCommands()
    }
  )

  // ---------------------------------------------------------------------------------------------
  // The frame
  // ---------------------------------------------------------------------------------------------

  // The bar stays the same element while the same part is selected, or a click on one of its
  // buttons would lose the button between pressing and letting go.
  private var drawn = Option.empty[(NodeId, String, dom.HTMLElement, dom.HTMLElement)]

  protected def draw(): Unit =
    val at = for
      part    <- selected.filter(_ => available)
      element <- elementOf(part.id)
    yield (part, element.getBoundingClientRect())
    at match
      case None              => clear()
      case Some((part, box)) =>
        val shows = visible
        // The bar may stand above the first line of the surface.
        cutTo(shows, PartLayer.Bar)
        val label        = AddInHtml.label(addIns.registry, part.payload)
        val (edges, bar) = drawn match
          case Some((id, words, edges, bar)) if id == part.id && words == label => (edges, bar)
          case _                                                                =>
            clear()
            val edges = element("div", "ember-part-frame")
            val bar   = barOf(part, label)
            root.appendChild(edges)
            root.appendChild(bar)
            drawn = Some((part.id, label, edges, bar))
            (edges, bar)
        place(edges, box.left - 2, box.top - 2)
        edges.style.width = s"${box.width + 4}px"
        edges.style.height = s"${box.height + 4}px"
        // Above the part; over the first line of it one sees where there is no room above. At the
        // end of the line it begins further left, so that its buttons can be reached.
        val above   = box.top - PartLayer.Bar
        val highest = math.max(0, shows.top - roomAbove(shows, PartLayer.Bar))
        val fits    = shows.right - bar.getBoundingClientRect().width
        place(
          bar,
          math.max(shows.left, math.min(box.left - 2, fits)),
          if above >= highest then above else math.max(highest, box.top)
        )

  private def barOf(part: PartNode, label: String): dom.HTMLElement =
    val bar = element("div", "ember-part-bar")
    bar.setAttribute("role", "toolbar")
    bar.setAttribute("aria-label", text("part-frame"))
    val name = element("span", "ember-part-bar__name")
    name.textContent = label
    name.title = text("part-keys")
    bar.appendChild(name)
    if formOf(part).isDefined then
      bar.appendChild(action("settings", text("part-settings"), () => open(part.id)))
    bar.appendChild(action("delete", text("part-delete"), () => editing.delete(session, text)))
    bar

  private def action(
      key: String,
      label: String,
      run: () => Either[EditorError, Unit]
  ): dom.HTMLElement =
    val made = button("ember-part-bar__button", label)(run)
    made.setAttribute("data-part-action", key)
    made

  private def clear(): Unit =
    drawn.foreach { (_, _, edges, bar) =>
      if edges.parentNode != null then root.removeChild(edges)
      if bar.parentNode != null then root.removeChild(bar)
    }
    drawn = None

  shown.view match
    case paged: PageView => keep(paged.onLayout(() => redraw()))
    case _               => ()

  showPane()
  redraw()

  override def dispose(): Unit =
    if !isDisposed then
      closeSettings()
      closePane()
      super.dispose()

private[browseraddin] object PartLayer:

  /** How much room the bar takes above a part, in pixels. */
  val Bar: Double = 30

/** A part's form with the part it is of. */
private[browseraddin] final class OpenForm[S](val part: PartType[S], val form: PartForm[S]):

  /** Writes settings into the document, as one step of the history. */
  def change(
      editor: DocumentEditor,
      text: ActionText,
      node: NodeId,
      settings: S
  ): Either[EditorError, Unit] =
    new PaneContext(
      editor,
      () => (),
      () => Option.when(editor.session.isDisposed || !editor.editable)(text("not-available"))
    ).change(node, part, settings)

private[browseraddin] object OpenForm:

  /** The form of a part in a document, if the part can be shown and has one. */
  def of(addIns: BrowserAddIns, session: EditorSession, part: PartNode): Option[OpenForm[?]] =
    addIns.ready(part.payload).flatMap(formWith(_, session, part))

  private def formWith[S](
      ready: ReadyPart[S],
      session: EditorSession,
      part: PartNode
  ): Option[OpenForm[S]] =
    ready
      .form(new PartContext(RenderProfile.Editor, part.id, session.document))
      .map(new OpenForm(ready.view.part, _))
