package ember.editor.browserhandles

import ember.editor.core.Subscription
import ember.editor.handles.{MenuEntry, ShortMenu}
import ember.editor.toolbar.IconSet
import org.scalajs.dom

import scala.scalajs.js

/** A [[ShortMenu]] of the page's own elements: the row's commands as drawings over their words, the
  * lines below with a drawing before each. `role="menu"` with `menuitem`s; up and down move between
  * the row and the lines, left and right within the row, Home and End to the ends, a letter to the
  * next entry that begins with it. Enter or a click runs one, Escape, Tab or a click elsewhere
  * closes the menu.
  */
private final class ShortMenuView(
    owner: dom.HTMLDocument,
    icons: IconSet,
    label: String,
    menu: ShortMenu,
    back: () => Unit
):

  private var open    = true
  private val element = make("div", "ember-context-menu ember-context-menu--short")
  private val buttons = menu.entries
    .filterNot(_.separator)
    .map(entry => entry.id -> item(entry))
    .toMap
  private val window                                  = owner.defaultView
  private val listener: js.Function1[dom.Event, Unit] = event =>
    event.target match
      case node: dom.Node if element.contains(node) => ()
      case _                                        => close(refocus = false)

  element.setAttribute("role", "menu")
  element.setAttribute("aria-label", label)

  private def make(tag: String, style: String): dom.HTMLElement =
    val made = owner.createElement(tag).asInstanceOf[dom.HTMLElement]
    made.className = style
    made

  private def icon(name: String): Option[dom.Element] = icons.shape(name).map { shape =>
    val svg = owner.createElementNS(ShortMenuView.Svg, "svg")
    svg.setAttribute("class", "ember-context-menu__icon")
    svg.setAttribute("aria-hidden", "true")
    svg.setAttribute("viewBox", s"${shape.minX} ${shape.minY} ${shape.size} ${shape.size}")
    val path = owner.createElementNS(ShortMenuView.Svg, "path")
    path.setAttribute("d", shape.path)
    svg.appendChild(path)
    svg
  }

  private def item(entry: MenuEntry): dom.HTMLButtonElement =
    val button =
      make("button", "ember-context-menu__item").asInstanceOf[dom.HTMLButtonElement]
    button.`type` = "button"
    button.tabIndex = -1
    button.setAttribute("role", "menuitem")
    button.setAttribute("data-ember-menu-id", entry.id)
    button.disabled = !entry.enabled
    if menu.removing(entry.id) then button.classList.add("ember-context-menu__item--removes")
    menu.icons.get(entry.id).flatMap(icon).foreach(button.appendChild(_))
    val word = make("span", "ember-context-menu__word")
    word.textContent = entry.label.stripSuffix("…")
    button.appendChild(word)
    button.addEventListener(
      "click",
      (_: dom.Event) =>
        close(refocus = true)
        entry.run(): Unit
    )
    button

  private def separator(): Unit =
    val line = make("div", "ember-context-menu__line")
    line.setAttribute("role", "separator")
    element.appendChild(line): Unit

  private def close(refocus: Boolean): Unit =
    if open then
      open = false
      owner.removeEventListener("pointerdown", listener, true)
      window.removeEventListener("blur", listener)
      if element.parentNode != null then element.parentNode.removeChild(element)
      if refocus then back()

  // ---------------------------------------------------------------------------------------------
  // The keyboard
  // ---------------------------------------------------------------------------------------------

  private val row   = menu.row.map(entry => buttons(entry.id)).filterNot(_.disabled)
  private val lines =
    menu.lines.filterNot(_.separator).map(entry => buttons(entry.id)).filterNot(_.disabled)

  private def active: Option[dom.HTMLButtonElement] =
    (row ++ lines).find(_ eq owner.activeElement)

  // The row counts as one line, and its first command stands for it.
  private def vertical(step: Int): Unit =
    val stops = row.headOption.toVector ++ lines
    if stops.nonEmpty then
      val at = active.map(button => if row.contains(button) then row.head else button)
      val to = at.map(stops.indexOf(_)) match
        case Some(index)      => (index + step + stops.length) % stops.length
        case None if step > 0 => 0
        case None             => stops.length - 1
      stops(to).focus()

  private def horizontal(step: Int): Unit =
    active.map(row.indexOf(_)).filter(_ >= 0).foreach { index =>
      row((index + step + row.length) % row.length).focus()
    }

  private def typed(letter: String): Unit =
    val all  = row ++ lines
    val from = active.fold(0)(all.indexOf(_) + 1)
    (all.drop(from) ++ all.take(from))
      .find(_.textContent.trim.toLowerCase.startsWith(letter.toLowerCase))
      .foreach(_.focus())

  private def key(event: dom.KeyboardEvent): Unit =
    val known = event.key match
      case "Escape" | "Tab" => close(refocus = true); true
      case "ArrowDown"      => vertical(1); true
      case "ArrowUp"        => vertical(-1); true
      case "ArrowRight"     => horizontal(1); true
      case "ArrowLeft"      => horizontal(-1); true
      case "Home"           => (row ++ lines).headOption.foreach(_.focus()); true
      case "End"            => (row ++ lines).lastOption.foreach(_.focus()); true
      case one if one.length == 1 && one != " " && !event.ctrlKey && !event.metaKey =>
        typed(one); true
      case _ => false
    if known then
      event.preventDefault()
      event.stopPropagation()

  // ---------------------------------------------------------------------------------------------
  // Put together
  // ---------------------------------------------------------------------------------------------

  def openAt(x: Double, y: Double): Subscription =
    ShortMenuView.install(owner)
    if menu.row.nonEmpty then
      val line = make("div", "ember-context-menu__row")
      line.setAttribute("role", "presentation")
      menu.row.foreach(entry => line.appendChild(buttons(entry.id)))
      element.appendChild(line)
      if menu.lines.nonEmpty then separator()
    menu.lines.foreach(entry =>
      if entry.separator then separator() else element.appendChild(buttons(entry.id)): Unit
    )
    element.addEventListener("keydown", (event: dom.KeyboardEvent) => key(event))
    // A second right click on the menu is no reason for the browser's own over it.
    element.addEventListener("contextmenu", (event: dom.Event) => event.preventDefault())
    owner.body.appendChild(element)
    // Inside the window: near the right or the bottom edge it opens to the other side.
    val box                                                  = element.getBoundingClientRect()
    val margin                                               = 4.0
    def fits(at: Double, size: Double, room: Double): Double =
      val other = if at + size + margin > room then at - size else at
      math.max(margin, math.min(other, room - size - margin))
    element.style.left = s"${fits(x, box.width, window.innerWidth)}px"
    element.style.top = s"${fits(y, box.height, window.innerHeight)}px"
    owner.addEventListener("pointerdown", listener, true)
    window.addEventListener("blur", listener)
    // No entry is marked before somebody uses the keys; the focus is the menu's all the same.
    element.tabIndex = -1
    element.focus()
    Subscription(() => close(refocus = false))

private object ShortMenuView:

  private val Svg = "http://www.w3.org/2000/svg"

  private val Id = "ember-context-menu-styles"

  /** Puts the styles (`ember-context-menu.css`) first into the page's head, once, so that the
    * page's own rules win. Nothing is written into a page that links them itself.
    */
  def install(document: dom.HTMLDocument): Unit =
    if document.getElementById(Id) == null then
      Option(document.head).foreach { head =>
        val style = document.createElement("style")
        style.id = Id
        style.textContent = ContextMenuCss.text
        head.insertBefore(style, head.firstChild)
      }
