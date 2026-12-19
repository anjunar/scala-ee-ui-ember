package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{Color, FormatPropertyType, ThemeNode, ThemeSlot}
import ember.editor.image.MediaReference
import ember.editor.section.{FirstSectionNode, SectionCarrier, SectionNode}

// The web properties of a band (W2.2 of the add-ins' plan, 10.1). A band is a section of the document: the blocks
// between two section breaks. Its properties are in the setup of the section's node, beside the page vocabulary, which
// a page without pages has no use for. Unlike that vocabulary they are the band's own: the band after it begins without.

/** A web property of a band. */
sealed trait BandProperty extends SectionCarrier

private[web] def notNegative(length: Length, what: String): Unit =
  if length.toEmu < 0 then
    throw EditorContractViolation(s"$what is not negative: ${length.toEmu} EMU")

private[web] def share(value: Int, least: Int, most: Int, what: String): Unit =
  if value < least || value > most then
    throw EditorContractViolation(s"$what is $least to $most %: $value")

/** What stands behind a band's content: a colour, over it a gradient, over both what shines from
  * places of its own, over all a picture.
  *
  * The colour and the gradient show until the picture has come, and where it leaves space. In a
  * band with a [[BandStyle]] a background without a colour of its own has what it leaves open from
  * the style: a picture stands on the style's colour.
  *
  * @param glows
  *   the first one on top
  */
final case class BandBackground(
    fill: Option[Color.Rgb] = None,
    gradient: Option[BandGradient] = None,
    picture: Option[BandPicture] = None,
    glows: Vector[BandGlow] = Vector.empty
) extends BandProperty:
  if fill.isEmpty && gradient.isEmpty && picture.isEmpty && glows.isEmpty then
    throw EditorContractViolation(
      "A background is a colour, a gradient, a glow or a picture: leave it out instead."
    )

  def propertyId: PropertyId = BandBackground.propertyId

  override def over(earlier: FormatProperty): FormatProperty = earlier match
    case below: BandBackground if fill.isEmpty =>
      BandBackground(
        below.fill,
        gradient.orElse(below.gradient),
        picture.orElse(below.picture),
        if glows.isEmpty then below.glows else glows
      )
    case _ => this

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

/** A colour that shines from a place of a band and fades into nothing around it, all in percent of
  * the band.
  *
  * @param strength
  *   how much of the colour there is at the place itself
  * @param x
  *   the place, from the left
  * @param y
  *   the place, from the top
  * @param width
  *   how far to both sides it reaches
  * @param height
  *   how far up and down it reaches
  */
final case class BandGlow(
    color: Color.Rgb,
    strength: Int,
    x: Int,
    y: Int,
    width: Int = 50,
    height: Int = 50
):
  share(strength, 1, 100, "The strength of a glow")
  Vector(x, y).foreach(share(_, 0, 100, "The place of a glow"))
  Vector(width, height).foreach(share(_, 1, 200, "The size of a glow"))

/** The part of a picture that stays in sight when it is cut to another shape, in percent of what is
  * cut off: 0 and 0 keeps the corner above at the left, 100 and 100 the one below at the right.
  */
final case class PictureFocus(x: Int, y: Int):
  Vector(x, y).foreach(share(_, 0, 100, "The part of a picture to keep"))

object PictureFocus:
  val Center: PictureFocus = PictureFocus(50, 50)
  val Top: PictureFocus    = PictureFocus(50, 0)
  val Bottom: PictureFocus = PictureFocus(50, 100)
  val Start: PictureFocus  = PictureFocus(0, 50)
  val End: PictureFocus    = PictureFocus(100, 50)

/** The part of a band a picture stands in. */
enum PictureArea:

  /** Behind the whole band. */
  case Whole

  /** At one side, from top to bottom, over `share` percent of the width. */
  case Beside(side: PictureSide, share: Int)

  /** Across the top, `height` high; the content begins below. */
  case Above(height: Length)

enum PictureSide:
  case Start, End

/** An edge of a picture that passes over into what is behind it.
  *
  * @param reach
  *   how far into the picture, in percent of it
  * @param rest
  *   how much of the picture is left at the edge itself, in percent
  */
final case class PictureFade(edge: PictureEdge, reach: Int, rest: Int = 0):
  share(reach, 1, 100, "The reach of a fade")
  share(rest, 0, 99, "What a fade leaves")

enum PictureEdge:
  case Start, End, Top, Bottom

/** A picture behind a band, as large as it takes to fill its part of it.
  *
  * @param dimmed
  *   how much the picture is darkened, 0 to 90 percent, so that light text on it can be read
  * @param fades
  *   the edges where it passes over into the band's colour, so that text beside it can be read
  * @param description
  *   what it shows, for who cannot see it; empty for an ornament
  */
final case class BandPicture(
    source: MediaReference,
    focus: PictureFocus = PictureFocus.Center,
    dimmed: Int = 0,
    area: PictureArea = PictureArea.Whole,
    fades: Vector[PictureFade] = Vector.empty,
    description: String = ""
):
  share(dimmed, 0, 90, "How much a picture is darkened")
  area match
    case PictureArea.Beside(_, part) => share(part, 10, 90, "The part of a picture")
    case PictureArea.Above(height) if height.toEmu <= 0 =>
      throw EditorContractViolation(s"A picture has a height: ${height.toEmu} EMU")
    case _ => ()
  if fades.map(_.edge).distinct.length != fades.length then
    throw EditorContractViolation("An edge of a picture fades once.")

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

/** What bands of one kind have in common, under a name authors choose it by: a dark band, a band
  * for an invitation.
  *
  * @param id
  *   what a band names it by ([[StyledBand]]), and a style sheet (`data-ember-style`)
  * @param name
  *   what an author reads
  * @param colors
  *   the colours some slots of the theme have within such a band: what stands in it in the colour
  *   of a slot has the colour it has here, so that a heading can be read on a dark band as on a
  *   light one
  * @param setup
  *   the properties of the band, which the band's own stand over
  */
final case class BandStyle(
    id: String,
    name: String,
    colors: Vector[ThemeSlot] = Vector.empty,
    setup: FormatSet = FormatSet.empty
):
  if !BandAnchor.accepts(id) then
    throw EditorContractViolation(s"Not the id of a band's style: `$id`")
  if name.trim.isEmpty || name.length > 80 then
    throw EditorContractViolation(s"A band's style has a name of up to 80 characters: `$name`")
  if colors.map(_.slot).distinct.length != colors.length then
    throw EditorContractViolation("A band's style has one colour for a slot.")
  colors
    .find(color => !ThemeNode.slots.contains(color.slot))
    .foreach(color => throw EditorContractViolation(s"Not a slot of a theme: `${color.slot}`"))
  setup.properties
    .find(property => !BandStyle.takes(property))
    .foreach(property =>
      throw EditorContractViolation(
        s"A band's style does not say this: `${property.propertyId.value}`"
      )
    )

  /** The theme as it is within such a band. */
  def within(theme: ThemeNode): ThemeNode =
    if colors.isEmpty then theme
    else
      val here = colors.map(_.slot).toSet
      theme.copy(colors = theme.colors.filterNot(color => here(color.slot)) ++ colors)

object BandStyle:

  // A name and a style are a band's own.
  private def takes(property: FormatProperty): Boolean = property match
    case _: BandAnchor | _: StyledBand => false
    case _: BandProperty               => true
    case _                             => false

/** The styles of a design's bands, for a theme to say ([[ember.editor.format.ThemeNode.setup]]). */
final case class BandStyles(styles: Vector[BandStyle]) extends FormatProperty:
  if styles.map(_.id).distinct.length != styles.length then
    throw EditorContractViolation("Two styles of bands have one id.")

  def propertyId: PropertyId = BandStyles.propertyId

  def style(id: String): Option[BandStyle] = styles.find(_.id == id)

object BandStyles extends FormatPropertyType[BandStyles]("ember.web.band-styles/1"):

  /** The styles a theme has. */
  def in(theme: ThemeNode): Vector[BandStyle] =
    theme.setup.get(BandStyles).fold(Vector.empty)(_.styles)

  override def validate(
      property: BandStyles,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a theme has styles of bands.")(_ => false)

/** The style of a band, by its id in the theme's [[BandStyles]]. Without one of that id in the
  * theme the band has none.
  */
final case class StyledBand(style: String) extends BandProperty:
  if !BandAnchor.accepts(style) then
    throw EditorContractViolation(s"Not the id of a band's style: `$style`")

  def propertyId: PropertyId = StyledBand.propertyId

object StyledBand extends FormatPropertyType[StyledBand]("ember.web.styled-band/1")

/** A band as its own setup and its style in a theme say together. */
private[web] final case class BandDress(
    setup: FormatSet,
    theme: ThemeNode,
    style: Option[BandStyle]
)

private[web] object BandDress:

  def of(setup: FormatSet, theme: ThemeNode): BandDress =
    setup.get(StyledBand).flatMap(named => BandStyles.in(theme).find(_.id == named.style)) match
      case Some(style) =>
        BandDress(style.setup.overlaid(setup), style.within(theme), Some(style))
      case None => BandDress(setup, theme, None)

  /** The blocks that stand in a band whose style has colours, each with the style. */
  def coloured(document: DocumentRead, theme: ThemeNode): Map[NodeId, BandStyle] =
    if !BandStyles.in(theme).exists(_.colors.nonEmpty) then Map.empty
    else
      val found = Map.newBuilder[NodeId, BandStyle]
      var style = of(FirstSectionNode.of(document).fold(FormatSet.empty)(_.setup), theme).style
      document.childrenOf(document.rootId).foreach { id =>
        document.node(id) match
          case Some(marker: SectionNode) => style = of(marker.setup, theme).style
          case _ => style.filter(_.colors.nonEmpty).foreach(found += id -> _)
      }
      found.result()
