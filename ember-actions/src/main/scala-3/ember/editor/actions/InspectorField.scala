package ember.editor.actions

import ember.editor.core.EditorError
import ember.editor.ribbon.*
import ember.editor.toolbar.*

/** A field of an inspector as a renderer draws it: its name, what it says now, and how it is
  * changed. The value of an item and the field of a dialog are the same here, and their values are
  * texts.
  *
  * @param value
  *   what it says; empty where the selection holds several, as for a choice with none of its
  *   options
  * @param problem
  *   why what was typed is not taken over
  */
final class InspectorField private[actions] (
    val key: String,
    val label: String,
    val kind: InspectorField.Kind,
    val value: String,
    val enabled: Boolean,
    val problem: Option[String],
    write: String => Either[EditorError, Unit],
    drop: () => Unit = () => (),
    step: Boolean => Option[String] = _ => None
):

  /** Takes a new value over into the document, or says why not. */
  def set(value: String): Either[EditorError, Unit] = write(value)

  /** Lets go of a value that was refused: the next reading shows the document's. */
  def restore(): Unit = drop()

  /** The next larger or smaller value, of a field that is a number, with or without a unit. */
  def next(up: Boolean): Option[String] = step(up)

object InspectorField:

  /** What a field is drawn as. */
  enum Kind:

    /** A line of text; `stepping` for a number, which the arrow keys change. */
    case Text(suggestions: Vector[String] = Vector.empty, stepping: Boolean = false)

    /** A text of several lines. */
    case Lines(rows: Int)

    /** A text that is not shown. */
    case Secret

    case Choice(options: Vector[InspectorOption])

    /** Colours to pick from, and any other as `#rrggbb`. */
    case Colour(options: Vector[InspectorOption])

    /** Yes or no, `true` or `false`. */
    case Check

  /** The field of a dialog's form. */
  private[actions] def of(
      field: FormField,
      label: String,
      icons: Map[String, String],
      form: LiveForm,
      measures: Measures,
      run: (=> Either[EditorError, Unit]) => Either[EditorError, Unit]
  ): InspectorField =
    val kind = field match
      case text: FormField.Text     => Kind.Text(text.suggestions)
      case lines: FormField.Lines   => Kind.Lines(lines.rows)
      case _: FormField.Secret      => Kind.Secret
      case _: FormField.Check       => Kind.Check
      case choice: FormField.Choice =>
        val options = choice.options.map(option =>
          new InspectorOption(
            option.value,
            option.label,
            icons.get(option.value),
            option.color,
            // A colour of the design has a name, the others are their own.
            option.color.isEmpty || option.label != option.value
          )
        )
        if options.exists(_.colour.isDefined) then Kind.Colour(options) else Kind.Choice(options)
    new InspectorField(
      field.key,
      label,
      kind,
      field.value,
      enabled = true,
      form.problem(field.key),
      value => run(form.set(field.key, value)),
      () => form.restore(field.key),
      kind match
        case Kind.Text(Vector(), _) => up => next(field.value, up, measures)
        case _                      => _ => None
    )

  private val Measured = "(-?[0-9]+(?:[.,][0-9]+)?)(\\s*)(%|[a-zA-Z]{2})?".r

  /** The number at the start of `text` one step further, with the unit behind it: a millimetre, or
    * one of every other unit. What is not below zero does not get there.
    */
  private[actions] def next(text: String, up: Boolean, measures: Measures): Option[String] =
    text.trim match
      case Measured(number, gap, unit) =>
        measures.parseNumber(number).map { value =>
          val step = Option(unit).map(_.toLowerCase) match
            case Some("cm" | "in") => 0.1
            case _                 => 1.0
          val moved = math.rint((value + (if up then step else -step)) * 100) / 100
          val shown = if value >= 0 then math.max(0, moved) else moved
          measures.number(shown) + gap + Option(unit).getOrElse("")
        }
      case _ => None

  /** The value of an item. What it refuses, it says once: nothing is kept. */
  private[actions] def of(
      item: BoundItem,
      label: String,
      refused: Option[(String, String)],
      colours: () => Vector[(Int, String)],
      write: String => Either[EditorError, Unit],
      drop: () => Unit
  ): InspectorField =
    def made(
        id: String,
        kind: Kind,
        enabled: Boolean,
        value: String,
        step: Boolean => Option[String] = _ => None
    ) =
      new InspectorField(
        id,
        label,
        kind,
        refused.fold(value)(_._1),
        enabled,
        refused.map(_._2),
        write,
        drop,
        step
      )
    item match
      case command: BoundCommand =>
        val state = command.state
        made(
          command.id,
          Kind.Check,
          state.enabled,
          state.pressed
            .filter(_ != "mixed")
            .getOrElse(if state.pressed.isEmpty then "false" else "")
        )
      case choice: BoundChoice =>
        val state = choice.state
        made(
          choice.id,
          Kind.Choice(
            choice.options.zipWithIndex.map((option, index) =>
              new InspectorOption(index.toString, option.name, option.icon)
            )
          ),
          state.enabled,
          state.current.fold("")(_.toString)
        )
      case gallery: BoundGallery =>
        val state = gallery.state
        made(
          gallery.id,
          Kind.Choice(
            gallery.entries.zipWithIndex.map((entry, index) =>
              new InspectorOption(index.toString, RibbonLabels.plain(entry.label))
            )
          ),
          state.enabled,
          state.current.fold("")(_.toString)
        )
      case value: BoundValue =>
        val state = value.state
        made(value.id, Kind.Text(value.suggestions), state.enabled, state.current.getOrElse(""))
      case colour: BoundColour =>
        val state   = colour.state
        val names   = colours().toMap
        val offered = colour.suggestions ++ state.current.flatten
        val options = colour.none.map(name => new InspectorOption(NoColour, name)).toVector ++
          offered.distinct.map(rgb =>
            new InspectorOption(
              hexOf(rgb),
              names.getOrElse(rgb, hexOf(rgb)),
              None,
              Some(rgb),
              names.contains(rgb)
            )
          )
        made(
          colour.id,
          Kind.Colour(options),
          state.enabled,
          state.current.fold("")(_.fold(NoColour)(hexOf))
        )
      case number: ToolbarNumber =>
        val state = number.state()
        made(
          number.id,
          Kind.Text(stepping = true),
          state.enabled,
          state.current.fold("")(number.show),
          up => Some(number.show(number.next(number.state().current, up)))
        )

  /** Gives an item the value a field has. */
  private[actions] def write(item: BoundItem, value: String): Either[EditorError, Unit] =
    item match
      case command: BoundCommand =>
        command.run((_: DialogForm) => ())
      case choice: BoundChoice   => value.toIntOption.fold(Right(()))(choice.choose)
      case gallery: BoundGallery => value.toIntOption.fold(Right(()))(gallery.choose)
      case text: BoundValue      => text.commit(value)
      case colour: BoundColour   =>
        if value == NoColour then colour.set(None)
        else
          rgbOf(value) match
            case Some(rgb) => colour.set(Some(rgb))
            case None      => Left(ToolbarFailure(s"${colour.name}: $value"))
      case number: ToolbarNumber =>
        val state = number.state()
        if !state.enabled || state.current.map(number.show).contains(value.trim) then Right(())
        else
          number.parse(value.trim) match
            case Some(parsed) => number.set(number.within(parsed))
            case None => Left(ToolbarFailure(s"${RibbonLabels.plain(number.label)}: $value"))

  // No colour of its own: automatic, or none.
  private val NoColour = "none"

  private def hexOf(rgb: Int): String = f"#${rgb & 0xffffff}%06x"

  private def rgbOf(text: String): Option[Int] =
    Option.when(text.matches("#[0-9a-fA-F]{6}"))(Integer.parseInt(text.drop(1), 16))

/** An option of a choice, or a colour.
  *
  * @param main
  *   whether it is one of those to show first: a colour of the design
  */
final class InspectorOption private[actions] (
    val value: String,
    val label: String,
    val icon: Option[String] = None,
    val colour: Option[Int] = None,
    val main: Boolean = true
)
