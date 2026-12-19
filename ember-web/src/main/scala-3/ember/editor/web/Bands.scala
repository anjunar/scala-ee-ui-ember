package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{Color, FormatPropertyType}
import ember.editor.image.MediaReference
import ember.editor.section.SectionCarrier

// The web properties of a band (W2.2 of the add-ins' plan, 10.1). A band is a section of the document: the blocks
// between two section breaks. Its properties are in the setup of the section's node, beside the page vocabulary, which
// a page without pages has no use for. Unlike that vocabulary they are the band's own: the band after it begins without.

/** A web property of a band. */
sealed trait BandProperty extends SectionCarrier

private[web] def notNegative(length: Length, what: String): Unit =
  if length.toEmu < 0 then
    throw EditorContractViolation(s"$what is not negative: ${length.toEmu} EMU")

/** What stands behind a band's content: a colour, over it a gradient, over both a picture.
  *
  * The colour and the gradient show until the picture has come, and where it leaves space.
  */
final case class BandBackground(
    fill: Option[Color.Rgb] = None,
    gradient: Option[BandGradient] = None,
    picture: Option[BandPicture] = None
) extends BandProperty:
  if fill.isEmpty && gradient.isEmpty && picture.isEmpty then
    throw EditorContractViolation(
      "A background is a colour, a gradient or a picture: leave it out instead."
    )

  def propertyId: PropertyId = BandBackground.propertyId

object BandBackground extends FormatPropertyType[BandBackground]("ember.web.band-background/1")

/** A gradient from one colour to another.
  *
  * @param angle
  *   the direction it runs in, clockwise in degrees from upwards: 180 from top to bottom, 90 from
  *   left to right
  */
final case class BandGradient(from: Color.Rgb, to: Color.Rgb, angle: Int = 180):
  if angle < 0 || angle >= 360 then
    throw EditorContractViolation(s"A gradient runs in a direction of 0 to 359°: $angle")

/** The part of a band a background picture keeps in sight when it is cut to the band's shape. */
enum PictureFocus:
  case Center, Top, Bottom, Start, End

/** A picture behind a band, as large as it takes to fill it.
  *
  * @param dimmed
  *   how much the picture is darkened, 0 to 90 percent, so that light text on it can be read
  */
final case class BandPicture(
    source: MediaReference,
    focus: PictureFocus = PictureFocus.Center,
    dimmed: Int = 0
):
  if dimmed < 0 || dimmed > 90 then
    throw EditorContractViolation(s"A picture is darkened by 0 to 90 %: $dimmed")

/** How wide a band's content is: no wider than `content` and centred, or as wide as the band. The
  * band itself, and what stands behind it, always takes the whole width.
  */
final case class BandWidth(content: Option[Length]) extends BandProperty:
  content.foreach(width =>
    if width.toEmu <= 0 then
      throw EditorContractViolation(s"Content has a width: ${width.toEmu} EMU")
  )

  def propertyId: PropertyId = BandWidth.propertyId

object BandWidth extends FormatPropertyType[BandWidth]("ember.web.band-width/1"):

  /** As wide as the band. */
  val full: BandWidth = BandWidth(None)

  /** No wider than this, and centred. */
  def limited(width: Length): BandWidth = BandWidth(Some(width))

/** A least height: a length, or a share of the window's height in percent. */
enum BandMeasure:
  case Fixed(length: Length)
  case Window(percent: Int)

/** The least height of a band; it grows with its content. */
final case class BandHeight(least: BandMeasure) extends BandProperty:
  least match
    case BandMeasure.Fixed(length) => notNegative(length, "The height of a band")
    case BandMeasure.Window(percent) if percent < 1 || percent > 100 =>
      throw EditorContractViolation(s"A band takes 1 to 100 % of the window: $percent")
    case _ => ()

  def propertyId: PropertyId = BandHeight.propertyId

object BandHeight extends FormatPropertyType[BandHeight]("ember.web.band-height/1")

/** The space between a band's edges and its content. */
final case class BandPadding(
    top: Length = Length.zero,
    bottom: Length = Length.zero,
    start: Length = Length.zero,
    end: Length = Length.zero
) extends BandProperty:
  Vector(top, bottom, start, end).foreach(notNegative(_, "The space in a band"))

  def propertyId: PropertyId = BandPadding.propertyId

object BandPadding extends FormatPropertyType[BandPadding]("ember.web.band-padding/1")

/** Where a band's content stands when the band is higher than it needs. Across, the paragraphs' own
  * alignment says it.
  */
enum BandAlign:
  case Top, Center, Bottom

final case class BandAlignment(align: BandAlign) extends BandProperty:
  def propertyId: PropertyId = BandAlignment.propertyId

object BandAlignment extends FormatPropertyType[BandAlignment]("ember.web.band-alignment/1")

/** What a band is on the page, for assistive technology and search engines. */
enum BandPart:
  case Header, Navigation, Main, Footer

final case class BandRole(part: BandPart) extends BandProperty:
  def propertyId: PropertyId = BandRole.propertyId

object BandRole extends FormatPropertyType[BandRole]("ember.web.band-role/1")

/** The name of a band within its page, which links lead to: `#prices`. Of two bands with one name
  * the links lead to the first.
  *
  * @param name
  *   up to 64 letters of the Latin alphabet, digits, hyphens and underscores, beginning with a
  *   letter: what stands in an address as it is
  */
final case class BandAnchor(name: String) extends BandProperty:
  if !BandAnchor.accepts(name) then
    throw EditorContractViolation(s"Not a name a link leads to: `$name`")

  def propertyId: PropertyId = BandAnchor.propertyId

object BandAnchor extends FormatPropertyType[BandAnchor]("ember.web.band-anchor/1"):
  private val Name = "[A-Za-z][A-Za-z0-9_-]{0,63}"

  def accepts(name: String): Boolean = name.matches(Name)

/** The edge of the window a band stays at while the page scrolls past it. */
enum BandEdge:
  case Top, Bottom

final case class BandSticky(edge: BandEdge) extends BandProperty:
  def propertyId: PropertyId = BandSticky.propertyId

object BandSticky extends FormatPropertyType[BandSticky]("ember.web.band-sticky/1")
