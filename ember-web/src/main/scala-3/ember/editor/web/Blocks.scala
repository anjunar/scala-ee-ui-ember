package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{Color, FormatPropertyType}
import ember.editor.image.ImageNode
import ember.editor.richtext.{HeadingNode, ParagraphNode}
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
  */
final case class ButtonLinks(
    fill: Option[Color.Rgb],
    text: Color.Rgb,
    corners: Length = ButtonLinks.DefaultCorners
) extends FormatProperty:
  notNegative(corners, "The corners of a button")

  def propertyId: PropertyId = ButtonLinks.propertyId

object ButtonLinks extends FormatPropertyType[ButtonLinks]("ember.web.button-links/1"):

  val DefaultCorners: Length = Length.pixels(6)

  override def validate(
      property: ButtonLinks,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    onlyOn(node, "Only the links of a paragraph or a heading are buttons.") {
      case _: ParagraphNode | _: HeadingNode => true
      case _                                 => false
    }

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
  */
final case class PageWidth(content: Length, side: Length) extends FormatProperty:
  if content.toEmu <= 0 then
    throw EditorContractViolation(s"Content has a width: ${content.toEmu} EMU")
  notNegative(side, "The space beside the content")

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
      BandSticky
    )

  /** The properties of blocks, cells, tables and pictures. */
  val blocks: Vector[PropertyType[?]] =
    Vector(Corners, Shadow, MaxWidth, ButtonLinks, Collapsible, GridLayout)

  /** The properties of a theme. */
  val pages: Vector[PropertyType[?]] = Vector(PageWidth)

  val all: Vector[PropertyType[?]] = bands ++ blocks ++ pages
