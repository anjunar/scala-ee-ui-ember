package ember.editor.webactions

import ember.editor.actions.{ActionText, DocumentActions, Measures, ThemeColours}
import ember.editor.core.*
import ember.editor.format.{Color, ThemeNode}
import ember.editor.toolbar.*

/** The fields of the web dialogs: how they show a length, a colour and a choice, and how they read
  * them back. A web page's lengths are pixels; the other units of the dialogs are read too.
  */
private[webactions] final class WebFields(text: ActionText, theme: () => ThemeNode):

  private val measures = new Measures(text)

  def show(length: Length): String =
    s"${measures.number(length.toEmu.toDouble / Length.PerPixel)} px"

  /** Nothing for a length of none, so that a form of many says only what there is. */
  def shown(length: Length): String = if length.toEmu == 0 then "" else show(length)

  private def parse(typed: String): Option[Length] =
    val value = typed.trim.toLowerCase
    val found =
      if value.endsWith("px") || value.lastOption.exists(_.isDigit) then
        measures.parseNumber(value.stripSuffix("px")).flatMap(Length.ofUnits(_, Length.PerPixel))
      else measures.parse(value, "pt")
    found.filter(!_.isNegative)

  /** The length typed in a field, none for an empty one. */
  def length(values: Map[String, String], key: String): Either[EditorError, Option[Length]] =
    values.getOrElse(key, "").trim match
      case ""    => Right(None)
      case typed =>
        parse(typed).map(Some(_)).toRight(ToolbarFailure(text("not-a-length", text(key))))

  /** The percentage typed in a field, none for an empty one. */
  def percent(values: Map[String, String], key: String): Either[EditorError, Option[Int]] =
    values.getOrElse(key, "").trim.stripSuffix("%").trim match
      case ""    => Right(None)
      case typed =>
        typed.toIntOption
          .filter(value => value >= 0 && value <= 100)
          .map(Some(_))
          .toRight(ToolbarFailure(text("web-not-a-share", text(key))))

  def field(key: String, value: String, suggestions: String*): FormField =
    FormField.Text(key, text(key), value, suggestions.toVector)

  /** One of fixed values, named by their keys. */
  def choice[A](
      key: String,
      options: Vector[(String, A)],
      chosen: A,
      named: Boolean = true
  ): FormField =
    FormField.Choice(
      key,
      text(key),
      options.map((value, _) =>
        // The last one is a value of the document's own, without a word for it.
        val own = !named && options.lastOption.exists(_._1 == value)
        FormOption(value, if own then value else text(s"$key-$value"))
      ),
      options.find(_._2 == chosen).fold("")(_._1)
    )

  def chosen[A](values: Map[String, String], key: String, options: Vector[(String, A)]): Option[A] =
    values.get(key).flatMap(value => options.find(_._1 == value)).map(_._2)

  /** The colours of the design by their names, then the editor's, the one there is even when it is
    * none of them, and none.
    */
  def colour(key: String, value: Option[Color.Rgb], none: String = "web-none"): FormField =
    val now    = theme()
    val design = now.colors.map(color =>
      FormOption(hex(color.value), ThemeColours.name(color.slot, text), Some(color.value))
    )
    val usual = DocumentActions.colors.map(rgb => FormOption(hex(rgb), hex(rgb), Some(rgb)))
    val there = value
      .map(now.valueOf)
      .map(rgb => FormOption(hex(rgb), hex(rgb), Some(rgb)))
    FormField.Choice(
      key,
      text(key),
      FormOption("none", text(none)) +: (design ++ usual ++ there).distinctBy(_.value),
      value.fold("none")(colour => hex(now.valueOf(colour)))
    )

  def colourOf(values: Map[String, String], key: String): Option[Color.Rgb] =
    values
      .get(key)
      .filter(_ != "none")
      .flatMap(Color.parseHex)
      .map(chosen => theme().colorOf(chosen.value))

  private def hex(rgb: Int): String = f"#$rgb%06x"
