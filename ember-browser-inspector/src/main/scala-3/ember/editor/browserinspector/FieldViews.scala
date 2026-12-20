package ember.editor.browserinspector

import ember.editor.actions.{InspectorField, InspectorOption}
import ember.editor.browser.Shortcut
import ember.editor.core.EditorError
import org.scalajs.dom

import scala.scalajs.js

import InspectorDom.*
import InspectorField.Kind

/** What the fields need of the pane they stand in. */
private[browserinspector] trait Desk:

  def make: InspectorDom

  def word(key: String): String

  /** Changes something of the document and reads everything again. A field shows itself why it was
    * refused.
    */
  def change(run: => Either[EditorError, Unit]): Unit

  /** Reads everything again. */
  def reread(): Unit

/** A field of the inspector: its name, its control and what is wrong with its value.
  *
  * A value that is being typed is left alone until it is taken over: with Enter, or when the focus
  * leaves. Escape brings the document's back.
  */
private[browserinspector] sealed abstract class FieldView(first: InspectorField, desk: Desk):

  protected val make: InspectorDom = desk.make

  protected var field: InspectorField = first

  protected val name: String = nextId()

  private val problem = make.element("p", "problem")
  problem.id = s"$name-problem"
  problem.setAttribute("role", "alert")

  val element: dom.html.Element = make.element("div", "field")
  element.setAttribute("data-field", first.key)

  /** The control, which has the field's name. */
  protected def control: dom.html.Element

  protected def label(tag: String = "label"): dom.html.Element =
    val made = make.element(tag, "label")
    made.id = s"$name-label"
    made.textContent = first.label
    if tag == "label" then made.setAttribute("for", name)
    made

  /** Shows `next`, the field as it is now. */
  final def update(next: InspectorField): Unit =
    field = next
    draw()
    write(problem, next.problem.getOrElse(""))
    if next.problem.isDefined then
      if problem.parentNode == null then element.appendChild(problem)
      set(control, "aria-invalid", "true")
      set(control, "aria-describedby", problem.id)
    else
      if problem.parentNode != null then element.removeChild(problem)
      set(control, "aria-invalid", None)
      set(control, "aria-describedby", None)

  protected def draw(): Unit

  protected def take(value: String): Unit = desk.change(field.set(value))

  /** Takes over what is typed and not taken over yet. */
  def commit(): Unit = ()

  /** Whether the field has a text of its own, which the document does not have yet. */
  def isTyping: Boolean = false

  /** Goes: closes what it opened. */
  def dispose(): Unit = ()

private[browserinspector] object FieldView:

  /** Segments stand in one line up to here; more options make a list. */
  private val Segments = 5

  /** What a field is drawn as; a field that changes it is drawn anew. */
  def shape(field: InspectorField): String = field.kind match
    case Kind.Text(suggestions, _) => if suggestions.isEmpty then "text" else "list"
    case _: Kind.Lines             => "lines"
    case Kind.Secret               => "secret"
    case Kind.Check                => "check"
    case _: Kind.Colour            => "colour"
    case Kind.Choice(options) if segmented(options) => "segments"
    case _: Kind.Choice                             => "choice"

  private def segmented(options: Vector[InspectorOption]): Boolean =
    options.size > 1 && options.size <= Segments && options.forall(_.icon.isDefined)

  def of(field: InspectorField, desk: Desk): FieldView =
    val made = shape(field) match
      case "check"    => new CheckField(field, desk)
      case "colour"   => new ColourField(field, desk)
      case "segments" => new SegmentsField(field, desk)
      case "choice"   => new ChoiceField(field, desk)
      case "list"     => new ListField(field, desk)
      case "lines"    => new LinesField(field, desk)
      case "secret"   => new TextField(field, desk, "password")
      case _          => new TextField(field, desk)
    made.update(field)
    made

/** A field one types in. */
private[browserinspector] sealed abstract class TypedField(first: InspectorField, desk: Desk)
    extends FieldView(first, desk):

  protected def text: String
  protected def text_=(value: String): Unit

  // What the field showed last, the document's value or a refused one.
  private var shown = ""

  override def isTyping: Boolean = text != shown

  protected def focused: Boolean =
    make.document.asInstanceOf[dom.HTMLDocument].activeElement eq control

  protected def draw(): Unit =
    if !(focused && isTyping) then
      if text != field.value then text = field.value
      shown = field.value

  override def commit(): Unit =
    if isTyping then
      val typed = text
      shown = typed
      take(typed)

  protected def pick(value: String): Unit =
    text = value
    commit()

  // Enter keeps the focus, Escape gives up what was typed first.
  protected def key(event: dom.KeyboardEvent): Unit =
    if event.isComposing then ()
    else if event.key == "Escape" && (isTyping || field.problem.isDefined) then
      event.preventDefault()
      event.stopPropagation()
      field.restore()
      shown = text
      desk.reread()

  protected def listen(input: dom.html.Element): Unit =
    input.addEventListener("keydown", (event: dom.KeyboardEvent) => key(event))
    input.addEventListener("change", (_: dom.Event) => commit())
    input.addEventListener("blur", (_: dom.Event) => commit())

/** A line of text. The arrow keys count a number up and down, with its unit. */
private[browserinspector] class TextField(
    first: InspectorField,
    desk: Desk,
    kind: String = "text"
) extends TypedField(first, desk):

  protected val input: dom.html.Input =
    make.element("input", "input").asInstanceOf[dom.html.Input]
  input.setAttribute("type", kind)
  input.id = name
  input.setAttribute("autocomplete", if kind == "password" then "new-password" else "off")
  input.setAttribute("spellcheck", "false")

  protected val box: dom.html.Element = make.element("div", "box")
  box.appendChild(input)
  element.appendChild(label())
  element.appendChild(box)
  listen(input)

  protected def control: dom.html.Element = input

  protected def text: String                = input.value
  protected def text_=(value: String): Unit = input.value = value

  override protected def draw(): Unit =
    super.draw()
    input.disabled = !field.enabled

  override protected def key(event: dom.KeyboardEvent): Unit =
    val plain = !event.ctrlKey && !event.metaKey && !event.altKey
    if event.key == "Enter" && plain && !event.isComposing then
      event.preventDefault()
      commit()
      if focused then input.select()
    else if (event.key == "ArrowUp" || event.key == "ArrowDown") && plain then
      val up = event.key == "ArrowUp"
      if isTyping then commit()
      field.next(up).foreach { value =>
        event.preventDefault()
        pick(value)
        if focused then input.select()
      }
    else super.key(event)

/** A text of several lines, under its name. */
private[browserinspector] final class LinesField(first: InspectorField, desk: Desk)
    extends TypedField(first, desk):

  private val area = make.element("textarea", "input").asInstanceOf[dom.html.TextArea]
  area.id = name
  first.kind match
    case Kind.Lines(rows) => area.setAttribute("rows", rows.toString)
    case _                => ()
  element.classList.add(part("field--whole"))
  element.appendChild(label())
  element.appendChild(area)
  listen(area)

  protected def control: dom.html.Element   = area
  protected def text: String                = area.value.replace("\r\n", "\n")
  protected def text_=(value: String): Unit = area.value = value

  override protected def draw(): Unit =
    super.draw()
    area.disabled = !field.enabled

/** A line of text with values to pick from: a font, a size. */
private[browserinspector] final class ListField(first: InspectorField, desk: Desk)
    extends TextField(first, desk):

  private val listId = s"$name-list"
  private val list   = make.element("div", "list")
  private var active = -1

  list.id = listId
  list.setAttribute("role", "listbox")
  list.setAttribute("aria-label", first.label)
  input.setAttribute("role", "combobox")
  input.setAttribute("aria-autocomplete", "none")
  input.setAttribute("aria-controls", listId)
  input.setAttribute("aria-expanded", "false")

  private val arrow = make.button("arrow")(if isOpen then close() else open())
  arrow.setAttribute("tabindex", "-1")
  arrow.setAttribute("aria-hidden", "true")
  arrow.appendChild(make.icon("keyboard_arrow_down"))
  box.appendChild(arrow)
  box.classList.add(part("box--list"))

  private def offered: Vector[String] = field.kind match
    case Kind.Text(suggestions, _) => suggestions
    case _                         => Vector.empty

  private def isOpen: Boolean = list.parentNode != null

  override protected def draw(): Unit =
    super.draw()
    set(arrow, "aria-disabled", Option.when(!field.enabled)("true"))
    if !field.enabled then close()

  private def open(): Unit = if !isOpen && field.enabled then
    list.textContent = ""
    offered.zipWithIndex.foreach { (value, index) =>
      val option = make.button("option") {
        close()
        pick(value)
      }
      option.id = s"$listId-$index"
      option.setAttribute("role", "option")
      option.setAttribute("tabindex", "-1")
      option.setAttribute("aria-selected", (value == field.value).toString)
      option.textContent = value
      if field.key == "font-family" then
        option.style.fontFamily = s"\"${value.replace("\"", "")}\", sans-serif"
      list.appendChild(option)
    }
    box.appendChild(list)
    set(input, "aria-expanded", "true")
    place()
    walk(offered.indexOf(field.value))
    window.addEventListener("scroll", away, true)
    window.addEventListener("resize", away)
    make.document.addEventListener("pointerdown", beside, true)

  // Over everything the pane is cut by, below the field or above it where there is more room.
  private def place(): Unit =
    val at    = box.getBoundingClientRect()
    val below = window.innerHeight - at.bottom - 8
    val above = at.top - 8
    val down  = below >= math.min(240.0, list.scrollHeight.toDouble) || below >= above
    list.style.left = s"${at.left}px"
    list.style.width = s"${at.width}px"
    list.style.maxHeight = s"${math.min(280.0, if down then below else above)}px"
    if down then list.style.top = s"${at.bottom + 2}px"
    else
      list.style.top = "auto"
      list.style.bottom = s"${window.innerHeight - at.top + 2}px"

  private def window: dom.Window = make.document.asInstanceOf[dom.HTMLDocument].defaultView

  private val away: js.Function1[dom.Event, Unit] = event =>
    event.target match
      case node: dom.Node if list.contains(node) => ()
      case _                                     => close()

  private val beside: js.Function1[dom.Event, Unit] = event =>
    event.target match
      case node: dom.Node if box.contains(node) => ()
      case _                                    => close()

  private def close(): Unit = if isOpen then
    box.removeChild(list)
    active = -1
    set(input, "aria-expanded", "false")
    set(input, "aria-activedescendant", None)
    window.removeEventListener("scroll", away, true)
    window.removeEventListener("resize", away)
    make.document.removeEventListener("pointerdown", beside, true)

  private def walk(to: Int): Unit =
    val options = list.children.toVector
    active = if options.isEmpty then -1 else math.max(-1, math.min(options.size - 1, to))
    options.zipWithIndex.foreach((option, index) =>
      set(option, "data-active", Option.when(index == active)(""))
    )
    set(input, "aria-activedescendant", Option.when(active >= 0)(s"$listId-$active"))
    if active >= 0 then
      val option = options(active).asInstanceOf[dom.html.Element]
      val top    = option.offsetTop.toDouble
      if top < list.scrollTop then list.scrollTop = top
      else if top + option.offsetHeight > list.scrollTop + list.clientHeight then
        list.scrollTop = top + option.offsetHeight - list.clientHeight

  override protected def key(event: dom.KeyboardEvent): Unit =
    val plain = !event.ctrlKey && !event.metaKey
    event.key match
      case "ArrowDown" | "ArrowUp" if plain =>
        event.preventDefault()
        if !isOpen then open()
        else walk(active + (if event.key == "ArrowDown" then 1 else -1))
      case "Enter" if plain && isOpen && active >= 0 =>
        event.preventDefault()
        val value = offered.lift(active)
        close()
        value.foreach(pick)
        if focused then input.select()
      case "Escape" if isOpen =>
        event.preventDefault()
        event.stopPropagation()
        close()
      case _ => super.key(event)

  override def commit(): Unit =
    super.commit()
    if !focused then close()

  override def dispose(): Unit = close()

/** Yes or no, or neither where the selection holds both. */
private[browserinspector] final class CheckField(first: InspectorField, desk: Desk)
    extends FieldView(first, desk):

  private val box = make.element("input", "check").asInstanceOf[dom.html.Input]
  box.setAttribute("type", "checkbox")
  box.id = name
  element.classList.add(part("field--check"))
  element.appendChild(box)
  element.appendChild(label())
  box.addEventListener("change", (_: dom.Event) => take(box.checked.toString))

  protected def control: dom.html.Element = box

  protected def draw(): Unit =
    box.checked = field.value == "true"
    box.asInstanceOf[js.Dynamic].indeterminate = field.value.isEmpty
    box.disabled = !field.enabled

/** One of several, from a list. */
private[browserinspector] final class ChoiceField(first: InspectorField, desk: Desk)
    extends FieldView(first, desk):

  private val select = make.element("select", "input").asInstanceOf[dom.html.Select]
  select.id = name
  private val box = make.element("div", "box", "box--choice")
  box.appendChild(select)
  box.appendChild(make.icon("keyboard_arrow_down", "chevron"))
  element.appendChild(label())
  element.appendChild(box)
  select.addEventListener("change", (_: dom.Event) => take(select.value))

  private var drawn = Vector.empty[(String, String)]

  protected def control: dom.html.Element = select

  protected def draw(): Unit =
    val options = field.kind match
      case Kind.Choice(options) => options.map(option => option.value -> option.label)
      case _                    => Vector.empty
    // Several values, or one that is none of the list: a line for that, which cannot be chosen.
    val known   = options.exists(_._1 == field.value)
    val offered = if known then options else ("" -> "") +: options
    if offered != drawn then
      drawn = offered
      select.textContent = ""
      offered.foreach { (value, label) =>
        val option = make.document.createElement("option").asInstanceOf[dom.html.Option]
        option.value = value
        option.textContent = label
        if value.isEmpty && label.isEmpty then option.setAttribute("hidden", "")
        select.appendChild(option)
      }
    select.value = if known then field.value else ""
    select.disabled = !field.enabled

/** One of a few, each a drawing. */
private[browserinspector] final class SegmentsField(first: InspectorField, desk: Desk)
    extends FieldView(first, desk):

  private val row = make.element("div", "segments")
  row.id = name
  row.setAttribute("role", "radiogroup")
  row.setAttribute("aria-labelledby", s"$name-label")
  element.appendChild(label("span"))
  element.appendChild(row)

  private val buttons = new Radios(row, value => take(value))

  protected def control: dom.html.Element = row

  protected def draw(): Unit =
    val options = field.kind match
      case Kind.Choice(options) => options
      case _                    => Vector.empty
    buttons.show(options, field.value, field.enabled) { option =>
      val made = make.button("segment")(buttons.pick(option.value))
      option.icon.foreach(icon => made.appendChild(make.icon(icon)))
      made
    }

/** Buttons of which one is chosen: one stop of the Tab key, the arrow keys choose. */
private[browserinspector] final class Radios(row: dom.html.Element, chosen: String => Unit):

  private var drawn = Vector.empty[(InspectorOption, dom.html.Button)]

  private def same(one: InspectorOption, other: InspectorOption): Boolean =
    one.value == other.value && one.label == other.label && one.icon == other.icon &&
      one.colour == other.colour

  def pick(value: String): Unit = chosen(value)

  def show(options: Vector[InspectorOption], value: String, enabled: Boolean)(
      make: InspectorOption => dom.html.Button
  ): Unit =
    val kept = drawn.size == options.size && drawn.zip(options).forall((a, b) => same(a._1, b))
    if !kept then
      drawn = options.map { option =>
        val button = make(option)
        button.setAttribute("role", "radio")
        button.setAttribute("aria-label", option.label)
        button.setAttribute("title", option.label)
        button.setAttribute("data-value", option.value)
        option -> button
      }
      arrange(row, drawn.map(_._2))
    val stop = drawn.find(_._1.value == value).orElse(drawn.headOption).map(_._2)
    drawn.foreach { (option, button) =>
      set(button, "aria-checked", (option.value == value).toString)
      set(button, "aria-disabled", Option.when(!enabled)("true"))
      set(button, "tabindex", if stop.exists(_ eq button) then "0" else "-1")
    }

  row.addEventListener(
    "keydown",
    (event: dom.KeyboardEvent) =>
      val step = event.key match
        case "ArrowRight" | "ArrowDown" => 1
        case "ArrowLeft" | "ArrowUp"    => -1
        case _                          => 0
      val at = drawn.indexWhere(_._2 eq event.target)
      if step != 0 && at >= 0 && !event.ctrlKey && !event.metaKey && !event.altKey then
        event.preventDefault()
        val (_, next) = drawn((at + step + drawn.size) % drawn.size)
        if next.getAttribute("aria-disabled") != "true" then
          next.focus()
          next.click()
  )

/** Colours to pick from: those of the design at once, the others and any of one's own behind a
  * button.
  */
private[browserinspector] final class ColourField(first: InspectorField, desk: Desk)
    extends FieldView(first, desk):

  private val box  = make.element("div", "colours")
  private val main = make.element("div", "swatches")
  private val rest = make.element("div", "swatches")
  private val own  = make.element("div", "own")

  box.id = name
  box.setAttribute("role", "group")
  box.setAttribute("aria-labelledby", s"$name-label")
  Vector(main, rest).foreach { row =>
    row.setAttribute("role", "radiogroup")
    row.setAttribute("aria-labelledby", s"$name-label")
  }

  private val front_  = new Radios(main, value => take(value))
  private val others  = new Radios(rest, value => take(value))
  private var unfolds = false

  private val more = make.button("more") {
    unfolds = !unfolds
    draw()
  }
  more.appendChild(make.icon("keyboard_arrow_down"))
  more.setAttribute("title", desk.word("inspector-more-colours"))
  more.setAttribute("aria-label", desk.word("inspector-more-colours"))

  // The browser's own picker, and the colour as a text beside it.
  private val picker = make.element("input", "picker").asInstanceOf[dom.html.Input]
  picker.setAttribute("type", "color")
  picker.setAttribute("aria-label", desk.word("inspector-own-colour"))
  picker.addEventListener("change", (_: dom.Event) => take(picker.value))

  private val typed = make.element("input", "input").asInstanceOf[dom.html.Input]
  typed.setAttribute("type", "text")
  typed.setAttribute("placeholder", "#rrggbb")
  typed.setAttribute("spellcheck", "false")
  typed.setAttribute("autocomplete", "off")
  typed.setAttribute("aria-label", desk.word("inspector-own-colour"))
  typed.addEventListener("change", (_: dom.Event) => commit())
  typed.addEventListener(
    "keydown",
    (event: dom.KeyboardEvent) =>
      if event.key == "Enter" then
        event.preventDefault()
        commit()
      else if event.key == "Escape" && isTyping then
        event.preventDefault()
        event.stopPropagation()
        typed.value = shown
  )

  own.appendChild(picker)
  own.appendChild(typed)
  element.classList.add(part("field--colours"))
  element.appendChild(label("span"))
  element.appendChild(box)

  private var shown = ""

  protected def control: dom.html.Element = box

  override def isTyping: Boolean = unfolds && typed.value.trim != shown

  override def commit(): Unit = if isTyping then
    val wanted = typed.value.trim.toLowerCase
    // `#fc0` is `#ffcc00`, and the sharp may be left out.
    val digits = wanted.stripPrefix("#")
    val full   = if digits.length == 3 then digits.flatMap(digit => s"$digit$digit") else digits
    shown = typed.value.trim
    take(s"#$full")

  protected def draw(): Unit =
    val options = field.kind match
      case Kind.Colour(options) => options
      case _                    => Vector.empty
    // The design's colours, or where there are none a line of the others.
    val named         = options.exists(option => option.colour.isDefined && option.main)
    val (front, back) =
      if named then options.partition(_.main) else options.splitAt(ColourField.Line)
    // The one there is stands in front, whatever it is.
    val there = back.filter(_.value == field.value)
    front_.show(front ++ there, field.value, field.enabled)(swatch(front_, _))
    others.show(back, field.value, field.enabled)(swatch(others, _))
    set(more, "aria-expanded", unfolds.toString)
    set(more, "aria-disabled", Option.when(!field.enabled)("true"))
    arrange(
      box,
      Vector(main, more) ++ Option.when(unfolds && back.nonEmpty)(rest) ++ Option.when(unfolds)(own)
    )
    val colour = Option(field.value).filter(_.startsWith("#")).getOrElse("")
    if !isTyping || !(make.document.asInstanceOf[dom.HTMLDocument].activeElement eq typed) then
      shown = colour
      if typed.value != colour then typed.value = colour
    if colour.nonEmpty then picker.value = colour
    picker.disabled = !field.enabled
    typed.disabled = !field.enabled

  private def swatch(radios: Radios, option: InspectorOption): dom.html.Button =
    val made = make.button("swatch")(radios.pick(option.value))
    option.colour match
      case Some(rgb) => made.style.backgroundColor = f"#${rgb & 0xffffff}%06x"
      case None      => made.classList.add(part("swatch--none"))
    made

private object ColourField:

  /** How many colours stand in one line, with the button for the others behind them. */
  val Line = 6
