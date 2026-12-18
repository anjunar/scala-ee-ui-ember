package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.Runtime
import ember.editor.actions.ActionText
import ember.editor.addin.{AddInHtml, PartNode}
import ember.editor.core.*
import ember.editor.documentcontrol.DocumentEditorView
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
    text: ActionText
):

  private val editor                  = shown.editor
  private val session: EditorSession  = editor.session
  private val surface: dom.Element    = shown.surface
  private val owner: dom.HTMLDocument =
    shown.container.ownerDocument.asInstanceOf[dom.HTMLDocument]
  private var listeners = Vector.empty[() => Unit]
  private var disposed  = false
  private var frame     = 0

  AddInStyles.install(owner)

  private def available: Boolean = editor.editable && !session.isDisposed

  private def selected: Option[PartNode] = PartContexts.selected(session)

  private def keep(subscription: Subscription): Unit =
    listeners :+= (() => subscription.dispose())

  private def listen[E <: dom.Event](target: dom.EventTarget, name: String, capture: Boolean)(
      handler: E => Unit
  ): Unit =
    val function: js.Function1[dom.Event, Unit] = event => handler(event.asInstanceOf[E])
    target.addEventListener(name, function, capture)
    listeners :+= (() => target.removeEventListener(name, function, capture))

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
    if dialog.isEmpty && formOf(part).isDefined then told(open(part.id))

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

  private var dialog = Option.empty[(PartDialog[?], ViewPlace, dom.Element)]

  private def formOf(part: PartNode): Option[OpenForm[?]] =
    addIns.ready(part.payload).flatMap(formWith(_, part))

  private def formWith[S](ready: ReadyPart[S], part: PartNode): Option[OpenForm[S]] =
    ready
      .form(new PartContext(RenderProfile.Editor, part.id, session.document))
      .map(new OpenForm(ready.view.part, _))

  /** Opens the settings of a part in a dialog. */
  private def open(id: NodeId): Either[EditorError, Unit] =
    session.document.node(id).collect { case part: PartNode => part } match
      case None       => Left(ToolbarFailure(text("no-part")))
      case Some(part) =>
        formOf(part) match
          case None       => Left(ToolbarFailure(text("no-settings")))
          case Some(form) =>
            show(form, part)
            Right(())

  private def show[S](form: OpenForm[S], part: PartNode): Unit =
    closeDialog(refocus = false)
    val host  = owner.createElement("div")
    val place = ViewPlace.of(host, editor.owner)
    shown.container.appendChild(host)
    val made = new PartDialog[S](
      form.part,
      form.form,
      text,
      settings => change(form, part.id, settings),
      () => closeDialog(refocus = true)
    )
    dialog = Some((made, place, host))
    try
      place.mount(made): Unit
      made.show()
    catch
      case NonFatal(error) =>
        closeDialog(refocus = true)
        editor.announce(text("not-available"))
        dom.console.error(s"The form of `${part.payload.key}` failed: $error")

  private def change[S](form: OpenForm[S], id: NodeId, settings: S): Either[EditorError, Unit] =
    new PaneContext(
      editor,
      () => (),
      () => Option.unless(available)(text("not-available"))
    ).change(id, form.part, settings)

  private def closeDialog(refocus: Boolean): Unit =
    dialog.foreach { (made, place, host) =>
      dialog = None
      made.hide()
      if made.isBound && !made.isDisposed then Runtime.unmount(made)
      place.dispose()
      Option(host.parentNode).foreach(_.removeChild(host))
      if !session.isDisposed && refocus then
        editor.refreshCommands()
        focusDocument()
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

  private val root: dom.HTMLElement =
    val element = owner.createElement("div").asInstanceOf[dom.HTMLElement]
    element.setAttribute("data-ember-addins", "")
    element.className = "ember-part-layer"
    owner.body.appendChild(element)
    element

  /** The part of the window the surface shows: its box, cut by every scrolling box around it. */
  private def visible: (Double, Double, Double, Double) =
    val box                        = surface.getBoundingClientRect()
    var (left, top, right, bottom) = (box.left, box.top, box.right, box.bottom)
    var around: dom.Element        = surface.parentNode match
      case element: dom.Element => element
      case _                    => null
    while around != null && around != owner.body do
      val style = owner.defaultView.getComputedStyle(around)
      if style.overflowX != "visible" || style.overflowY != "visible" then
        val cut = around.getBoundingClientRect()
        left = math.max(left, cut.left)
        top = math.max(top, cut.top)
        right = math.min(right, cut.right)
        bottom = math.min(bottom, cut.bottom)
      around = around.parentNode match
        case element: dom.Element => element
        case _                    => null
    (left, top, math.max(left, right), math.max(top, bottom))

  private def elementOf(id: NodeId): Option[dom.Element] =
    val key = id.value.replace("\\", "\\\\").replace("\"", "\\\"")
    Option(surface.querySelector(s"""[data-ember-node="$key"]"""))

  private def redraw(): Unit =
    if !disposed && frame == 0 then
      frame = dom.window.requestAnimationFrame { _ =>
        frame = 0
        if !disposed then draw()
      }

  // The bar stays the same element while the same part is selected, or a click on one of its
  // buttons would lose the button between pressing and letting go.
  private var drawn = Option.empty[(NodeId, String, dom.HTMLElement, dom.HTMLElement)]

  private def draw(): Unit =
    val at = for
      part    <- selected.filter(_ => available)
      element <- elementOf(part.id)
    yield (part, element.getBoundingClientRect())
    at match
      case None              => clear()
      case Some((part, box)) =>
        val (left, top, right, bottom) = visible
        // The bar may stand above the first line of the surface.
        root.style.clipPath =
          s"polygon(${left}px ${top - PartLayer.Bar}px, ${right}px ${top - PartLayer.Bar}px, " +
            s"${right}px ${bottom}px, ${left}px ${bottom}px)"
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
        // Above the part; over its first line where the window has no room above.
        val above = box.top - PartLayer.Bar
        place(bar, math.max(left, box.left - 2), if above >= 0 then above else math.max(0, box.top))

  private def place(element: dom.HTMLElement, left: Double, top: Double): Unit =
    element.style.left = s"${left}px"
    element.style.top = s"${top}px"

  private def element(tag: String, style: String): dom.HTMLElement =
    val made = owner.createElement(tag).asInstanceOf[dom.HTMLElement]
    made.className = style
    made

  private def barOf(part: PartNode, label: String): dom.HTMLElement =
    val bar = element("div", "ember-part-bar")
    bar.setAttribute("role", "toolbar")
    bar.setAttribute("aria-label", text("part-frame"))
    val name = element("span", "ember-part-bar__name")
    name.textContent = label
    name.title = text("part-keys")
    bar.appendChild(name)
    if formOf(part).isDefined then
      bar.appendChild(button("settings", text("part-settings"), () => open(part.id)))
    bar.appendChild(button("delete", text("part-delete"), () => editing.delete(session, text)))
    bar

  private def button(
      key: String,
      label: String,
      run: () => Either[EditorError, Unit]
  ): dom.HTMLElement =
    val made = element("button", "ember-part-bar__button")
    made.setAttribute("type", "button")
    made.setAttribute("data-part-action", key)
    made.textContent = label
    // The document keeps the focus, and with it the selection the button is about.
    made.addEventListener(
      "mousedown",
      ((event: dom.Event) => event.preventDefault()): js.Function1[dom.Event, Unit]
    )
    made.addEventListener(
      "click",
      (
          (_: dom.Event) =>
            if available then
              told(run())
              editor.refreshCommands()
      ): js.Function1[dom.Event, Unit]
    )
    made

  private def clear(): Unit =
    drawn.foreach { (_, _, edges, bar) =>
      if edges.parentNode != null then root.removeChild(edges)
      if bar.parentNode != null then root.removeChild(bar)
    }
    drawn = None

  keep(session.onCommit(_ => redraw()))
  shown.view match
    case paged: PageView => keep(paged.onLayout(() => redraw()))
    case _               => ()
  listen[dom.Event](owner, "scroll", capture = true)(_ => redraw())
  listen[dom.Event](owner.defaultView, "resize", capture = false)(_ => redraw())

  // A part grows when its data is there: the frame follows its element.
  private val sizes =
    val observer = js.Dynamic.global.ResizeObserver
    if js.isUndefined(observer) then None
    else
      val made = js.Dynamic.newInstance(observer)((() => redraw()): js.Function0[Unit])
      made.observe(surface)
      Some(made)

  showPane()
  redraw()

  def dispose(): Unit =
    if !disposed then
      disposed = true
      if frame != 0 then dom.window.cancelAnimationFrame(frame)
      closeDialog(refocus = false)
      closePane()
      sizes.foreach(_.disconnect())
      listeners.foreach(_())
      listeners = Vector.empty
      clear()
      if root.parentNode != null then root.parentNode.removeChild(root)

private[browseraddin] object PartLayer:

  /** How much room the bar takes above a part, in pixels. */
  val Bar: Double = 30

/** A part's form with the part it is of. */
private[browseraddin] final class OpenForm[S](
    val part: ember.editor.addin.PartType[S],
    val form: PartForm[S]
)
