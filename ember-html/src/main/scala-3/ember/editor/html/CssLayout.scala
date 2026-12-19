package ember.editor.html

import ember.editor.core.*

/** What stands behind an element, one layer over the next ([[CssLayout.background]]). */
enum CssLayer:

  /** Black over what is below, `percent` of it. */
  case Veil(percent: Int)

  /** A gradient from one colour to another, in a direction clockwise in degrees from upwards. */
  case Gradient(from: CssColor, to: CssColor, degrees: Int)

  /** A picture as large as it takes to fill the element, `position` the part that stays in sight.
    */
  case Picture(url: String, position: CssPosition)

/** The part of a picture that stays in sight where it is cut. */
enum CssPosition(val keyword: String):
  case Center extends CssPosition("center")
  case Top    extends CssPosition("top")
  case Bottom extends CssPosition("bottom")
  case Start  extends CssPosition("left")
  case End    extends CssPosition("right")

/** The shadow of an element, by how far it seems to stand above the page. */
enum CssShadow(val text: String):
  case Low    extends CssShadow("0 1px 3px rgba(0, 0, 0, 0.18)")
  case Medium extends CssShadow("0 4px 12px rgba(0, 0, 0, 0.16)")
  case High   extends CssShadow("0 12px 32px rgba(0, 0, 0, 0.2)")

/** Where the content of a column stands when the column is higher than it needs. */
enum CssJustify(val keyword: String):
  case Start  extends CssJustify("flex-start")
  case Center extends CssJustify("center")
  case End    extends CssJustify("flex-end")

/** The side an element floats at. */
enum CssFloat(val keyword: String):
  case Start extends CssFloat("left")
  case End   extends CssFloat("right")

/** The builders of a page's layout (3.6), beside [[Css]]'s of text: what `ember-web` writes. As
  * there, every builder takes typed values, so that nothing a document says reaches a `style`
  * unchecked. Lengths are written in CSS pixels. No import reads any of it back.
  */
object CssLayout:

  private def declare(property: CssProperty, value: String): CssDeclaration =
    new CssDeclaration(property, value, CssValue.Layout(value))

  // The same on both platforms: at most two decimals, no exponent.
  private def decimal(value: Double): String =
    val scaled   = math.round(math.abs(value) * 100)
    val whole    = scaled / 100
    val digits   = ("0" + (scaled % 100).toString).takeRight(2)
    val fraction = digits.reverse.dropWhile(_ == '0').reverse
    val sign     = if value < 0 && scaled != 0 then "-" else ""
    if fraction.isEmpty then sign + whole.toString else s"$sign$whole.$fraction"

  /** A length in CSS pixels: `24px`, `0` for none. */
  def pixels(value: Length): String =
    val text = decimal(value.toEmu.toDouble / Length.PerPixel)
    if text == "0" then "0" else text + "px"

  /** A declaration of [[Css]] with its lengths in CSS pixels; any other as it is. */
  def inPixels(declaration: CssDeclaration): CssDeclaration =
    def written(value: String) = new CssDeclaration(declaration.property, value, declaration.typed)
    declaration.typed match
      case CssValue.Size(length) if declaration.value.endsWith("pt") => written(pixels(length))
      case CssValue.Height(CssLineHeight.Exactly(height))            => written(pixels(height))
      case CssValue.Edge(CssBorder.Line(style, width, color))        =>
        // A hairline stays visible: a browser draws no line thinner than a pixel of the screen.
        written(s"${pixels(width)} ${style.keyword} ${color.hex}")
      case _ => declaration

  /** A declaration of [[Css]] whose colour came from a slot, with the colour `theme` gives the slot
    * now; any other as it is. For the declarations as [[Css]] writes them, so before [[inPixels]].
    */
  def recoloured(theme: String => Option[CssColor])(declaration: CssDeclaration): CssDeclaration =
    def now(color: CssColor) = color.slot.flatMap(theme).filter(_ != color)
    declaration.typed match
      case CssValue.Colour(color) =>
        now(color).fold(declaration)(found =>
          new CssDeclaration(declaration.property, found.hex, CssValue.Colour(found))
        )
      case CssValue.Edge(CssBorder.Line(style, width, color)) =>
        now(color).fold(declaration)(found =>
          new CssDeclaration(
            declaration.property,
            declaration.value.replace(color.hex, found.hex),
            CssValue.Edge(CssBorder.Line(style, width, found))
          )
        )
      case _ => declaration

  // ---------------------------------------------------------------------------------------
  // Sizes
  // ---------------------------------------------------------------------------------------

  /** `box-sizing: border-box`: a width and a height with the padding in them. */
  def wholeBox: CssDeclaration = declare(CssProperty.BoxSizing, "border-box")

  def width(value: Length): CssDeclaration = declare(CssProperty.Width, pixels(value))

  def maxWidth(value: Length): CssDeclaration = declare(CssProperty.MaxWidth, pixels(value))

  /** No wider than what holds the element. */
  def within: CssDeclaration = declare(CssProperty.MaxWidth, "100%")

  /** No wider than what holds the element, and than `value`. */
  def atMost(value: Length): CssDeclaration =
    declare(CssProperty.MaxWidth, s"min(100%, ${pixels(value)})")

  /** As wide as what holds the element, and no wider than `value`. */
  def upTo(value: Length): CssDeclaration =
    declare(CssProperty.Width, s"min(100%, ${pixels(value)})")

  /** May get narrower than its content: a column whose longest word does not push the others aside.
    */
  def shrinking: CssDeclaration = declare(CssProperty.MinWidth, "0")

  def minHeight(value: Length): CssDeclaration = declare(CssProperty.MinHeight, pixels(value))

  /** At least this share of the window's height, in percent. */
  def minHeightOfWindow(percent: Int): CssDeclaration =
    declare(CssProperty.MinHeight, s"${percent}vh")

  /** A height that follows the width: a picture's. */
  def heightFollows: CssDeclaration = declare(CssProperty.Height, "auto")

  def padding(side: CssProperty, value: Length): CssDeclaration = declare(side, pixels(value))

  /** At one side the space that centres content no wider than `content`, and at least `side`. */
  def paddingAround(property: CssProperty, content: Length, side: Length): CssDeclaration =
    val half = Length.emu(content.toEmu / 2)
    declare(property, s"max(${pixels(side)}, calc(50% - ${pixels(half)}))")

  def margin(side: CssProperty, value: Length): CssDeclaration = declare(side, pixels(value))

  // ---------------------------------------------------------------------------------------
  // Looks
  // ---------------------------------------------------------------------------------------

  /** What stands behind an element, the first layer on top. A picture's URL is written as a CSS
    * string, so that it cannot end the declaration it stands in; which URLs a document may name is
    * its profile's to check.
    */
  def background(layers: Vector[CssLayer]): Vector[CssDeclaration] =
    if layers.isEmpty then Vector.empty
    else
      val images = layers.map {
        case CssLayer.Veil(percent) =>
          val shade = s"rgba(0, 0, 0, ${decimal(percent / 100.0)})"
          s"linear-gradient($shade, $shade)"
        case CssLayer.Gradient(from, to, degrees) =>
          s"linear-gradient(${degrees}deg, ${from.hex}, ${to.hex})"
        case CssLayer.Picture(url, _) => quoted(url)
      }
      val image = declare(CssProperty.BackgroundImage, images.mkString(", "))
      val place = layers.collectFirst { case CssLayer.Picture(_, position) => position }
      image +: place.toVector.flatMap(position =>
        Vector(
          declare(CssProperty.BackgroundPosition, position.keyword),
          declare(CssProperty.BackgroundSize, "cover"),
          declare(CssProperty.BackgroundRepeat, "no-repeat")
        )
      )

  private def quoted(url: String): String =
    if url.isEmpty || url.exists(char => char < ' ' || char == '\u007f') then
      throw EditorContractViolation("A picture's URL has no control characters.")
    "url(\"" + url.replace("\\", "\\\\").replace("\"", "\\\"") + "\")"

  def radius(value: Length): CssDeclaration = declare(CssProperty.BorderRadius, pixels(value))

  def shadow(value: CssShadow): CssDeclaration = declare(CssProperty.BoxShadow, value.text)

  // ---------------------------------------------------------------------------------------
  // Arrangement
  // ---------------------------------------------------------------------------------------

  def block: CssDeclaration = declare(CssProperty.Display, "block")

  def inlineBlock: CssDeclaration = declare(CssProperty.Display, "inline-block")

  def inline: CssDeclaration = declare(CssProperty.Display, "inline")

  /** A column of blocks, as [[Css.column]], that stands in a line of text. */
  def inlineColumn: Vector[CssDeclaration] =
    Vector(
      declare(CssProperty.Display, "inline-flex"),
      declare(CssProperty.FlexDirection, "column")
    )

  /** An element that has no box of its own: what it holds stands in what holds it. */
  def contents: CssDeclaration = declare(CssProperty.Display, "contents")

  /** A grid whose columns take these shares of its width, with gaps between its cells. */
  def grid(shares: Vector[Int], columnGap: Length, rowGap: Length): Vector[CssDeclaration] =
    val least   = shares.filter(_ > 0).minOption.getOrElse(1)
    val columns =
      shares.map(share => s"minmax(0, ${decimal(math.max(share, 1).toDouble / least)}fr)")
    Vector(
      declare(CssProperty.Display, "grid"),
      declare(CssProperty.GridColumns, columns.mkString(" ")),
      declare(CssProperty.ColumnGap, pixels(columnGap)),
      declare(CssProperty.RowGap, pixels(rowGap))
    )

  /** A place in a grid: from this row and column, counted from 0, over so many. */
  def cell(row: Int, rows: Int, column: Int, columns: Int): Vector[CssDeclaration] =
    def line(start: Int, count: Int) =
      if count > 1 then s"${start + 1} / span $count" else (start + 1).toString
    Vector(
      declare(CssProperty.GridColumn, line(column, columns)),
      declare(CssProperty.GridRow, line(row, rows))
    )

  def justify(value: CssJustify): CssDeclaration =
    declare(CssProperty.JustifyContent, value.keyword)

  def float(side: CssFloat): CssDeclaration = declare(CssProperty.Float, side.keyword)

  /** An element that stays at an edge of the window while the page scrolls past it. */
  def sticky(top: Boolean): Vector[CssDeclaration] = Vector(
    declare(CssProperty.Position, "sticky"),
    declare(if top then CssProperty.Top else CssProperty.Bottom, "0"),
    declare(CssProperty.ZIndex, "10")
  )
