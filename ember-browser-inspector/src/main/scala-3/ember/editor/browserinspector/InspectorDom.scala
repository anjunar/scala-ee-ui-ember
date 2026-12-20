package ember.editor.browserinspector

import ember.editor.toolbar.IconSet
import org.scalajs.dom

import scala.scalajs.js

/** Makes the inspector's elements, with the classes of `ember-inspector.css`. */
private[browserinspector] final class InspectorDom(val document: dom.Document, icons: IconSet):

  private val drawings = icons.orElse(InspectorIcons)

  /** An element with the block's classes: `element("div", "row")` has `ember-inspector__row`. */
  def element(tag: String, parts: String*): dom.html.Element =
    val made = document.createElement(tag).asInstanceOf[dom.html.Element]
    if parts.nonEmpty then made.className = parts.map(InspectorDom.part).mkString(" ")
    made

  def span(text: String, parts: String*): dom.html.Element =
    val made = element("span", parts*)
    made.textContent = text
    made

  /** A button that leaves the focus where it is when the pointer presses it: the selection it is
    * about stays the one the user sees.
    */
  def button(parts: String*)(clicked: => Unit): dom.html.Button =
    val made = element("button", parts*).asInstanceOf[dom.html.Button]
    made.setAttribute("type", "button")
    made.addEventListener("mousedown", (event: dom.Event) => event.preventDefault())
    made.addEventListener(
      "click",
      (_: dom.Event) => if made.getAttribute("aria-disabled") != "true" then clicked
    )
    made

  /** A drawing of the icon set, or where the set does not have it the ligature of an icon font. */
  def icon(name: String, parts: String*): dom.Element =
    drawings.shape(name) match
      case Some(shape) =>
        val svg = document.createElementNS(InspectorDom.Svg, "svg")
        svg.setAttribute("aria-hidden", "true")
        svg.setAttribute("viewBox", s"${shape.minX} ${shape.minY} ${shape.size} ${shape.size}")
        svg.setAttribute("class", ("icon" +: parts).map(InspectorDom.part).mkString(" "))
        val path = document.createElementNS(InspectorDom.Svg, "path")
        path.setAttribute("d", shape.path)
        svg.appendChild(path)
        svg
      case None =>
        val glyph = span(name, (Vector("icon", "glyph") ++ parts)*)
        glyph.setAttribute("aria-hidden", "true")
        glyph

  /** Puts an icon in the place of the one `host` begins with. */
  def drawIcon(host: dom.Element, name: String, parts: String*): Unit =
    if host.getAttribute("data-icon") != name then
      host.setAttribute("data-icon", name)
      Option(host.querySelector(s".${InspectorDom.part("icon")}")).foreach(host.removeChild(_))
      host.insertBefore(icon(name, parts*), host.firstChild)

private[browserinspector] object InspectorDom:

  private val Svg = "http://www.w3.org/2000/svg"

  private var counter = 0

  /** An id for what another element names. */
  def nextId(): String =
    counter += 1
    s"ember-inspector-$counter"

  def part(name: String): String = s"ember-inspector__$name"

  /** Writes an attribute where it differs: a refresh changes little of what is there. */
  def set(element: dom.Element, name: String, value: String): Unit =
    if element.getAttribute(name) != value then element.setAttribute(name, value)

  def set(element: dom.Element, name: String, value: Option[String]): Unit = value match
    case Some(text) => set(element, name, text)
    case None       => if element.hasAttribute(name) then element.removeAttribute(name)

  def write(element: dom.Element, text: String): Unit =
    if element.textContent != text then element.textContent = text

  def hide(element: dom.Element, hidden: Boolean): Unit =
    set(element, "hidden", Option.when(hidden)(""))

  /** Puts `wanted` into `parent`, in that order and without the children it has besides. What is in
    * its place is not touched, so that the focus stays in it.
    */
  def arrange(parent: dom.Element, wanted: Vector[dom.Element]): Unit =
    var child = parent.firstChild
    while child != null do
      val next = child.nextSibling
      if !wanted.exists(_ eq child) then parent.removeChild(child)
      child = next
    var at = parent.firstChild
    wanted.foreach { element =>
      if at eq element then at = at.nextSibling else parent.insertBefore(element, at)
    }

  /** Whether an element is there to see and to reach. */
  def shows(element: dom.Element): Boolean =
    element.asInstanceOf[js.Dynamic].getClientRects().length.asInstanceOf[Int] > 0

  /** The first of `host`'s controls the keyboard reaches; a field before a button. */
  def first(host: dom.Element): Option[dom.html.Element] =
    def of(selector: String) = host
      .querySelectorAll(selector)
      .toVector
      .collectFirst {
        case found: dom.html.Element if shows(found) && !found.hasAttribute("disabled") => found
      }
    of("input, select, textarea").orElse(of("button, [tabindex=\"0\"]"))
