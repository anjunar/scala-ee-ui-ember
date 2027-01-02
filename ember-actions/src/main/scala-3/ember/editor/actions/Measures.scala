package ember.editor.actions

import ember.editor.core.Length

/** Lengths and numbers as the dialogs show them and read them back: in the unit of the text
  * (centimetres in German, inches in English, pixels where an application says `px` for a web page)
  * or in points, with the text's decimal separator. Reading takes either separator and any of `cm`,
  * `mm`, `in`, `"`, `pt` and `px`; a number without a unit is in the field's unit.
  */
final class Measures(text: ActionText):

  private val separator = text("decimal")

  /** The unit lengths of indents are shown in: `cm`, `in` or `px`. */
  val unit: String = text("length-unit") match
    case known @ ("in" | "px") => known
    case _                     => "cm"

  /** The unit of the spaces between lines and paragraphs: points as in print, or pixels where all
    * other lengths are in pixels.
    */
  val spacing: String = if unit == "px" then "px" else "pt"

  /** A number that goes with the unit, such as the step of a field. */
  private[actions] def by(centimetres: Double, inches: Double, pixels: Double): Double =
    unit match
      case "in" => inches
      case "px" => pixels
      case _    => centimetres

  private def perUnit(name: String): Option[Double] = name match
    case "cm"        => Some(Length.PerMillimetre * 10.0)
    case "mm"        => Some(Length.PerMillimetre.toDouble)
    case "in" | "\"" => Some(Length.PerInch.toDouble)
    case "pt"        => Some(Length.PerPoint.toDouble)
    case "px"        => Some(Length.PerPixel.toDouble)
    case _           => None

  /** A number with at most two decimals, without trailing zeros. */
  def number(value: Double): String =
    val rounded = BigDecimal(value).setScale(2, BigDecimal.RoundingMode.HALF_UP).bigDecimal
    val plain   = rounded.stripTrailingZeros.toPlainString
    plain.replace(".", separator)

  /** A length in `in` (`cm`, `in` or `px`, else `pt`), with its unit. */
  def show(length: Length, in: String): String =
    s"${number(length.toEmu / perUnit(in).getOrElse(Length.PerPoint.toDouble))} $in"

  /** A typed number, either separator. */
  def parseNumber(typed: String): Option[Double] =
    typed.trim.replace(',', '.').toDoubleOption.filter(value => !value.isNaN && !value.isInfinite)

  /** A typed length; a bare number is in `default`. */
  def parse(typed: String, default: String): Option[Length] =
    val value        = typed.trim.toLowerCase
    val named        = Vector("cm", "mm", "in", "\"", "pt", "px").find(value.endsWith)
    val (digits, in) = named match
      case Some(name) => (value.dropRight(name.length).trim, name)
      case None       => (value, default)
    for
      number <- parseNumber(digits)
      per    <- perUnit(in)
      length <- Length.ofUnits(number, per.toInt)
    yield length
