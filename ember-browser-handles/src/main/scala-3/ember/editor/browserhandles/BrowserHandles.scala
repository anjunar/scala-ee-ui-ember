package ember.editor.browserhandles

import ember.editor.actions.{EditorParts, ShellActions}
import ember.editor.browser.Shortcut
import ember.editor.core.*
import ember.editor.documentcontrol.*
import ember.editor.handles.*
import ember.editor.input.WriteIntent
import ember.editor.page.PageView
import ember.editor.table.Tables
import ember.editor.toolbar.ToolbarItem
import org.scalajs.dom

import scala.scalajs.js

/** The handles of pictures and tables in the browser's document editor (docs/WORD-LEVEL-PLAN.md,
  * appendix X; WL11): a selected picture's frame with eight handles and a rotate handle, its crop
  * mode, dragging a floating picture over the pages, a table's move, resize, row height and insert
  * handles, and the context menus of both, behind [[MenuHost]].
  *
  * An application names it among the editor's additions (`DocumentEditorOptions.additions`), beside
  * the page module's: its commands come with it as a toolbar group ([[HandleAddition]]). Nothing is
  * written into the editor's DOM: the handles stand in a layer of the page's body over it, and
  * every gesture is an edit of the document in one step of history ([[PictureEdits]],
  * [[TableEdits]]).
  *
  * In an editor with an inspector the context menus are short ([[ShortMenu]]): what one needs most,
  * and a line that leads into the inspector, where everything else stands.
  */
class BrowserHandles(menus: MenuHost = MenuHost.native)
    extends HandleAddition
    with DocumentViewAddition:

  def attach(shown: DocumentEditorView): Subscription =
    val layer = new HandleLayer(shown, menus)
    Subscription(() => layer.dispose())

/** The layer of one view: shared by the picture's handles and the table's. */
private[browserhandles] final class HandleLayer(val shown: DocumentEditorView, menus: MenuHost):

  val editor                  = shown.editor
  val session: EditorSession  = editor.session
  val surface: dom.Element    = shown.surface
  val owner: dom.HTMLDocument = shown.container.ownerDocument.asInstanceOf[dom.HTMLDocument]
  val state: HandleState      = HandleState.of(session)
  val pictures                = new PictureEdits(session)
  val tables                  = new TableEdits(session)
  val page: Option[PageView]  = shown.view match
    case paged: PageView => Some(paged)
    case _               => None
  private val words =
    editor.options.text.orElse(HandleText.forLanguage(editor.options.text.language))

  def text(key: String): String = words(key)

  /** The scale the document is shown at. */
  def zoom: Double = page.fold(1.0)(_.zoom)

  /** Whether the editor takes commands now. */
  def available: Boolean = editor.editable && !session.isDisposed

  /** Selects node `id` as a node, in the document and in the browser: a selection the browser does
    * not hold would come back from it as a range at its next change.
    */
  def selectNode(id: NodeId): Unit =
    if session.update(_.select(NodeSelection(Set(id))): Unit).isRight then writeSelection()

  /** Writes the document's selection into the browser. */
  def writeSelection(): Unit = shown.selection.write(session.selection, WriteIntent.Explicit): Unit

  /** Shows what went wrong where the editor shows refusals. */
  def told(result: Either[EditorError, Unit]): Unit =
    result.left.foreach(error => editor.announce(error.message))

  private var listeners = Vector.empty[() => Unit]
  private var disposed  = false
  private var frame     = 0

  /** The layer over the window, the handles in it; clipped to the editor's surface. */
  val root: dom.HTMLElement =
    val element = owner.createElement("div").asInstanceOf[dom.HTMLElement]
    element.setAttribute("data-ember-handles", "")
    element.style.position = "fixed"
    element.style.left = "0"
    element.style.top = "0"
    element.style.width = "0"
    element.style.height = "0"
    element.style.overflow = "visible"
    element.style.zIndex = "40"
    element.style.pointerEvents = "none"
    owner.body.appendChild(element)
    element

  def listen[E <: dom.Event](target: dom.EventTarget, name: String, capture: Boolean)(
      handler: E => Unit
  ): Unit =
    val function: js.Function1[dom.Event, Unit] = event => handler(event.asInstanceOf[E])
    target.addEventListener(name, function, capture)
    listeners :+= (() => target.removeEventListener(name, function, capture))

  def keep(subscription: Subscription): Unit = listeners :+= (() => subscription.dispose())

  /** An element of the layer. */
  def element(tag: String = "div"): dom.HTMLElement =
    owner.createElement(tag).asInstanceOf[dom.HTMLElement]

  /** The part of the window the surface shows ([[ViewLayer.visible]]). */
  def visible: (Double, Double, Double, Double) =
    val box = ViewLayer.visible(surface)
    (box.left, box.top, box.right, box.bottom)

  /** The elements that show node `id` in the surface. */
  def elementsOf(id: NodeId): Vector[dom.Element] =
    val found = surface.querySelectorAll(HandleLayer.selector(id))
    (0 until found.length).map(found(_)).toVector

  /** The node an element of the surface shows, or the nearest of its ancestors that shows one. */
  def nodeOf(target: dom.EventTarget): Option[(NodeId, dom.Element)] = target match
    case element: dom.Element =>
      Option(element.closest("[data-ember-node]"))
        .filter(surface.contains)
        .map(host => NodeId(host.getAttribute("data-ember-node")) -> host)
    case _ => None

  /** The items a context menu finds by id: the toolbar's, the ribbon's, the shell's. */
  def items: Vector[ToolbarItem] =
    val parts =
      new EditorParts(session, editor.actions, editor.options.text, () => available, editor.shell)
    editor.groups.flatMap(_.items) ++ editor.actions.ribbonItems(parts.links, parts.media) ++
      new ShellActions(parts).items

  /** Opens the context menu of `ids` at the client point `(x, y)`. */
  def menu(ids: Vector[String], x: Double, y: Double): Unit =
    val entries = ContextMenus
      .entries(ids, items, id => editor.showDialog(id))
      .map(announcing)
    if entries.nonEmpty then
      menus.show(owner, x, y, text("context-menu"), entries, () => editor.focus()): Unit

  /** Opens the short menu with the lines `ids` at the client point `(x, y)`. */
  private def shortMenu(inspector: EditorInspector, ids: Vector[String], x: Double, y: Double) =
    val open = MenuEntry(
      "open-inspector",
      text("menu.open-inspector"),
      run = () =>
        inspector.show(focus = true)
        Right(())
    )
    val menu = ContextMenus
      .short(
        ids,
        inspector.items,
        id => editor.showDialog(id),
        ContextMenus.shortTable.map(id => id -> text(s"menu.$id")).toMap,
        open -> "view_sidebar"
      )
      .map(announcing)
    menus.showShort(owner, x, y, text("context-menu"), menu, () => editor.focus()): Unit

  private def announcing(entry: MenuEntry): MenuEntry =
    entry.copy(
      run = () =>
        val result = entry.run()
        told(result)
        result
      ,
      children = entry.children.map(announcing)
    )

  private val pictureHandles = new PictureHandles(this)
  private val tableHandles   = new TableHandles(this)

  /** Draws the handles again at the next frame: after a change, a layout, a scroll. */
  def redraw(): Unit =
    if !disposed && frame == 0 then
      frame = dom.window.requestAnimationFrame(_ =>
        frame = 0
        if !disposed then
          val (left, top, right, bottom) = visible
          root.style.clipPath =
            s"polygon(${left}px ${top}px, ${right}px ${top}px, ${right}px ${bottom}px, ${left}px ${bottom}px)"
          pictureHandles.draw()
          tableHandles.draw()
      )

  keep(session.onCommit(_ => redraw()))
  page.foreach(paged => keep(paged.onLayout(() => redraw())))
  keep(state.onChange(() => redraw()))
  listen[dom.Event](owner, "scroll", capture = true)(_ => redraw())
  listen[dom.Event](owner.defaultView, "resize", capture = false)(_ => redraw())
  keep(state.knowSizes(id => pictureHandles.naturalSize(id)))

  // The context menu of a picture or a table, where the spelling menu did not take the event; with
  // Shift the browser's own, with its spelling suggestions (D-WL273).
  listen[dom.MouseEvent](shown.container, "contextmenu", capture = false) { event =>
    if !event.defaultPrevented && !event.shiftKey && available then
      // A press beside a picture that is still selected is about what it fell on.
      pictureHandles.pictureAt(event.target) match
        case Some(id) => selectNode(id)
        case None     =>
          shown.selection.importPendingNative()
          caretAt(event)
      menuHere.foreach { open =>
        event.preventDefault()
        val (x, y) =
          if event.clientX == 0 && event.clientY == 0 then anchorPoint
          else (event.clientX, event.clientY)
        open(x, y)
      }
  }

  // Firefox leaves anything but a caret selected when the right button is pressed elsewhere: a
  // picture stays selected, and the menu would be about that.
  private def caretAt(event: dom.MouseEvent): Unit =
    val beside = event.target match
      case target: dom.Node => thing.exists(id => !elementsOf(id).exists(_.contains(target)))
      case _                => false
    if beside then
      editor.pointAt(event.clientX, event.clientY).foreach { point =>
        if session.update(_.select(RangeSelection(point, point)): Unit).isRight then
          writeSelection()
      }

  // Shift+F10 and the menu key: the same menu, at the picture or the caret.
  listen[dom.KeyboardEvent](surface, "keydown", capture = true) { event =>
    if available && !event.defaultPrevented then
      val chord = Shortcut.of(event).chord
      val opens = chord.key == "ContextMenu" ||
        (chord.key == "F10" && chord.shift && !chord.primary && !chord.alt)
      if opens then
        menuHere.foreach { open =>
          event.preventDefault()
          event.stopPropagation()
          val (x, y) = anchorPoint
          open(x, y)
        }
      else if pictureHandles.key(event) then
        event.preventDefault()
        event.stopPropagation()
  }

  // The menu of what is selected; none where the browser's own has more to say, as in a text.
  private def menuHere: Option[(Double, Double) => Unit] =
    def inTable = Tables.contextAt(session.document, session.selection).isDefined
    editor.inspector match
      case Some(inspector) =>
        val ids =
          if pictureHandles.selected.isDefined then Some(ContextMenus.shortPicture)
          else if inTable then Some(ContextMenus.shortTable)
          else thing.map(_ => ContextMenus.shortThing)
        ids.map(ids => shortMenu(inspector, ids, _, _))
      case None =>
        val ids =
          if pictureHandles.selected.isDefined then Some(ContextMenus.picture)
          else Option.when(inTable)(ContextMenus.table)
        ids.map(ids => menu(ids, _, _))

  // Anything that is selected as a whole, such as an add-in's part.
  private def thing: Option[NodeId] = session.selection.collect {
    case nodes: NodeSelection if nodes.nodes.size == 1 => nodes.nodes.head
  }

  private def anchorPoint: (Double, Double) =
    pictureHandles.center.orElse(thing.flatMap(middle)).getOrElse {
      val native = owner.defaultView.getSelection()
      if native != null && native.rangeCount > 0 then
        val box = native.getRangeAt(0).getBoundingClientRect()
        (box.left, box.bottom)
      else
        val (left, top, _, _) = visible
        (left + 16, top + 16)
    }

  // The middle of what the surface shows of a node.
  private def middle(id: NodeId): Option[(Double, Double)] = elementsOf(id).headOption.map {
    element =>
      val box                        = element.getBoundingClientRect()
      val (left, top, right, bottom) = visible
      (
        (math.max(left, box.left) + math.min(right, box.right)) / 2,
        (math.max(top, box.top) + math.min(bottom, box.bottom)) / 2
      )
  }

  redraw()

  def dispose(): Unit =
    if !disposed then
      disposed = true
      if frame != 0 then dom.window.cancelAnimationFrame(frame)
      pictureHandles.dispose()
      tableHandles.dispose()
      listeners.foreach(_())
      listeners = Vector.empty
      if root.parentNode != null then root.parentNode.removeChild(root)

private[browserhandles] object HandleLayer:

  def selector(id: NodeId): String =
    s"""[data-ember-node="${id.value.replace("\\", "\\\\").replace("\"", "\\\"")}"]"""

  /** The accent the handles are drawn in, which a page may set. */
  val Accent: String = "var(--ember-handle, #2b579a)"

  /** A handle's size, in pixels. */
  val Size: Double = 9

  /** The resize cursor of each of eight directions, up first, clockwise. */
  val cursors: Vector[String] = Vector(
    "ns-resize",
    "nesw-resize",
    "ew-resize",
    "nwse-resize",
    "ns-resize",
    "nesw-resize",
    "ew-resize",
    "nwse-resize"
  )
