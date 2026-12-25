package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{Color, FormatPropertyType, WordsFormat}
import ember.editor.image.ImageNode
import ember.editor.richtext.{HeadingNode, ParagraphNode, StandardMarks}
import ember.editor.table.{TableCellNode, TableNode}

// The web properties of blocks and pictures (W2.2 of the add-ins' plan, 10.1). A paragraph and a heading take them from
// their style as well, as any paragraph property.

private def onlyOn(node: FormattedNode, what: String)(
    fits: FormattedNode => Boolean
): Vector[Violation] =
  if fits(node) then Vector.empty
  else
    Vector(
      Violation.NodeRejected(node.id, what, DiagnosticPath.node(node.id.value).field("format"))
    )

// A style is no place of its own: what it says is checked where a block takes it.
private def isBox(node: FormattedNode): Boolean = node match
  case _: ParagraphNode | _: HeadingNode | _: TableNode | _: TableCellNode | _: ImageNode => true
  case _                                                                                  => false

private def isText(node: FormattedNode): Boolean = node match
  case _: ParagraphNode | _: HeadingNode => true
  case _                                 => false

/** Rounded corners of a block, a cell or a picture. */
final case class Corners(radius: Length) extends FormatProperty:
  if radius.toEmu <= 0 then
    throw EditorContractViolation(s"Round corners have a radius: ${radius.toEmu} EMU")

  def propertyId: PropertyId = Corners.propertyId

object Corners extends FormatPropertyType[Corners]("ember.web.corners/1"):
  override def validate(
      property: Corners,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a block, a cell or a picture has corners.")(isBox)

/** How far a block seems to stand above the page. */
enum ShadowDepth:
  case Low, Medium, High

final case class Shadow(depth: ShadowDepth) extends FormatProperty:
  def propertyId: PropertyId = Shadow.propertyId

object Shadow extends FormatPropertyType[Shadow]("ember.web.shadow/1"):
  override def validate(
      property: Shadow,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a block, a cell or a picture has a shadow.")(isBox)

/** Sheets that seem to lie behind a block, a cell or a picture and show at its edges: a frame that
  * is shifted against a picture, a coloured sheet under a card.
  *
  * @param sheets
  *   the one on top first
  */
final case class Backdrop(sheets: Vector[BackSheet]) extends FormatProperty:
  if sheets.isEmpty || sheets.length > 4 then
    throw EditorContractViolation(s"1 to 4 sheets lie behind a block: ${sheets.length}")

  def propertyId: PropertyId = Backdrop.propertyId

object Backdrop extends FormatPropertyType[Backdrop]("ember.web.backdrop/1"):
  override def validate(
      property: Backdrop,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only behind a block, a cell or a picture lies a sheet.")(isBox)

/** A sheet as large as what lies on it.
  *
  * @param right
  *   how far it is shifted to the right, to the left where it is negative
  * @param down
  *   how far it is shifted down, up where it is negative
  * @param ground
  *   the colour within a sheet that is only a line of `color`: that of the band; none for a sheet
  *   all of `color`
  */
final case class BackSheet(
    color: Color.Rgb,
    right: Length,
    down: Length,
    ground: Option[Color.Rgb] = None
)

/** A picture cut to a shape: as wide as it may be, its height in this proportion to the width. */
final case class PictureCut(width: Int, height: Int, focus: PictureFocus = PictureFocus.Center)
    extends FormatProperty:
  if width < 1 || height < 1 || width > 100 || height > 100 then
    throw EditorContractViolation(
      s"The proportion of a picture is two numbers from 1 to 100: $width : $height"
    )

  def propertyId: PropertyId = PictureCut.propertyId

object PictureCut extends FormatPropertyType[PictureCut]("ember.web.picture-cut/1"):
  override def validate(
      property: PictureCut,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a picture is cut.")(_.isInstanceOf[ImageNode])

/** A block of a cell that takes the space within the cell's edges as well: the picture of a card
  * from edge to edge, above what the card says.
  */
final case class Flush() extends FormatProperty:
  def propertyId: PropertyId = Flush.propertyId

object Flush extends FormatPropertyType[Flush]("ember.web.flush/1"):
  override def validate(
      property: Flush,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a paragraph or a heading reaches its cell's edges.")(isText)

/** How bold the words of a paragraph or a heading are, from 100 to 900 in hundreds: 400 is as text
  * is, 700 is bold. What is marked as bold in it stays bold. From 600 on its words show as bold in
  * the tools, and words that are switched off there are as text is.
  */
final case class TextWeight(weight: Int) extends WordsFormat:
  if weight < 100 || weight > 900 || weight % 100 != 0 then
    throw EditorContractViolation(s"Words are 100, 200 … 900 bold: $weight")

  def propertyId: PropertyId = TextWeight.propertyId

  def wordMarks: MarkSet =
    if weight >= TextWeight.Bold then MarkSet.of(StandardMarks.Strong) else MarkSet.empty

object TextWeight extends FormatPropertyType[TextWeight]("ember.web.weight/1"):

  /** The weight from which on words are bold, as browsers have it for their own editing. */
  private val Bold = 600

  override def validate(
      property: TextWeight,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a paragraph or a heading says how bold its words are.")(isText)

enum OrnamentShape:
  case Line, Dot

/** Where an ornament stands: above or below the words, where their alignment says, or before them.
  */
enum OrnamentPlace:
  case Above, Below, Before

/** A short line or a dot at the words of a paragraph or a heading.
  *
  * @param height
  *   how thick a line is
  * @param gap
  *   the space between it and the words
  */
final case class Ornament(
    shape: OrnamentShape,
    color: Color.Rgb,
    place: OrnamentPlace,
    width: Length,
    height: Length,
    gap: Length
) extends FormatProperty:
  if width.toEmu <= 0 || height.toEmu <= 0 then
    throw EditorContractViolation("An ornament has a width and a height.")
  notNegative(gap, "The space between an ornament and the words")

  def propertyId: PropertyId = Ornament.propertyId

object Ornament extends FormatPropertyType[Ornament]("ember.web.ornament/1"):
  override def validate(
      property: Ornament,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a paragraph or a heading has an ornament.")(isText)

/** Words that are only to be seen: an icon, a number beside a heading, a name behind a page. No
  * screen reader says them.
  */
final case class Decorative() extends FormatProperty:
  def propertyId: PropertyId = Decorative.propertyId

object Decorative extends FormatPropertyType[Decorative]("ember.web.decorative/1"):
  override def validate(
      property: Decorative,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a paragraph is there to be seen alone.")(_.isInstanceOf[ParagraphNode])

/** The most a block takes of the width it has. A narrower one stands where its alignment says. */
final case class MaxWidth(width: Length) extends FormatProperty:
  if width.toEmu <= 0 then throw EditorContractViolation(s"A block has a width: ${width.toEmu} EMU")

  def propertyId: PropertyId = MaxWidth.propertyId

object MaxWidth extends FormatPropertyType[MaxWidth]("ember.web.max-width/1"):
  override def validate(
      property: MaxWidth,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a paragraph, a heading, a table or a picture is held narrower.")(node =>
      isBox(node) && !node.isInstanceOf[TableCellNode]
    )

/** The links of a paragraph as buttons.
  *
  * @param fill
  *   the button's colour; none for a button that is only framed
  * @param text
  *   the colour of its words, and of the frame of a button without a colour
  * @param frame
  *   the colour of its frame, where it is another
  * @param above
  *   the space above and below its words
  * @param beside
  *   the space to the left and right of its words
  * @param gap
  *   the space between two buttons, beside each other and, where there is no room for that, below
  *   each other
  * @param whole
  *   whether each button is as wide as the paragraph and so on a line of its own
  * @param others
  *   the look of every link after the first, where it is another
  * @param framed
  *   `false` for links without a colour that have no frame either: the words alone, with the room
  *   of a button above and below them
  */
final case class ButtonLinks(
    fill: Option[Color.Rgb],
    text: Color.Rgb,
    corners: Length = ButtonLinks.DefaultCorners,
    frame: Option[Color.Rgb] = None,
    above: Length = ButtonLinks.DefaultAbove,
    beside: Length = ButtonLinks.DefaultBeside,
    gap: Length = Length.zero,
    whole: Boolean = false,
    others: Option[ButtonLook] = None,
    framed: Boolean = true
) extends FormatProperty:
  notNegative(corners, "The corners of a button")
  Vector(above, beside).foreach(notNegative(_, "The space in a button"))
  notNegative(gap, "The space between buttons")

  def propertyId: PropertyId = ButtonLinks.propertyId

  /** The look of the first link. */
  def first: ButtonLook = ButtonLook(fill, text, frame, framed)

/** The colours of a button.
  *
  * @param framed
  *   `false` for a button without a colour that has no frame either: the words alone
  */
final case class ButtonLook(
    fill: Option[Color.Rgb],
    text: Color.Rgb,
    frame: Option[Color.Rgb] = None,
    framed: Boolean = true
)

object ButtonLinks extends FormatPropertyType[ButtonLinks]("ember.web.button-links/1"):

  val DefaultCorners: Length = Length.pixels(6)
  val DefaultAbove: Length   = Length.pixels(10)
  val DefaultBeside: Length  = Length.pixels(20)

  override def validate(
      property: ButtonLinks,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only the links of a paragraph or a heading are buttons.")(isText)

/** The links of a paragraph or a heading look as the words around them: the title of a card that
  * leads to what the card is about.
  */
final case class PlainLinks() extends FormatProperty:
  def propertyId: PropertyId = PlainLinks.propertyId

object PlainLinks extends FormatPropertyType[PlainLinks]("ember.web.plain-links/1"):
  override def validate(
      property: PlainLinks,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only the links of a paragraph or a heading look as its words.")(isText)

/** A heading readers open and close, with what follows it up to the next heading of its level or
  * above. An author always sees all of it.
  *
  * @param open
  *   whether it is open when the page comes
  */
final case class Collapsible(open: Boolean = false) extends FormatProperty:
  def propertyId: PropertyId = Collapsible.propertyId

object Collapsible extends FormatPropertyType[Collapsible]("ember.web.collapsible/1"):
  override def validate(
      property: Collapsible,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a heading is opened and closed.")(_.isInstanceOf[HeadingNode])

/** A table that is no table but the grid its cells' content stands in: without the meaning of a
  * table for a screen reader, its columns as shares of the width and `columnGap` and `rowGap`
  * between its cells. Its borders, if it has any, are the cells' own.
  */
final case class GridLayout(
    columnGap: Length = GridLayout.DefaultGap,
    rowGap: Length = GridLayout.DefaultGap
) extends FormatProperty:
  notNegative(columnGap, "The gap between columns")
  notNegative(rowGap, "The gap between rows")

  def propertyId: PropertyId = GridLayout.propertyId

object GridLayout extends FormatPropertyType[GridLayout]("ember.web.grid/1"):

  val DefaultGap: Length = Length.pixels(24)

  override def validate(
      property: GridLayout,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a table is a grid.")(_.isInstanceOf[TableNode])

/** How wide the pages of a site are, for a theme to say ([[ember.editor.format.ThemeNode.setup]]):
  * in place of [[WebOptions.content]] and [[WebOptions.side]].
  *
  * @param content
  *   how wide the content of a band is that says nothing of it ([[BandWidth]])
  * @param side
  *   the space content keeps to both edges of the window, where it is as wide
  * @param window
  *   the width of the window the design is made for: in a narrower one large letters and `side` are
  *   smaller by as much. None where they stay as they are
  */
final case class PageWidth(content: Length, side: Length, window: Option[Length] = None)
    extends FormatProperty:
  if content.toEmu <= 0 then
    throw EditorContractViolation(s"Content has a width: ${content.toEmu} EMU")
  notNegative(side, "The space beside the content")
  window.foreach(width =>
    if width.toEmu <= 0 then
      throw EditorContractViolation(s"A window has a width: ${width.toEmu} EMU")
  )

  def propertyId: PropertyId = PageWidth.propertyId

object PageWidth extends FormatPropertyType[PageWidth]("ember.web.page-width/1"):
  override def validate(
      property: PageWidth,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only a theme says how wide the pages are.")(_ => false)

/** The descriptors of the web vocabulary, for an extension to contribute. */
object WebProperties:

  /** The properties of a band. */
  val bands: Vector[PropertyType[?]] =
    Vector(
      BandBackground,
      BandWidth,
      BandHeight,
      BandPadding,
      BandAlignment,
      BandRole,
      BandAnchor,
      BandSticky,
      StyledBand
    )

  /** The properties of blocks, cells, tables and pictures. */
  val blocks: Vector[PropertyType[?]] =
    Vector(
      Corners,
      Shadow,
      Backdrop,
      MaxWidth,
      ButtonLinks,
      PlainLinks,
      Collapsible,
      GridLayout,
      PictureCut,
      Flush,
      TextWeight,
      Ornament,
      Decorative
    )

  /** The properties of a theme. */
  val pages: Vector[PropertyType[?]] = Vector(PageWidth, BandStyles)

  val all: Vector[PropertyType[?]] = bands ++ blocks ++ pages
