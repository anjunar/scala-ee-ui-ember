package ember.editor.html

import ember.editor.core.*

/** What stands behind an element, one layer over the next ([[CssLayout.background]]). */
enum CssLayer:

  /** Black over what is below, `percent` of it. */
  case Veil(percent: Int)

  /** A gradient from one colour to another, in a direction clockwise in degrees from upwards. */
  case Gradient(from: CssColor, to: CssColor, degrees: Int)

  /** A colour that shines from a place of the element and fades into nothing around it: `strength`
    * percent of it at `x` and `y`, none at `width` and `height` from there, all in percent of the
    * element.
    */
  case Glow(color: CssColor, strength: Int, x: Int, y: Int, width: Int, height: Int)

  /** A picture as large as it takes to fill the element, `position` the part that stays in sight.
    */
  case Picture(url: String, position: CssPosition)

/** The part of a picture that stays in sight where it is cut, in percent of what is cut off: 0 and
  * 0 the corner above at the left, 100 and 100 the one below at the right.
  */
final case class CssPosition(x: Int, y: Int):
  if x < 0 || x > 100 || y < 0 || y > 100 then
    throw EditorContractViolation(s"A part of a picture is at 0 to 100 %: $x, $y")

  def text: String = s"$x% $y%"

object CssPosition:
  val Center: CssPosition = CssPosition(50, 50)

/** An edge of an element. */
enum CssEdge:
  case Start, End, Top, Bottom

/** How an element passes over into what is behind it: at `edge` `rest` percent of it are left, and
  * all of it from `reach` percent of the way to the other edge.
  */
final case class CssFade(edge: CssEdge, reach: Int, rest: Int)

/** A sheet of a colour that shows from behind an element, as far to the right and down; only its
  * outline, where `ground` says what is inside of it.
  */
final case class CssSheet(color: CssColor, right: Length, down: Length, ground: Option[CssColor])

/** A small shape of one colour beside, above or below the text of an element. */
enum CssMark:
  case Line, Dot

/** Where the text of a line begins, for what stands above or below it. */
enum CssPlace(val percent: Int):
  case Start  extends CssPlace(0)
  case Center extends CssPlace(50)
  case End    extends CssPlace(100)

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

  /** At one side the space that centres content no wider than `content`, and at least `side`: in a
    * window narrower than `window` a share of it, where one is given.
    */
  def paddingAround(
      property: CssProperty,
      content: Length,
      side: Length,
      window: Option[Length] = None
  ): CssDeclaration =
    val half  = Length.emu(content.toEmu / 2)
    val least = window
      .filter(_ => side != Length.zero)
      .fold(pixels(side))(width => s"min(${pixels(side)}, ${share(side, width)})")
    declare(property, s"max($least, calc(50% - ${pixels(half)}))")

  // What a length is of a window, in hundredths of the width of the container the page stands in: in an editor a page is
  // not as wide as the window.
  private def share(value: Length, window: Length): String =
    s"${decimal(value.toEmu * 100.0 / window.toEmu)}cqi"

  /** A font size made for a page in a window of this width: as it is there and in a wider one, and
    * smaller with the window where it is larger than `least`.
    */
  def fluid(window: Length, least: Length)(declaration: CssDeclaration): CssDeclaration =
    declaration.typed match
      case CssValue.Size(size)
          if (declaration.property eq CssProperty.FontSize) && size.toEmu > least.toEmu =>
        new CssDeclaration(
          declaration.property,
          s"clamp(${pixels(least)}, ${share(size, window)}, ${pixels(size)})",
          declaration.typed
        )
      case _ => declaration

  /** The space between letters of this size as a share of it: letters that get smaller with the
    * window stand as close in a narrow one as in a wide one.
    */
  def spacedWith(size: Length)(declaration: CssDeclaration): CssDeclaration =
    declaration.typed match
      case CssValue.Size(space)
          if (declaration.property eq CssProperty.LetterSpacing) && size.toEmu > 0 =>
        val thousandths = math.round(space.toEmu * 1000.0 / size.toEmu)
        val digits      = ("00" + math.abs(thousandths % 1000)).takeRight(3)
        val sign        = if thousandths < 0 then "-" else ""
        new CssDeclaration(
          declaration.property,
          s"$sign${math.abs(thousandths / 1000)}.${digits}em",
          declaration.typed
        )
      case _ => declaration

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
        case CssLayer.Glow(color, strength, x, y, width, height) =>
          s"radial-gradient($width% $height% at $x% $y%, ${through(color, strength)}, ${through(color, 0)})"
        case CssLayer.Picture(url, _) => quoted(url)
      }
      val image = declare(CssProperty.BackgroundImage, images.mkString(", "))
      val place = layers.collectFirst { case CssLayer.Picture(_, position) => position }
      image +: place.toVector.flatMap(position =>
        Vector(
          declare(CssProperty.BackgroundPosition, position.text),
          declare(CssProperty.BackgroundSize, "cover"),
          declare(CssProperty.BackgroundRepeat, "no-repeat")
        )
      )

  /** The colour with `percent` of its strength. */
  private def through(color: CssColor, percent: Int): String =
    s"rgba(${color.red}, ${color.green}, ${color.blue}, ${decimal(percent / 100.0)})"

  /** The colour a slot of the theme has in the element and in what it holds ([[CssProperty.slot]]).
    */
  def slot(name: String, color: CssColor): CssDeclaration =
    declare(CssProperty.slot(name), color.hex)

  /** A picture that fills its element, cut where the two have other proportions. */
  def filling(position: CssPosition): Vector[CssDeclaration] = Vector(
    declare(CssProperty.ObjectFit, "cover"),
    declare(CssProperty.ObjectPosition, position.text)
  )

  /** A height that follows the width in these proportions. */
  def ratio(width: Int, height: Int): CssDeclaration =
    declare(CssProperty.AspectRatio, s"$width / $height")

  /** `percent` of the light of the element: under a veil of black it has as much less. */
  def light(percent: Int): CssDeclaration =
    declare(CssProperty.Filter, s"brightness(${decimal(percent / 100.0)})")

  /** What is left of the element where it passes over into what is behind it. */
  def fading(fades: Vector[CssFade]): Vector[CssDeclaration] =
    if fades.isEmpty then Vector.empty
    else
      val masks = fades.map { fade =>
        val degrees = fade.edge match
          case CssEdge.Start  => 90
          case CssEdge.End    => 270
          case CssEdge.Top    => 180
          case CssEdge.Bottom => 0
        s"linear-gradient(${degrees}deg, rgba(0, 0, 0, ${decimal(fade.rest / 100.0)}), #000000 ${fade.reach}%)"
      }
      declare(CssProperty.MaskImage, masks.mkString(", ")) +:
        Option.when(masks.size > 1)(declare(CssProperty.MaskComposite, "intersect")).toVector

  /** The shadows of an element: the sheets behind it, the first on top, and under them its own. */
  def behind(sheets: Vector[CssSheet], shadow: Option[CssShadow]): Option[CssDeclaration] =
    val drawn = sheets.flatMap { sheet =>
      val at = s"${pixels(sheet.right)} ${pixels(sheet.down)} 0"
      sheet.ground.map(ground => s"$at -1px ${ground.hex}").toVector :+ s"$at 0 ${sheet.color.hex}"
    } ++ shadow.map(_.text)
    Option.when(drawn.nonEmpty)(declare(CssProperty.BoxShadow, drawn.mkString(", ")))

  /** A mark of this size at an edge of the element, which keeps `room` for it there. */
  def mark(
      shape: CssMark,
      color: CssColor,
      width: Length,
      height: Length,
      edge: CssEdge,
      place: CssPlace,
      room: Length
  ): Vector[CssDeclaration] =
    val image = shape match
      case CssMark.Line => s"linear-gradient(${color.hex}, ${color.hex})"
      case CssMark.Dot  =>
        s"radial-gradient(closest-side, ${color.hex} 92%, ${through(color, 0)})"
    val (at, side) = edge match
      case CssEdge.Top    => s"${place.percent}% 0"    -> CssProperty.PaddingTop
      case CssEdge.Bottom => s"${place.percent}% 100%" -> CssProperty.PaddingBottom
      case CssEdge.Start  => "0 50%"                   -> CssProperty.PaddingLeft
      case CssEdge.End    => "100% 50%"                -> CssProperty.PaddingRight
    Vector(
      declare(CssProperty.BackgroundImage, image),
      declare(CssProperty.BackgroundPosition, at),
      declare(CssProperty.BackgroundSize, s"${pixels(width)} ${pixels(height)}"),
      declare(CssProperty.BackgroundRepeat, "no-repeat"),
      declare(side, pixels(room))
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

  /** The colour of the words around the element. */
  def colorAround: CssDeclaration = declare(CssProperty.Color, "inherit")

  /** How bold words are: 400 as text is, 700 bold. */
  def weight(value: Int): CssDeclaration = declare(CssProperty.FontWeight, value.toString)

  /** As wide as its words, up to what holds the element. */
  def asWideAsWords: CssDeclaration = declare(CssProperty.Width, "fit-content")

  /** Cuts off what is outside of the element, its round corners included. */
  def cut: CssDeclaration = declare(CssProperty.Overflow, "clip")

  /** An element something stands behind of ([[behindAll]]), and nothing else of the page. */
  def holdsBehind: Vector[CssDeclaration] =
    Vector(declare(CssProperty.Position, "relative"), apart)

  /** What stands behind something within the element does so within it alone. */
  def apart: CssDeclaration = declare(CssProperty.Isolation, "isolate")

  /** An element behind everything else in the one that holds it ([[holdsBehind]]), at these edges
    * and as wide and high as it says; it takes no clicks.
    */
  def behindAll(
      start: Option[Int],
      end: Option[Int],
      width: Int,
      height: Option[Length]
  ): Vector[CssDeclaration] =
    Vector(declare(CssProperty.Position, "absolute"), declare(CssProperty.Top, "0")) ++
      start.map(share => declare(CssProperty.Left, s"$share%")) ++
      end.map(share => declare(CssProperty.Right, s"$share%")) ++
      Vector(
        declare(CssProperty.Width, s"$width%"),
        declare(CssProperty.Height, height.fold("100%")(pixels)),
        declare(CssProperty.ZIndex, "-1"),
        declare(CssProperty.PointerEvents, "none")
      )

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
