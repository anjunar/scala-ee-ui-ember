package ember.editor.web

import ember.editor.core.*
import ember.editor.document.FormatCss
import ember.editor.format.*
import ember.editor.html.*
import ember.editor.image.ImageNode
import ember.editor.link.LinkNode
import ember.editor.list.ListNumberings
import ember.editor.richtext.{FrameNode, HeadingNode, ParagraphNode}
import ember.editor.section.{FirstSectionNode, FloatAlign, Floating, FloatWrap, SectionNode, SectionSetupNode, TextBoxNode}
import ember.editor.table.{TableCellNode, TableNode, TablePlaces, TableRowNode, Tables}

import scala.collection.mutable

/** A document as a web page (W2.2 of the add-ins' plan, 10.1): each section a band across the page,
  * a table with a [[GridLayout]] a grid, text boxes and floating pictures in the text where they
  * are anchored, lengths in CSS pixels and widths as shares of what there is.
  *
  * It lays out what the document's own descriptions give, after every refinement, so that a page
  * looks the same in the editor, on the server and in the browser. What only a reader needs is left
  * out of the editor: a heading that closes does not close on its author.
  */
final class WebLayout(val options: WebOptions = WebOptions()) extends HtmlLayout:

  private val contexts = FormatMarkResolver(ListNumberings, TablePlaces)

  private def formatOf(block: NodeId, document: DocumentRead): ResolvedBlockFormat =
    contexts.contextOf(document).block(document, block)

  // ---------------------------------------------------------------------------------------
  // Bands
  // ---------------------------------------------------------------------------------------

  def arrange(
      parent: ElementNode,
      children: Vector[HtmlChild],
      document: DocumentRead,
      profile: RenderProfile
  ): Vector[HtmlChild] = parent match
    // The headers and footers of pages; a web page has none.
    case _: SectionSetupNode               => Vector.empty
    case _ if parent.id == document.rootId => bands(children, document, profile)
    case _                                 => folded(children, document, profile)

  override def opens(node: OpaqueElementNode): Boolean = node.isInstanceOf[TextBoxNode]

  // The blocks from one section break to the next, each stretch in an element of its own. The break itself is the first
  // thing in it, where an editor finds it; a reader's page has no use for it.
  private def bands(
      children: Vector[HtmlChild],
      document: DocumentRead,
      profile: RenderProfile
  ): Vector[HtmlChild] =
    def markerOf(child: HtmlChild): Option[SectionNode] = child match
      case HtmlChild.Node(id) => document.node(id).collect { case marker: SectionNode => marker }
      case _                  => None
    val theme                                                        = ThemeNode.in(document)
    val named                                                        = mutable.Set.empty[String]
    def band(key: String, setup: FormatSet, held: Vector[HtmlChild]) =
      val (markers, blocks) = held.partition(markerOf(_).isDefined)
      // For readers: in an editor the name would be the application's own page's.
      val anchor = setup
        .get(BandAnchor)
        .map(_.name)
        .filter(name => profile != RenderProfile.Editor && named.add(name))
      val shown = if profile == RenderProfile.Editor then markers else Vector.empty
      HtmlChild.Group(
        key,
        WebLayout.band(key, setup, anchor, profile, options, theme),
        shown ++ folded(blocks, document, profile)
      )
    val (before, rest) = children.span(markerOf(_).isEmpty)
    val first          = FirstSectionNode.of(document).fold(FormatSet.empty)(_.setup)
    val groups         = Vector.newBuilder[HtmlChild]
    if before.nonEmpty || rest.isEmpty then groups += band(WebLayout.FirstBand, first, before)
    var left = rest
    while left.nonEmpty do
      val marker          = markerOf(left.head).get
      val (blocks, after) = left.tail.span(markerOf(_).isEmpty)
      groups += band(marker.id.value, marker.setup, left.head +: blocks)
      left = after
    groups.result()

  // ---------------------------------------------------------------------------------------
  // Headings that open and close
  // ---------------------------------------------------------------------------------------

  // For readers only: a heading that closes, and what follows it up to the next one of its level or above, in a
  // `details`. What it holds stands in a column, as outside of it.
  private def folded(
      children: Vector[HtmlChild],
      document: DocumentRead,
      profile: RenderProfile
  ): Vector[HtmlChild] =
    def headingOf(child: HtmlChild): Option[HeadingNode] = child match
      case HtmlChild.Node(id) => document.node(id).collect { case heading: HeadingNode => heading }
      case _                  => None
    def collapsible(child: HtmlChild): Option[(HeadingNode, Collapsible)] =
      for
        heading <- headingOf(child)
        closes  <- formatOf(heading.id, document).format.get(Collapsible)
      yield heading -> closes
    if profile == RenderProfile.Editor then children
    else
      children.indexWhere(collapsible(_).isDefined) match
        case -1 => children
        case at =>
          val (heading, closes) = collapsible(children(at)).get
          val (held, rest)      = children
            .drop(at + 1)
            .span(headingOf(_).forall(_.level.level > heading.level.level))
          val inside = folded(held, document, profile)
          val spaces = formatOf(heading.id, document)
          // The heading stands in the summary's line, so its distances are the summary's.
          val summary = HtmlShape.Element(
            "summary",
            Vector.empty,
            presentation = Vector(
              CssLayout.margin(CssProperty.MarginTop, spaces.spaceBefore),
              CssLayout.margin(CssProperty.MarginBottom, spaces.spaceAfter)
            )
          )
          val fold = HtmlChild.Group(
            s"fold ${heading.id.value}",
            HtmlShape
              .Element("details", Option.when(closes.open)(HtmlAttribute("open", "")).toVector),
            HtmlChild.Group(s"summary ${heading.id.value}", summary, Vector(children(at))) +:
              Option
                .when(inside.nonEmpty)(
                  HtmlChild.Group(
                    s"content ${heading.id.value}",
                    HtmlShape.Element("div", Vector.empty, presentation = Css.column),
                    inside
                  )
                )
                .toVector
          )
          (children.take(at) :+ fold) ++ folded(rest, document, profile)

  // ---------------------------------------------------------------------------------------
  // Nodes
  // ---------------------------------------------------------------------------------------

  def refine(
      node: EditorNode,
      document: DocumentRead,
      profile: RenderProfile,
      shape: HtmlShape
  ): HtmlShape =
    val laidOut = (node, shape) match
      case (block: (ParagraphNode | HeadingNode), element: HtmlShape.Element) =>
        textBlock(block, element, document, profile)
      case (text: TextNode, run: HtmlShape.TextRun)          => wordsOf(text, run, document)
      case (link: LinkNode, element: HtmlShape.Element)      => linkOf(link, element, document)
      case (table: TableNode, element: HtmlShape.Element)    => tableOf(table, element, document)
      case (row: TableRowNode, element: HtmlShape.Element)   => rowOf(row, element, document)
      case (cell: TableCellNode, element: HtmlShape.Element) => cellOf(cell, element, document)
      case (image: ImageNode, element: HtmlShape.Element)    => pictureOf(image, element, profile)
      case (box: TextBoxNode, described)                     => boxOf(box, described)
      case (_: SectionNode, element: HtmlShape.Element)      =>
        HtmlShape.Element("div", element.attributes :+ HtmlAttribute("hidden", ""))
      case (frame: FrameNode, element: HtmlShape.Element)
          if !frame.isInstanceOf[InlineElementNode] =>
        element.copy(presentation = over(element.presentation, Css.column))
      case _ => shape
    // As a web page writes them: the colours of the theme as it is now, and lengths in pixels.
    val theme                                              = ThemeNode.in(document)
    def shown(declaration: CssDeclaration): CssDeclaration =
      CssLayout.inPixels(
        if theme.colors.isEmpty then declaration
        else CssLayout.recoloured(theme.slot(_).map(CssColor.rgb))(declaration)
      )
    laidOut match
      case element: HtmlShape.Element =>
        element.copy(presentation = element.presentation.map(shown))
      case run: HtmlShape.TextRun => run.copy(presentation = run.presentation.map(shown))

  private def over(
      declarations: Vector[CssDeclaration],
      later: Vector[CssDeclaration]
  ): Vector[CssDeclaration] =
    without(declarations, later.map(_.property).toSet) ++ later

  private def without(
      declarations: Vector[CssDeclaration],
      properties: Set[CssProperty]
  ): Vector[CssDeclaration] =
    declarations.filterNot(declaration => properties(declaration.property))

  private def looks(format: FormatSet): Vector[CssDeclaration] = WebLayout.looks(format)

  private def textBlock(
      block: ParagraphNode | HeadingNode,
      element: HtmlShape.Element,
      document: DocumentRead,
      profile: RenderProfile
  ): HtmlShape =
    val resolved = formatOf(block.id, document)
    // Beside the mark that opens and closes it, not below.
    val line = Option.when(
      profile != RenderProfile.Editor && block.isInstanceOf[HeadingNode] &&
        resolved.format.contains(Collapsible.propertyId)
    )(CssLayout.inline)
    val narrow = resolved.format.get(MaxWidth).toVector.flatMap { most =>
      resolved.alignment match
        // Margins that take the rest of the width place it, instead of its indents.
        case Align.Center =>
          Vector(CssLayout.wholeBox, CssLayout.upTo(most.width)) ++ WebLayout.centred
        case Align.End =>
          Vector(
            CssLayout.wholeBox,
            CssLayout.upTo(most.width),
            Css.marginAuto(true),
            Css.marginEnd(Length.zero)
          )
        case _ => Vector(CssLayout.wholeBox, CssLayout.maxWidth(most.width))
    }
    // A text box holds paragraphs, and a paragraph of HTML holds none.
    val tag =
      if element.tag == "p" && WebLayout.holdsBox(block.id, document) then "div" else element.tag
    element.copy(
      tag = tag,
      presentation = over(element.presentation, narrow ++ looks(resolved.format) ++ line)
    )

  // ---------------------------------------------------------------------------------------
  // Links as buttons
  // ---------------------------------------------------------------------------------------

  private def buttonAt(node: NodeId, document: DocumentRead): Option[ButtonLinks] =
    TextBlocks.blockOf(document, node).flatMap(formatOf(_, document).format.get(ButtonLinks))

  private def linkOf(
      link: LinkNode,
      element: HtmlShape.Element,
      document: DocumentRead
  ): HtmlShape =
    buttonAt(link.id, document).fold(element) { button =>
      val text  = FormatCss.color(button.text)
      val frame = button.fill.fold(text)(FormatCss.color)
      val edge  = CssBorder.Line(CssBorderStyle.Solid, WebLayout.ButtonFrame, frame)
      element.copy(presentation =
        over(
          element.presentation,
          Vector(
            CssLayout.inlineBlock,
            CssLayout.within,
            CssLayout.wholeBox,
            CssLayout.padding(CssProperty.PaddingTop, WebLayout.ButtonAbove),
            CssLayout.padding(CssProperty.PaddingBottom, WebLayout.ButtonAbove),
            CssLayout.padding(CssProperty.PaddingLeft, WebLayout.ButtonBeside),
            CssLayout.padding(CssProperty.PaddingRight, WebLayout.ButtonBeside),
            Css.color(text),
            Css.borderTop(edge),
            Css.borderBottom(edge),
            Css.borderStart(edge),
            Css.borderEnd(edge),
            CssLayout.radius(button.corners),
            Css.textLines(Set.empty)
          ) ++ button.fill.map(fill => Css.backgroundColor(FormatCss.color(fill)))
        )
      )
    }

  // A link's words have the colour and the line of a link; a button's words have the button's.
  private def wordsOf(text: TextNode, run: HtmlShape.TextRun, document: DocumentRead): HtmlShape =
    val coloured = run.presentation.exists(declaration => WebLayout.linkLooks(declaration.property))
    def linked   = Iterator
      .iterate(document.parentOf(text.id))(_.flatMap(document.parentOf))
      .takeWhile(_.isDefined)
      .flatten
      .flatMap(document.node)
      .takeWhile(_.isInstanceOf[InlineElementNode])
      .exists(_.isInstanceOf[LinkNode])
    if coloured && linked && buttonAt(text.id, document).isDefined then
      run.copy(presentation = without(run.presentation, WebLayout.linkLooks))
    else run

  // ---------------------------------------------------------------------------------------
  // Tables and grids
  // ---------------------------------------------------------------------------------------

  private def gridOf(table: NodeId, document: DocumentRead): Option[GridLayout] =
    document.node(table).collect { case node: TableNode => node }.flatMap(_.format.get(GridLayout))

  private def identity(element: HtmlShape.Element): Vector[HtmlAttribute] =
    element.attributes.filter(_.name.startsWith("data-ember-"))

  // The share of the width each column takes, from the widths the table states.
  private def shares(table: TableNode, format: FormatSet, document: DocumentRead): Vector[Int] =
    val columns = Tables.grid(document, table.id).fold(0)(_.columns)
    val stated  = format.get(ColumnWidths).fold(Vector.empty[Length])(_.widths).take(columns)
    if stated.length == columns && stated.forall(_.toEmu > 0) then stated.map(_.toEmu)
    else Vector.fill(math.max(columns, 1))(1)

  private def tableOf(
      table: TableNode,
      element: HtmlShape.Element,
      document: DocumentRead
  ): HtmlShape =
    val format = contexts.contextOf(document).table(document, table.id).format
    val place  = format.get(TableAlignment).map(_.align) match
      case Some(TableAlign.Center) => WebLayout.centred
      case Some(TableAlign.End)    => Vector(Css.marginAuto(true))
      case _                       => Vector.empty
    val most = format.get(MaxWidth).map(_.width)
    format.get(GridLayout) match
      case Some(grid) =>
        val width = (format.get(TableWidth).map(_.width), most) match
          case (Some(TableMeasure.Fixed(length)), _)  => Vector(CssLayout.upTo(length))
          case (Some(TableMeasure.Percent(share)), _) => Vector(Css.widthPercent(share))
          case (_, Some(length))                      => Vector(CssLayout.upTo(length))
          case _                                      => Vector(Css.widthPercent(100))
        HtmlShape.Element(
          "div",
          identity(element),
          presentation =
            CssLayout.grid(shares(table, format, document), grid.columnGap, grid.rowGap) ++
              (CssLayout.wholeBox +: width) ++ place ++ looks(format)
        )
      case None =>
        // As wide as it states, as long as there is so much room.
        val width = element.presentation.collectFirst {
          case declaration if declaration.property == CssProperty.Width => declaration.typed
        } match
          case Some(CssValue.Size(length)) =>
            Vector(CssLayout.upTo(most.fold(length)(shorter(length, _))))
          case _ => most.map(CssLayout.upTo).toVector
        element.copy(presentation = over(element.presentation, width ++ looks(format)))

  private def shorter(one: Length, other: Length): Length =
    if one.toEmu < other.toEmu then one else other

  private def rowOf(
      row: TableRowNode,
      element: HtmlShape.Element,
      document: DocumentRead
  ): HtmlShape =
    if document.parentOf(row.id).flatMap(gridOf(_, document)).isEmpty then element
    else HtmlShape.Element("div", identity(element), presentation = Vector(CssLayout.contents))

  private def cellOf(
      cell: TableCellNode,
      element: HtmlShape.Element,
      document: DocumentRead
  ): HtmlShape =
    Tables.contextOfCell(document, cell.id).fold(element) { at =>
      val table           = at.grid.table
      val context         = contexts.contextOf(document)
      val format          = context.cell(document, cell.id).fold(cell.format)(_.format)
      val whole           = context.table(document, table.id).format
      val (rows, columns) = at.grid.extentOf(at.row, at.column)
      if whole.get(GridLayout).isEmpty then
        if cell.covered || whole.get(ColumnWidths).isEmpty then
          element.copy(presentation = element.presentation ++ looks(format))
        else
          val all  = shares(table, whole, document)
          val mine = columns.map(all.lift(_).getOrElse(0).toDouble).sum
          val wide = Css.widthPercent(mine / all.map(_.toDouble).sum * 100)
          element.copy(presentation = over(element.presentation, wide +: looks(format)))
      else if cell.covered then
        HtmlShape.Element("div", identity(element) :+ HtmlAttribute("hidden", ""))
      else
        // What every table has from the document's default style is a table's margin, not a grid's: its columns have gaps.
        val spaced = cell.format
          .contains(CellMargins.propertyId) || table.format.contains(TableCellMargins.propertyId) ||
          table.format.contains(TableStyle.propertyId)
        val kept = without(
          element.presentation,
          Set(CssProperty.Width, CssProperty.VerticalAlign) ++ (if spaced then Set.empty
                                                                else WebLayout.paddings)
        )
        val stands = format.get(CellVerticalAlignment).map(_.align).collect {
          case VerticalAlign.Center => CssLayout.justify(CssJustify.Center)
          case VerticalAlign.Bottom => CssLayout.justify(CssJustify.End)
        }
        HtmlShape.Element(
          "div",
          identity(element),
          presentation =
            Css.column ++ CssLayout.cell(rows.start, rows.length, columns.start, columns.length) ++
              Vector(CssLayout.shrinking, CssLayout.wholeBox) ++ kept ++ stands ++ looks(format)
        )
    }

  // ---------------------------------------------------------------------------------------
  // Pictures and text boxes
  // ---------------------------------------------------------------------------------------

  // Where a float stands: beside the text of its paragraph where the text goes around it and it stands at a side, else on
  // lines of its own. A web page has no place on a page to measure from, so its offsets say nothing here.
  private def floated(floating: Floating): Vector[CssDeclaration] =
    val side = floating.horizontal.align.getOrElse(FloatAlign.Start)
    val away = floating.distances
    val room = Vector(
      CssLayout.margin(CssProperty.MarginTop, away.top),
      CssLayout.margin(CssProperty.MarginBottom, away.bottom)
    )
    val beside = floating.wrap match
      case FloatWrap.Square | FloatWrap.Tight | FloatWrap.Through => side != FloatAlign.Center
      case _                                                      => false
    if beside then
      room ++ (side match
        case FloatAlign.End =>
          Vector(
            CssLayout.float(CssFloat.End),
            CssLayout.margin(CssProperty.MarginLeft, atLeast(away.start))
          )
        case _ =>
          Vector(
            CssLayout.float(CssFloat.Start),
            CssLayout.margin(CssProperty.MarginRight, atLeast(away.end))
          ))
    else
      room ++ (side match
        case FloatAlign.Start  => Vector.empty
        case FloatAlign.Center => WebLayout.centred
        case FloatAlign.End    => Vector(Css.marginAuto(true)))

  // Text beside a float keeps a distance, stated or not.
  private def atLeast(distance: Length): Length =
    if distance.toEmu < WebLayout.BesideFloat.toEmu then WebLayout.BesideFloat else distance

  private def pictureOf(
      image: ImageNode,
      element: HtmlShape.Element,
      profile: RenderProfile
  ): HtmlShape =
    val floating = image.format.get(Floating)
    val most     = image.format.get(MaxWidth).map(_.width)
    val size     = Vector(most.fold(CssLayout.within)(CssLayout.atMost), CssLayout.heightFollows)
    val place    = floating.toVector.flatMap(value => CssLayout.block +: floated(value))
    val loaded   =
      if profile == RenderProfile.Editor then Vector.empty
      else Vector(HtmlAttribute("loading", "lazy"), HtmlAttribute("decoding", "async"))
    element.copy(
      attributes = element.attributes ++ loaded ++ sizesOf(image, most),
      presentation = over(element.presentation, size ++ place ++ looks(image.format))
    )

  private def sizesOf(image: ImageNode, most: Option[Length]): Vector[HtmlAttribute] =
    // A source set is a list: a URL with a space or a comma at its end would be read as two.
    val sizes = options.pictures
      .of(image)
      .filterNot(size => size.src.value.exists(_.isWhitespace) || size.src.value.endsWith(","))
      .distinctBy(_.width)
      .sortBy(_.width)
    if sizes.isEmpty then Vector.empty
    else
      val shown =
        (image.width.map(_.value) ++ most.map(length => length.toEmu / Length.PerPixel)).minOption
      Vector(
        HtmlAttribute(
          "srcset",
          sizes.map(size => s"${size.src.value} ${size.width}w").mkString(", ")
        ),
        HtmlAttribute(
          "sizes",
          shown.fold("100vw")(width => s"(max-width: ${width}px) 100vw, ${width}px")
        )
      )

  private def boxOf(box: TextBoxNode, described: HtmlShape): HtmlShape =
    val attributes = described match
      case element: HtmlShape.Element => element.attributes
      case run: HtmlShape.TextRun     => run.attributes
    val place = box.floating match
      case Some(floating) => Css.column ++ floated(floating)
      case None           => CssLayout.inlineColumn :+ Css.verticalAlign(CssVerticalAlign.Top)
    // It grows with its text, as everything on a web page does.
    HtmlShape.Element(
      "div",
      attributes,
      presentation =
        Vector(CssLayout.wholeBox, CssLayout.upTo(box.width), CssLayout.minHeight(box.height)) ++
          place ++ looks(box.format)
    )

object WebLayout:

  /** The key of the band before the first section break. */
  val FirstBand: String = "first"

  /** The attribute that names a band in an editor's HTML: its section break's id, or [[FirstBand]].
    */
  val BandAttribute: String = "data-ember-band"

  private val ButtonAbove  = Length.pixels(10)
  private val ButtonBeside = Length.pixels(20)
  private val ButtonFrame  = Length.pixels(1)
  private val BesideFloat  = Length.pixels(16)

  private val paddings =
    Set(
      CssProperty.PaddingTop,
      CssProperty.PaddingBottom,
      CssProperty.PaddingLeft,
      CssProperty.PaddingRight
    )

  private val linkLooks =
    Set(
      CssProperty.Color,
      CssProperty.TextDecoration,
      CssProperty.DecorationColor,
      CssProperty.DecorationStyle
    )

  private def centred: Vector[CssDeclaration] = Vector(Css.marginAuto(true), Css.marginAuto(false))

  private[web] def holdsBox(block: NodeId, document: DocumentRead): Boolean =
    document
      .childrenOf(block)
      .exists(child =>
        document.node(child).exists {
          case _: TextBoxNode       => true
          case _: InlineElementNode => holdsBox(child, document)
          case _                    => false
        }
      )

  private def looks(format: FormatSet): Vector[CssDeclaration] =
    format.get(Corners).map(corners => CssLayout.radius(corners.radius)).toVector ++
      format
        .get(Shadow)
        .map(shadow =>
          CssLayout.shadow(shadow.depth match
            case ShadowDepth.Low    => CssShadow.Low
            case ShadowDepth.Medium => CssShadow.Medium
            case ShadowDepth.High   => CssShadow.High)
        )

  /** The element around a band's blocks. */
  private def band(
      key: String,
      setup: FormatSet,
      anchor: Option[String],
      profile: RenderProfile,
      options: WebOptions,
      theme: ThemeNode
  ): HtmlShape.Element =
    val page = theme.setup.get(PageWidth).getOrElse(PageWidth(options.content, options.side))
    val tag  = setup.get(BandRole).map(_.part) match
      case None                      => "section"
      case Some(BandPart.Header)     => "header"
      case Some(BandPart.Navigation) => "nav"
      case Some(BandPart.Main)       => "main"
      case Some(BandPart.Footer)     => "footer"
    val height = setup.get(BandHeight).map(_.least).map {
      case BandMeasure.Fixed(length)   => CssLayout.minHeight(length)
      case BandMeasure.Window(percent) => CssLayout.minHeightOfWindow(percent)
    }
    val stands = setup.get(BandAlignment).map(_.align).collect {
      case BandAlign.Center => CssLayout.justify(CssJustify.Center)
      case BandAlign.Bottom => CssLayout.justify(CssJustify.End)
    }
    val padding = setup.get(BandPadding)
    val width   = setup.get(BandWidth).fold(Some(page.content))(_.content)
    def side(property: CssProperty, stated: BandPadding => Length) = width match
      // A stated space beside limited content is its least one: the rest of the window is shared by both sides.
      case Some(content) =>
        CssLayout.paddingAround(
          property,
          content,
          padding.map(stated).filter(_ != Length.zero).getOrElse(page.side)
        )
      case None => CssLayout.padding(property, padding.fold(Length.zero)(stated))
    val sticky =
      setup.get(BandSticky).toVector.flatMap(at => CssLayout.sticky(at.edge == BandEdge.Top))
    HtmlShape.Element(
      tag,
      anchor.map(HtmlAttribute("id", _)).toVector ++
        Option.when(profile == RenderProfile.Editor)(HtmlAttribute(BandAttribute, key)),
      presentation = (CssLayout.wholeBox +: Css.column) ++ stands ++ height ++ Vector(
        CssLayout.padding(CssProperty.PaddingTop, padding.fold(Length.zero)(_.top)),
        side(CssProperty.PaddingRight, _.end),
        CssLayout.padding(CssProperty.PaddingBottom, padding.fold(Length.zero)(_.bottom)),
        side(CssProperty.PaddingLeft, _.start)
      ) ++ setup.get(BandBackground).toVector.flatMap(behind(_, theme)) ++ sticky
    )

  private def behind(background: BandBackground, theme: ThemeNode): Vector[CssDeclaration] =
    def color(value: Color.Rgb) = CssColor.rgb(theme.valueOf(value))
    val layers                  = background.picture.toVector.flatMap { picture =>
      val position = picture.focus match
        case PictureFocus.Center => CssPosition.Center
        case PictureFocus.Top    => CssPosition.Top
        case PictureFocus.Bottom => CssPosition.Bottom
        case PictureFocus.Start  => CssPosition.Start
        case PictureFocus.End    => CssPosition.End
      Option.when(picture.dimmed > 0)(CssLayer.Veil(picture.dimmed)).toVector :+
        CssLayer.Picture(picture.source.src.value, position)
    } ++ background.gradient.map(gradient =>
      CssLayer.Gradient(color(gradient.from), color(gradient.to), gradient.angle)
    )
    background.fill.map(fill => Css.backgroundColor(color(fill))).toVector ++ CssLayout.background(
      layers
    )
