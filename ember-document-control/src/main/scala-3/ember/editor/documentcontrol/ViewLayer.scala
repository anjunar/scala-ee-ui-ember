package ember.editor.documentcontrol

import ember.editor.core.*
import org.scalajs.dom

import scala.scalajs.js

/** A layer over the document a view of the editor shows, for the frames and labels of an addition
  * ([[DocumentViewAddition]]).
  *
  * Nothing is written into the document's elements. The layer stands in the page's body, above
  * them, and is drawn again when the document, the selection, the window or the document's size or
  * place changes, at most once per frame. A layer over pages also has to [[redraw]] when they are
  * laid out. What it draws is cut to what the editor shows of the document.
  *
  * @param name
  *   the layer's attribute, `data-ember-<name>`
  * @param style
  *   the layer's class
  */
abstract class ViewLayer(shown: DocumentEditorView, name: String, style: String):

  protected val editor: DocumentEditor  = shown.editor
  protected val session: EditorSession  = editor.session
  protected val surface: dom.Element    = shown.surface
  protected val owner: dom.HTMLDocument =
    shown.container.ownerDocument.asInstanceOf[dom.HTMLDocument]

  private var listeners = Vector.empty[() => Unit]
  private var gone      = false
  private var frame     = 0

  /** The layer's element; what is drawn goes into it. */
  protected val root: dom.HTMLElement =
    val element = owner.createElement("div").asInstanceOf[dom.HTMLElement]
    element.setAttribute(s"data-ember-$name", "")
    element.className = style
    owner.body.appendChild(element)
    element

  /** Draws the layer as it is to be now. */
  protected def draw(): Unit

  protected def isDisposed: Boolean = gone

  /** Whether the document can be edited now. */
  protected def available: Boolean = editor.editable && !session.isDisposed

  /** Ends with the layer. */
  protected def keep(subscription: Subscription): Unit =
    listeners :+= (() => subscription.dispose())

  protected def listen[E <: dom.Event](target: dom.EventTarget, name: String, capture: Boolean)(
      handler: E => Unit
  ): Unit =
    val function: js.Function1[dom.Event, Unit] = event => handler(event.asInstanceOf[E])
    target.addEventListener(name, function, capture)
    listeners :+= (() => target.removeEventListener(name, function, capture))

  /** Draws with the next frame. */
  protected def redraw(): Unit =
    if !gone && frame == 0 then
      frame = dom.window.requestAnimationFrame { _ =>
        frame = 0
        if !gone then
          stood = standing
          draw()
      }

  // Where the document stood when the layer was drawn last.
  private var stood = (0.0, 0.0)

  private def standing: (Double, Double) =
    val box = surface.getBoundingClientRect()
    (box.left, box.top)

  /** The element that shows a node, if the view shows it. */
  protected def elementOf(id: NodeId): Option[dom.Element] =
    val key = id.value.replace("\\", "\\\\").replace("\"", "\\\"")
    Option(surface.querySelector(s"""[data-ember-node="$key"]"""))

  protected def element(tag: String, style: String): dom.HTMLElement =
    val made = owner.createElement(tag).asInstanceOf[dom.HTMLElement]
    made.className = style
    made

  /** A button that leaves the focus, and with it the selection it is about, in the document. An
    * error is announced.
    */
  protected def button(style: String, label: String)(
      run: () => Either[EditorError, Unit]
  ): dom.HTMLElement =
    val made = element("button", style)
    made.setAttribute("type", "button")
    made.textContent = label
    made.addEventListener(
      "mousedown",
      ((event: dom.Event) => event.preventDefault()): js.Function1[dom.Event, Unit]
    )
    made.addEventListener(
      "click",
      (
          (_: dom.Event) =>
            if available then
              run().left.foreach(error => editor.announce(error.message))
              editor.refreshCommands()
      ): js.Function1[dom.Event, Unit]
    )
    made

  protected def place(element: dom.HTMLElement, left: Double, top: Double): Unit =
    element.style.left = s"${left}px"
    element.style.top = s"${top}px"

  /** The part of the window that shows the document ([[ViewLayer.visible]]). */
  protected def visible: ViewLayer.Box = ViewLayer.visible(surface)

  /** Shows of the layer what lies over the visible part, and `above` pixels more on its top. The
    * room above is there only while the document's own upper edge is in sight: scrolled, it lies
    * over the document, or over the commands above it.
    */
  protected def cutTo(box: ViewLayer.Box, above: Double): Unit =
    val top = box.top - roomAbove(box, above)
    root.style.clipPath = s"polygon(${box.left}px ${top}px, ${box.right}px ${top}px, " +
      s"${box.right}px ${box.bottom}px, ${box.left}px ${box.bottom}px)"

  /** How much of `above` there is over the visible part `box`. */
  protected def roomAbove(box: ViewLayer.Box, above: Double): Double =
    // A surface that scrolls itself stays where it is, and what it shows goes up.
    if surface.scrollTop > 0.5 || box.top > surface.getBoundingClientRect().top + 0.5 then 0
    else above

  keep(session.onCommit(_ => redraw()))
  listen[dom.Event](owner, "scroll", capture = true)(_ => redraw())
  listen[dom.Event](owner.defaultView, "resize", capture = false)(_ => redraw())
  // A picture that has its data pushes down what is below it.
  listen[dom.Event](surface, "load", capture = true)(_ => redraw())

  // A component grows when its data is there: what is drawn follows its element.
  private val sizes =
    val observer = js.Dynamic.global.ResizeObserver
    if js.isUndefined(observer) then None
    else
      val made = js.Dynamic.newInstance(observer)((() => redraw()): js.Function0[Unit])
      made.observe(surface)
      Some(made)

  // No event tells that the document was moved, as by a pane that opens beside it or a message that
  // comes above it.
  private val watching =
    dom.window.setInterval(() => if !gone && stood != standing then redraw(), ViewLayer.Watch)

  def dispose(): Unit =
    if !gone then
      gone = true
      dom.window.clearInterval(watching)
      if frame != 0 then dom.window.cancelAnimationFrame(frame)
      sizes.foreach(_.disconnect())
      listeners.foreach(_())
      listeners = Vector.empty
      if root.parentNode != null then root.parentNode.removeChild(root)

object ViewLayer:

  /** How often a layer looks whether the document still stands where it was, in milliseconds. */
  private val Watch: Double = 200

  /** A box in the window, in pixels. */
  final case class Box(left: Double, top: Double, right: Double, bottom: Double)

  /** The part of the window that shows an editor's surface: its box, cut by every scrolling box
    * around it, and by what the editor itself lays over it -- commands and a status bar that stay
    * in sight while the page scrolls, an inspector from below. A box that is fixed to the window,
    * as an editor over a whole page is, is the last of them: what it stands in does not cut it.
    */
  def visible(surface: dom.Element): Box =
    val document                   = surface.ownerDocument.asInstanceOf[dom.HTMLDocument]
    val window                     = document.defaultView
    val box                        = surface.getBoundingClientRect()
    var (left, top, right, bottom) = (box.left, box.top, box.right, box.bottom)

    var around = parentOf(surface)
    while around.exists(_ ne document.body) do
      around = around.flatMap { element =>
        val style = window.getComputedStyle(element)
        if style.overflowX != "visible" || style.overflowY != "visible" then
          val cut = element.getBoundingClientRect()
          left = math.max(left, cut.left)
          top = math.max(top, cut.top)
          right = math.min(right, cut.right)
          bottom = math.min(bottom, cut.bottom)
        if style.position == "fixed" then None else parentOf(element)
      }

    for
      editor <- parentOf(surface).toVector
      over   <- editor.children.toVector.filterNot(_ eq surface) ++
        editor.querySelectorAll(":scope > .ember-document-editor__inspector > *").toVector
      if Set("sticky", "fixed")(window.getComputedStyle(over).position)
      cut = over.getBoundingClientRect()
      // Not what stands beside the document.
      if cut.height > 0 &&
        math.min(right, cut.right) - math.max(left, cut.left) > (right - left) / 2
    do
      // In the upper half of what the window shows, or in the lower.
      val middle = (math.max(top, 0) + math.min(bottom, window.innerHeight)) / 2
      if cut.top + cut.height / 2 < middle then top = math.max(top, cut.bottom)
      else bottom = math.min(bottom, cut.top)

    Box(left, top, math.max(left, right), math.max(top, bottom))

  private def parentOf(element: dom.Element): Option[dom.Element] = element.parentNode match
    case parent: dom.Element => Some(parent)
    case _                   => None
