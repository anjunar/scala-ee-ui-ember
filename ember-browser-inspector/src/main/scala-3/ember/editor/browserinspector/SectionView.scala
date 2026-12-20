package ember.editor.browserinspector

import ember.editor.actions.{BoundButton, BoundLine, BoundSection, InspectorField}
import ember.editor.documentcontrol.{InspectorPanel, InspectorPanelView}
import org.scalajs.dom

import scala.collection.mutable

import InspectorDom.*

/** A section of the pane: its heading, which folds it, and what it has. */
private[browserinspector] sealed abstract class SectionView(
    val id: String,
    val order: Int,
    title: String,
    opened: Boolean,
    make: InspectorDom,
    folded: (String, Boolean) => Unit
):

  private val bodyId = nextId()

  val element: dom.html.Element = make.element("section", "section")
  element.setAttribute("data-section", id)

  protected val body: dom.html.Element = make.element("div", "lines")
  body.id = bodyId

  private var open = opened

  private val heading = make.button("heading") {
    open = !open
    show()
    folded(id, open)
    if open then refresh()
  }
  heading.id = s"$bodyId-title"
  heading.setAttribute("aria-controls", bodyId)
  heading.appendChild(make.span(title))
  heading.appendChild(make.icon("keyboard_arrow_up", "chevron"))
  element.setAttribute("aria-labelledby", heading.id)

  private val top = make.element("h3", "title")
  top.appendChild(heading)
  element.appendChild(top)
  element.appendChild(body)
  show()

  private def show(): Unit =
    set(heading, "aria-expanded", open.toString)
    hide(body, !open)

  def isOpen: Boolean = open

  /** Opens it for one who asks for its fields; that is not remembered. */
  def unfold(): Unit = if !open then
    open = true
    show()
    refresh()

  def refresh(): Unit

  /** Takes over what is typed and not taken over yet. */
  def commit(): Unit

  /** Whether something is typed that is not taken over yet. */
  def isTyping: Boolean

  def dispose(): Unit

/** A section over the editor's items. */
private[browserinspector] final class LinesSection(
    section: BoundSection,
    opened: Boolean,
    desk: Desk,
    press: BoundButton => Unit,
    folded: (String, Boolean) => Unit
) extends SectionView(section.id, section.order, section.title, opened, desk.make, folded):

  private val lines: Vector[LineView] = section.lines.map {
    case buttons: BoundLine.Buttons => new ButtonsView(buttons, desk, press)
    case toggles: BoundLine.Toggles => new TogglesView(toggles, desk, press)
    case fields: BoundLine.Fields   => new FieldsView(fields, desk)
  }
  lines.foreach(line => body.appendChild(line.element))

  /** The buttons one sees here. */
  def buttons: Vector[String] = if isOpen then lines.flatMap(_.buttons) else Vector.empty

  /** Leaves out the buttons that stand further up already: one command, one button. */
  def leaveOut(above: Set[String]): Unit = lines.foreach(_.leaveOut(above))

  def refresh(): Unit   = if isOpen then lines.foreach(_.refresh())
  def commit(): Unit    = lines.foreach(_.commit())
  def isTyping: Boolean = lines.exists(_.isTyping)
  def dispose(): Unit   = lines.foreach(_.dispose())

/** A section an addition draws. */
private[browserinspector] final class PanelSection(
    val panel: InspectorPanel,
    opened: Boolean,
    make: InspectorDom,
    folded: (String, Boolean) => Unit
) extends SectionView(panel.id, panel.order, panel.title, opened, make, folded):

  private var view = Option.empty[InspectorPanelView]

  body.classList.add(part("panel"))

  /** Builds the component, once the section is in the page. */
  def mount(): Unit = if view.isEmpty then view = Some(panel.mount(body))

  def refresh(): Unit   = view.foreach(_.refresh())
  def commit(): Unit    = view.foreach(_.commit())
  def isTyping: Boolean = view.exists(_.isTyping)

  def focus(): Boolean =
    unfold()
    view.exists(_.focus())

  def dispose(): Unit =
    view.foreach(_.dispose())
    view = None

/** A line of a section. */
private[browserinspector] sealed trait LineView:
  def element: dom.html.Element
  def refresh(): Unit
  def buttons: Vector[String]            = Vector.empty
  def leaveOut(above: Set[String]): Unit = ()
  def commit(): Unit                     = ()
  def isTyping: Boolean                  = false
  def dispose(): Unit                    = ()

/** Commands with their words, two beside each other. */
private[browserinspector] final class ButtonsView(
    line: BoundLine.Buttons,
    desk: Desk,
    press: BoundButton => Unit
) extends LineView:

  val element: dom.html.Element = desk.make.element("div", "buttons")

  private val made = line.buttons.map { button =>
    val made = desk.make.button("button")(press(button))
    made.setAttribute("data-item", button.id)
    if button.removes then made.classList.add(part("button--removes"))
    button.icon.foreach(icon => made.appendChild(desk.make.icon(icon)))
    made.appendChild(desk.make.span(button.label))
    button -> made
  }
  private var shown = made
  arrange(element, made.map(_._2))

  override def buttons: Vector[String] = shown.map(_._1.id)

  override def leaveOut(above: Set[String]): Unit =
    shown = made.filterNot((button, _) => above(button.id))
    arrange(element, shown.map(_._2))
    hide(element, shown.isEmpty)

  def refresh(): Unit = shown.foreach { (button, made) =>
    val state = button.state
    set(made, "aria-disabled", Option.when(!state.enabled)("true"))
    set(made, "aria-pressed", state.pressed)
  }

/** Commands that are on or off, as drawings in a row. */
private[browserinspector] final class TogglesView(
    line: BoundLine.Toggles,
    desk: Desk,
    press: BoundButton => Unit
) extends LineView:

  private val labelId = nextId()

  val element: dom.html.Element = desk.make.element("div", "field")

  private val label = desk.make.span(line.label, "label")
  label.id = labelId
  private val row = desk.make.element("div", "segments")
  row.setAttribute("role", "group")
  row.setAttribute("aria-labelledby", labelId)
  element.appendChild(label)
  element.appendChild(row)

  private val toggles = line.toggles.map { toggle =>
    val made = desk.make.button("segment")(press(toggle))
    made.setAttribute("data-item", toggle.id)
    made.setAttribute("aria-label", toggle.label)
    made.setAttribute("title", toggle.label)
    made.appendChild(
      toggle.icon.fold[dom.Node](desk.make.span(toggle.label.take(1)))(desk.make.icon(_))
    )
    row.appendChild(made)
    toggle -> made
  }

  def refresh(): Unit = toggles.foreach { (toggle, made) =>
    val state = toggle.state
    set(made, "aria-disabled", Option.when(!state.enabled)("true"))
    set(made, "aria-pressed", state.pressed.getOrElse("false"))
  }

/** Fields under each other. One that stays the same field stays the same element, and keeps the
  * focus and what is being typed.
  */
private[browserinspector] final class FieldsView(line: BoundLine.Fields, desk: Desk)
    extends LineView:

  val element: dom.html.Element = desk.make.element("div", "fields")

  private val known = mutable.LinkedHashMap.empty[String, (String, FieldView)]

  private def views: Vector[FieldView] = known.valuesIterator.map(_._2).toVector

  def refresh(): Unit =
    val fields = line.fields
    (known.keySet.toSet -- fields.map(_.key)).foreach { key =>
      known(key)._2.dispose()
      known -= key
    }
    arrange(element, fields.map(view(_).element))

  private def view(field: InspectorField): FieldView =
    val shape = FieldView.shape(field)
    known.get(field.key) match
      case Some((`shape`, view)) =>
        view.update(field)
        view
      case other =>
        other.foreach(_._2.dispose())
        val made = FieldView.of(field, desk)
        known(field.key) = shape -> made
        made

  override def commit(): Unit    = views.filter(_.isTyping).foreach(_.commit())
  override def isTyping: Boolean = views.exists(_.isTyping)
  override def dispose(): Unit   = views.foreach(_.dispose())
