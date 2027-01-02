package ember.editor.control

import ember.editor.browser.SelectionPort
import ember.editor.input.WriteIntent
import ember.editor.core.EditorSession
import ember.editor.table.Tables
import ember.editor.toolbar.{CommandState, EditorToolbar, IconDrawing, IconSet, ToolbarAction, ToolbarGroup}
import org.scalajs.dom
import scala.scalajs.js
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{Button, TextComponent}
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.property.Subscription
import com.anjunar.scalaee.ui.html.ElementComponent

/** Application presentation around Ember's commands. Resizing replaces only the toolbar, never the
  * document view, selection port or history. Popup actions share the ribbon's commands, presented
  * as labelled rows with vertical keyboard navigation.
  *
  * The tools stay in one row. Which presentation that is follows from the room that the editor
  * itself has, since it may stand in a narrow dialog on a wide screen: the whole ribbon, else a
  * menu bar with the groups of the ribbon as its menus, else one with fewer menus, else the
  * quickbar. A window as narrow as a phone's always has the quickbar, whose targets are made for a
  * finger.
  */
private[control] final class NativeEditorToolbar(
    session: EditorSession,
    selection: SelectionPort,
    groups: Vector[ToolbarGroup],
    labels: EditorText,
    ribbon: Boolean,
    icons: IconSet
) extends ElementComponent {
  import NativeEditorToolbar.*

  val tagName           = "div"
  private val actions   = groups.flatMap(_.actions)
  private val quickIds  = Set("undo", "bold", "italic")
  private val formatIds = Set(
    "inline-code",
    "paragraph",
    "heading-1",
    "heading-2",
    "heading-3",
    "quote",
    "unquote",
    "bullet-list",
    "ordered-list",
    "indent",
    "outdent"
  )
  private val insertIds = Set("link", "image", "upload-image", "code-block", "table-insert", "rule")
  private var bar: EditorToolbar       = null
  private var panel: AbstractComponent = null
  private var panelBar: MobileActions  = null
  private var form                     = Form.Ribbon
  private var menus                    = Vector.empty[Menu]
  // The width that each form needs for one row with the view selector, once it has been shown.
  private var needs        = Map.empty[Form, Double]
  private var openPanel    = ""
  private var tableContext = false
  private var message      = ""

  private def element(component: AbstractComponent): dom.HTMLElement =
    component.hostNodeOption.flatMap(DomNodes.option).get.asInstanceOf[dom.HTMLElement]

  private def trigger(id: String): Option[dom.HTMLElement] =
    Option(element(bar).querySelector(s"[data-command='mobile-$id']"))
      .map(_.asInstanceOf[dom.HTMLElement])

  private def panelActions(id: String): Vector[ToolbarAction] = actions.filter { action =>
    id match {
      case "format" => formatIds(action.id)
      case "insert" => insertIds(action.id)
      case _        =>
        !quickIds(action.id) && !formatIds(action.id) && !insertIds(action.id) &&
        (!isOfTable(action) || Tables.contextAt(session.document, session.selection).isDefined)
    }
  }

  private def formatMenu: Menu = Menu(
    "format",
    labels.now(EditorMessages.formatting),
    () => panelActions("format"),
    short = Some("Aa")
  )

  private def insertMenu: Menu =
    Menu("insert", labels.now(EditorMessages.insert), () => panelActions("insert"))

  // Keep More available for redo even outside a table; omit unavailable plugin groups.
  private def quickMenus: Vector[Menu] = Vector(
    formatMenu,
    insertMenu.copy(icon = Some("add")),
    Menu(
      "more",
      labels.now(EditorMessages.moreTools),
      () => panelActions("more"),
      icon = Some("more_horiz")
    )
  ).filter(_.actions().nonEmpty)

  /** The menu bar: what is used all the time as buttons, and a menu for each other group. */
  private def menuBar: Vector[Either[ToolbarAction, Menu]] =
    groups.zipWithIndex.flatMap { (group, index) =>
      if (group.actions.forall(action => barIds(action.id))) group.actions.map(Left(_))
      else item(Menu(s"group-$index", group.label, () => group.actions))
    }

  /** The menu bar for less room: all that gives the text its form is one menu. */
  private def shortMenuBar: Vector[Either[ToolbarAction, Menu]] =
    actions.filter(action => barIds(action.id) && !formatIds(action.id)).map(Left(_)) ++
      item(formatMenu) ++ item(insertMenu) ++
      groups.zipWithIndex.collect {
        case (group, index) if group.actions.forall(isOfTable) =>
          Right(Menu(s"group-$index", group.label, () => group.actions))
      }

  /** A menu of one tool is that tool, and one of none is nothing. */
  private def item(menu: Menu): Vector[Either[ToolbarAction, Menu]] = menu.actions() match {
    case few if few.size < 2 => few.map(Left(_))
    case _                   => Vector(Right(menu))
  }

  private def isOfTable(action: ToolbarAction): Boolean =
    action.id.startsWith("table-") && !insertIds(action.id)

  private def menuButton(menu: Menu): ToolbarAction = ToolbarAction(
    s"mobile-${menu.id}",
    menu.label,
    // As in the ribbon, nothing is offered for a table outside of one.
    () =>
      CommandState(menu.actions().exists(action => !isOfTable(action) || action.state().enabled)),
    () => { showPanel(menu); Right(()) },
    shortLabel = menu.short,
    icon = menu.icon
  )

  /** The popup has its own presentation: icon and full label, one column, one Tab stop. */
  private final class MobileActions(items: Vector[ToolbarAction], name: String)
      extends ElementComponent {
    val tagName         = "div"
    private var buttons = Vector.empty[(ToolbarAction, ElementComponent)]
    private var current = 0

    private def tabStops(): Unit = buttons.zipWithIndex.foreach { case ((action, button), index) =>
      button.setAttribute("tabindex", if (index == current && action.state().enabled) "0" else "-1")
    }

    def refresh(): Unit = {
      buttons.foreach { case (action, button) =>
        val state = action.state()
        if (state.enabled) button.removeAttribute("disabled")
        else button.setAttribute("disabled", "")
        state.pressed match {
          case Some(value) => button.setAttribute("aria-pressed", value)
          case None        => button.removeAttribute("aria-pressed")
        }
      }
      if (!items.lift(current).exists(_.state().enabled))
        current = items.indexWhere(_.state().enabled)
      tabStops()
    }

    override def compose(): Unit = {
      addClass("scalajs-ui-editor__mobile-actions")
      setAttribute("role", "toolbar")
      setAttribute("aria-label", name)
      setAttribute("aria-orientation", "vertical")
      items.zipWithIndex.foreach { case (action, index) =>
        val button = new ElementComponent {
          val tagName                  = "button"
          override def compose(): Unit = {
            setAttribute("type", "button")
            setAttribute("data-command", action.id)
            setAttribute("aria-label", action.label)
            val icon = new ElementComponent {
              val tagName                  = "span"
              override def compose(): Unit = {
                addClass("scalajs-ui-editor__mobile-action-icon")
                setAttribute("aria-hidden", "true")
                val name = action.icon.getOrElse("")
                if (!IconDrawing.draw(icons, name, this)) {
                  addClass("material-icons")
                  Runtime.mount(new TextComponent(name), this)
                }
              }
            }
            Runtime.mount(icon, this)
            Runtime.mount(new TextComponent(action.label), this)
            onHandler("focus") { _ => current = index; tabStops() }
            onHandler("click") { _ =>
              if (action.state().enabled && !session.isDisposed) action.activate()
              refresh()
            }
            onHandler("keydown") { event =>
              val key = event.raw.asInstanceOf[dom.KeyboardEvent]
              if (!key.altKey && !key.ctrlKey && !key.metaKey) {
                val enabled = items.indices.filter(i => items(i).state().enabled).toVector
                if (enabled.nonEmpty) {
                  val position    = enabled.indexOf(index)
                  val destination = key.key match {
                    case "ArrowDown" => Some(enabled((position + 1) % enabled.size))
                    case "ArrowUp"   => Some(enabled((position - 1 + enabled.size) % enabled.size))
                    case "Home"      => Some(enabled.head)
                    case "End"       => Some(enabled.last)
                    case _           => None
                  }
                  destination.foreach { next =>
                    event.preventDefault()
                    element(buttons(next)._2).focus()
                  }
                }
              }
            }
          }
        }
        buttons :+= action -> Runtime.mount(button, this)
      }
      refresh()
    }
  }

  def announce(value: String): Unit = {
    message = value
    if (bar != null) bar.announce(value)
  }

  def closePanel(returnFocus: Boolean = false): Unit = {
    val previous = openPanel
    openPanel = ""
    if (panel != null && element(panel).matches(":popover-open"))
      element(panel).asInstanceOf[js.Dynamic].hidePopover()
    if (previous.nonEmpty) {
      trigger(previous).foreach(_.setAttribute("aria-expanded", "false"))
      if (returnFocus) trigger(previous).foreach(_.focus())
    }
  }

  // Return to the saved model selection before running a command, including dialog actions.
  // In particular, a touch-induced blur must not replace the selection with the menu's focus.
  private def mobileAction(action: ToolbarAction): ToolbarAction = action.copy(activate = () => {
    closePanel()
    selection.scope.focus()
    selection.sync(WriteIntent.Explicit)
    val result = action.activate()
    // Formatting can replace text DOM nodes. Restore the committed selection before the next
    // native selectionchange can import the browser's collapsed range over the model selection.
    // Dialog actions have moved focus elsewhere and own their eventual return to the editor.
    if (selection.scope.focusWithin) selection.sync(WriteIntent.Explicit)
    result.left.foreach(error => announce(error.message))
    result
  })

  private def positionPanel(): Unit = if (openPanel.nonEmpty && panel != null) {
    val dropdown       = form != Form.Quick
    val bounds         = element(bar).getBoundingClientRect()
    val window         = element(this).ownerDocument.defaultView
    val viewport       = window.asInstanceOf[js.Dynamic].visualViewport
    val hasViewport    = !js.isUndefined(viewport) && viewport != null
    val viewportTop    = if (!hasViewport) 0.0 else viewport.offsetTop.asInstanceOf[Double]
    val viewportLeft   = if (!hasViewport) 0.0 else viewport.offsetLeft.asInstanceOf[Double]
    val viewportHeight =
      if (!hasViewport) window.innerHeight.toDouble else viewport.height.asInstanceOf[Double]
    val viewportWidth =
      if (!hasViewport) window.innerWidth.toDouble else viewport.width.asInstanceOf[Double]
    val below  = viewportTop + viewportHeight - bounds.bottom - 8
    val above  = bounds.top - viewportTop - 8
    val most   = math.min(320, math.min(bounds.width, math.max(0, viewportWidth - 16)))
    val anchor = trigger(openPanel).map(_.getBoundingClientRect().left).getOrElse(bounds.left)
    val popup  = element(panel)
    // A menu is as wide as its words.
    popup.style.width = if (dropdown) "max-content" else s"${most}px"
    popup.style.maxWidth = s"${most}px"
    val shown = popup.getBoundingClientRect()
    val width = if (dropdown) shown.width else most
    // A menu opens downwards, as menus do, unless it has to be cut there and has more room above.
    // How high it would be is asked of its list, which keeps its place while it is scrolled.
    val list      = element(panelBar)
    val height    = shown.height + list.scrollHeight - list.clientHeight
    val downward  = below >= above || (dropdown && height <= below)
    val available = math.max(0, math.min(440, if (downward) below else above))
    popup.style.maxHeight = s"${available}px"
    popup.style.left =
      s"${math.max(viewportLeft + 8, math.min(anchor, viewportLeft + viewportWidth - width - 8))}px"
    popup.style.top = s"${
        if (downward) bounds.bottom + 4 else bounds.top - popup.getBoundingClientRect().height - 4
      }px"
  }

  private def showPanel(menu: Menu): Unit = {
    val id = menu.id
    if (openPanel == id) { closePanel(returnFocus = true); return }
    closePanel()
    if (panel != null) Runtime.unmount(panel)
    panelBar = null
    panel = Runtime.mount(
      new ElementComponent {
        val tagName                  = "div"
        override def compose(): Unit = {
          addClass("scalajs-ui-editor__mobile-panel")
          setAttribute("popover", "auto")
          setAttribute("role", "dialog")
          setAttribute("aria-label", menu.label)
          // The button right above a menu of the menu bar says what it is, and closes it again.
          if (form != Form.Quick) addClass("scalajs-ui-editor__mobile-panel--menu")
          val header = new ElementComponent {
            val tagName                  = "div"
            override def compose(): Unit = {
              addClass("scalajs-ui-editor__mobile-panel-heading")
              Runtime.mount(new TextComponent(menu.label), this)
              val close = Runtime.mount(new Button(), this)
              close.buttonType("button")
              if (!IconDrawing.draw(icons, "close", close)) {
                close.label("close")
                close.addClass("material-icons")
              }
              close.setAttribute("aria-label", labels.now(EditorMessages.closeTools))
              close.onClickHandler(_ => closePanel(returnFocus = true))
            }
          }
          if (form == Form.Quick) Runtime.mount(header, this)
          panelBar = Runtime.mount(
            new MobileActions(menu.actions().map(mobileAction), menu.label),
            this
          )
          onHandler("keydown") { event =>
            val key = event.raw.asInstanceOf[dom.KeyboardEvent]
            if (key.key == "Escape") {
              event.preventDefault()
              // It closes the menu alone, and not the window of the page in which the editor stands.
              key.stopPropagation()
              closePanel(returnFocus = true)
            }
          }
          onHandler("toggle") { _ =>
            if (!element(this).matches(":popover-open") && openPanel == id) closePanel()
          }
        }
      },
      this
    )
    openPanel = id
    trigger(id).foreach(_.setAttribute("aria-expanded", "true"))
    element(panel).asInstanceOf[js.Dynamic].showPopover()
    positionPanel()
    Option(element(panelBar).querySelector("button:not(:disabled)"))
      .foreach(_.asInstanceOf[dom.HTMLElement].focus())
  }

  private def mountBar(): Unit = {
    val focused = Option(element(this).ownerDocument.activeElement).filter(element(this).contains)
    val focusedCommand = focused.flatMap(node => Option(node.getAttribute("data-command")))
    closePanel()
    if (panel != null) { Runtime.unmount(panel); panel = null; panelBar = null }
    if (bar != null) Runtime.unmount(bar)
    val items = form match {
      case Form.Ribbon =>
        menus = Vector.empty
        actions
      case Form.Menus | Form.FewMenus =>
        val shown = if (form == Form.Menus) menuBar else shortMenuBar
        menus = shown.collect { case Right(menu) => menu }
        shown.map(_.fold(identity, menuButton))
      case Form.Quick =>
        menus = quickMenus
        actions.filter(action => quickIds(action.id)).map(mobileAction) ++ menus.map(menuButton)
    }
    bar = Runtime.mount(
      new EditorToolbar(
        session,
        selection,
        items,
        name = labels.now(EditorMessages.editText),
        groups = if (form == Form.Ribbon && ribbon) groups else Vector.empty,
        extraClasses = form match {
          case Form.Ribbon                => Vector.empty
          case Form.Menus | Form.FewMenus => Vector("scalajs-ui-editor__menubar")
          case Form.Quick                 => Vector("scalajs-ui-editor__quickbar")
        },
        icons = icons
      ),
      this
    )
    menus.foreach { menu =>
      trigger(menu.id).foreach { button =>
        button.setAttribute("aria-haspopup", "dialog")
        button.setAttribute("aria-expanded", "false")
      }
    }
    bar.announce(message)
    if (focused.nonEmpty) {
      val replacement =
        focusedCommand.flatMap(id => Option(element(bar).querySelector(s"[data-command='$id']")))
      replacement match {
        case Some(button) => button.asInstanceOf[dom.HTMLElement].focus()
        case None         => selection.scope.focus(); selection.sync(WriteIntent.Explicit)
      }
    }
  }

  /** The element with the tools and the view selector, as wide as the editor. Without a selector
    * the page may have taken its box away, and the tools stand in the editor themselves.
    */
  private def frame: Option[dom.HTMLElement] = {
    val window = element(this).ownerDocument.defaultView
    Vector(".scalajs-ui-editor__toolbar-frame", ".scalajs-ui-editor__toolbar")
      .flatMap(at => Option(element(this).closest(at)))
      .find(window.getComputedStyle(_).display != "contents")
      .map(_.asInstanceOf[dom.HTMLElement])
  }

  private def isShown: Boolean = element(bar).getBoundingClientRect().width > 0

  /** How wide the tools and what stands beside them are when nothing wraps. */
  private def neededWidth(frame: dom.HTMLElement): Double = {
    val window = frame.ownerDocument.defaultView
    val status = element(bar).querySelector(".ember-toolbar-status").asInstanceOf[dom.HTMLElement]
    // What the status says has a line of its own.
    status.style.display = "none"
    element(bar).style.width = "max-content"
    val tools = element(bar).getBoundingClientRect().width
    element(bar).style.width = ""
    status.style.display = ""
    val beside = (0 until frame.children.length)
      .map(frame.children(_))
      .filterNot(_.contains(element(this)))
      .map { other =>
        val width = other.getBoundingClientRect().width
        // The margin before it may be all the room that is left; the one behind it says how much
        // there has to be.
        val space = window.getComputedStyle(other).getPropertyValue("margin-inline-end")
        if (width == 0) 0.0
        else width + 2 * space.stripSuffix("px").toDoubleOption.getOrElse(0.0)
      }
    tools + beside.sum
  }

  /** Chooses the form for the room that there is, and says whether the tools are others now. */
  private def adapt(phone: Boolean): Boolean = {
    val before                   = bar
    def choose(next: Form): Unit = if (bar == null || form != next) { form = next; mountBar() }
    if (phone) choose(Form.Quick)
    else {
      if (bar == null) choose(Form.Ribbon)
      // Nothing is measured while the tools are hidden, such as while the Markdown is shown.
      frame.filter(_ => isShown).foreach { frame =>
        val room                       = frame.clientWidth.toDouble
        def measure(): Unit            = needs = needs.updated(form, neededWidth(frame))
        def fits(other: Form): Boolean = needs.get(other).forall { width =>
          // What was given up comes back only with some room to spare. Otherwise a scrollbar that
          // comes and goes with the height of the tools would change them for ever.
          room >= width + (if (other.ordinal < form.ordinal) SpareRoom else 0)
        }
        def settle(left: Int): Unit = {
          measure()
          val next = Form.values.find(other => other == Form.Quick || fits(other)).get
          if (next != form && left > 0) { choose(next); settle(left - 1) }
        }
        // Tools of another width than before have another font, and then that is so in every form.
        if (needs.get(form).exists(known => math.abs(known - neededWidth(frame)) > 0.5))
          needs = Map.empty
        settle(Form.values.length)
      }
    }
    bar ne before
  }

  override def compose(): Unit = {
    addClass("scalajs-ui-editor__adaptive-toolbar")
    val window = element(this).ownerDocument.defaultView
    val media  = window.matchMedia("(max-width: 640px)")
    adapt(media.matches)
    val resized: js.Function1[dom.Event, Unit] = _ => { val _ = adapt(media.matches) }
    media.addEventListener("change", resized)
    own(Subscription.onClose(media.removeEventListener("change", resized)))
    followRoom(() => adapt(media.matches))
    val reposition: js.Function1[dom.Event, Unit] = _ => positionPanel()
    window.addEventListener("resize", reposition)
    window.addEventListener("scroll", reposition, true)
    val viewport = window.asInstanceOf[js.Dynamic].visualViewport
    if (!js.isUndefined(viewport) && viewport != null) {
      viewport.addEventListener("resize", reposition)
      viewport.addEventListener("scroll", reposition)
    }
    own(Subscription.onClose {
      window.removeEventListener("resize", reposition)
      window.removeEventListener("scroll", reposition, true)
      if (!js.isUndefined(viewport) && viewport != null) {
        viewport.removeEventListener("resize", reposition)
        viewport.removeEventListener("scroll", reposition)
      }
    })
    onHandler("pointerdown") { _ =>
      if (selection.scope.focusWithin) selection.importPendingNative()
    }
    onHandler("focusout") { event =>
      val next = event.raw.asInstanceOf[dom.FocusEvent].relatedTarget
      if (next != null && !element(this).contains(next.asInstanceOf[dom.Node])) closePanel()
    }
    val updates = session.onCommit(_ => refresh())
    own(Subscription.onClose(updates.dispose()))
  }

  /** Calls `changed` when the editor has another width, when it is shown again, and when the tools
    * are of another width than they were, as they are once a font of the page has arrived.
    */
  private def followRoom(changed: () => Boolean): Unit = {
    val window          = element(this).ownerDocument.defaultView.asInstanceOf[js.Dynamic]
    var observer        = null.asInstanceOf[js.Dynamic]
    var observed        = null.asInstanceOf[EditorToolbar]
    var closed          = false
    def observe(): Unit = if (!closed) {
      observed = bar
      val tools = element(bar).children
      ((0 until tools.length).map(tools(_)) ++ frame :+ element(this)).foreach(observer.observe(_))
    }
    def observeNext(): Unit = {
      val _ = window.requestAnimationFrame((_ => observe()): js.Function1[Double, Unit])
    }
    // Other tools are of another height. An observer that is told of a height which it made itself
    // reports an error to the page, so it looks away until that is laid out.
    val noticed: js.Function1[js.Any, Unit] = _ =>
      if (changed() || observed != bar) { observer.disconnect(); observeNext() }
    observer = js.Dynamic.newInstance(window.ResizeObserver)(noticed)
    // The toolbar is put into the page after it is composed.
    observeNext()
    own(Subscription.onClose { closed = true; observer.disconnect() })
  }

  def refresh(): Unit = {
    if (bar != null) bar.refresh()
    if (panelBar != null) panelBar.refresh()
    val inTable = Tables.contextAt(session.document, session.selection).isDefined
    if (tableContext != inTable && openPanel == "more") closePanel()
    tableContext = inTable
  }
}

private[control] object NativeEditorToolbar {

  /** How the tools are presented, from the one that needs the most room to the one that needs the
    * least.
    */
  enum Form {
    case Ribbon, Menus, FewMenus, Quick
  }

  /** What a button of the menu bar or of the quickbar opens. The button shows its `icon`, else
    * `short`, else its `label`.
    */
  final case class Menu(
      id: String,
      label: String,
      actions: () => Vector[ToolbarAction],
      short: Option[String] = None,
      icon: Option[String] = None
  )

  /** More than the width of a scrollbar. */
  private val SpareRoom = 24

  /** What is a button of its own in the menu bar. */
  private val barIds = Set("undo", "redo", "bold", "italic", "inline-code")
}
