package ember.editor.web

import ember.editor.core.*
import ember.editor.document.FormatCss
import ember.editor.format.*
import ember.editor.html.*
import ember.editor.image.{ImageNode, MediaReference}
import ember.editor.link.LinkNode
import ember.editor.list.ListNumberings
import ember.editor.richtext.{FrameNode, HeadingNode, ParagraphNode}
import ember.editor.sdt.RegionBlockNode
import ember.editor.section.{FirstSectionNode, FloatAlign, Floating, FloatWrap, SectionNode, SectionSetupNode, TextBoxNode}
import ember.editor.table.{TableCellNode, TableNode, TablePlaces, TableRowNode, Tables}

import scala.annotation.tailrec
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

  // The document the bands' colours were last looked up for: every node of a page asks for them.
  @volatile private var lastColoured: (DocumentRead, Map[NodeId, BandStyle]) | Null = null

  /** The theme as it is where a node stands: with the colours of its band's style. */
  private def themeAt(node: NodeId, document: DocumentRead): ThemeNode =
    val theme    = ThemeNode.in(document)
    val known    = lastColoured
    val coloured =
      if known != null && (known._1 eq document) then known._2
      else
        val found = BandDress.coloured(document, theme)
        lastColoured = (document, found)
        found
    if coloured.isEmpty then theme
    else
      Iterator
        .iterate(Option(node))(_.flatMap(document.parentOf))
        .takeWhile(_.isDefined)
        .flatten
        .flatMap(coloured.get)
        .nextOption()
        .fold(theme)(_.within(theme))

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
      val dress = BandDress.of(setup, theme)
      HtmlChild.Group(
        key,
        WebLayout.band(key, dress, anchor, profile, options),
        WebLayout.picture(key, dress, options).toVector ++ shown ++
          folded(blocks, document, profile)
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
          // Its lines are around the question with its answer.
          val lines = Vector(
            spaces.borderTop.map(side => Css.borderTop(FormatCss.border(side))),
            spaces.borderBottom.map(side => Css.borderBottom(FormatCss.border(side)))
          ).flatten.map(shownIn(themeAt(heading.id, document)))
          val named = heading.format.get(ParagraphStyle).map(_.style.value)
          val fold  = HtmlChild.Group(
            s"fold ${heading.id.value}",
            HtmlShape.Element(
              "details",
              Option.when(closes.open)(HtmlAttribute("open", "")).toVector ++
                named.map(HtmlAttribute(WebLayout.StyleAttribute, _)),
              presentation = lines
            ),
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
      case (image: ImageNode, element: HtmlShape.Element)    =>
        pictureOf(image, element, document, profile)
      case (box: TextBoxNode, described)                => boxOf(box, described, document)
      case (_: SectionNode, element: HtmlShape.Element) =>
        HtmlShape.Element("div", element.attributes :+ HtmlAttribute("hidden", ""))
      case (frame: FrameNode, element: HtmlShape.Element)
          if !frame.isInstanceOf[InlineElementNode] =>
        element.copy(presentation = over(element.presentation, Css.column))
      case _ => shape
    def shown(presentation: Vector[CssDeclaration]) =
      if presentation.isEmpty then presentation
      else
        val theme = themeAt(node.id, document)
        spaced(presentation, theme).map(shownIn(theme))
    laidOut match
      case element: HtmlShape.Element =>
        element.copy(presentation = shown(element.presentation))
      case run: HtmlShape.TextRun => run.copy(presentation = shown(run.presentation))

  // As a web page writes them: the colours of the theme as it is now, lengths in pixels, and large letters smaller in a
  // window narrower than the design is made for.
  private def shownIn(theme: ThemeNode): CssDeclaration => CssDeclaration =
    val window = WebLayout.pageOf(theme, options).window
    declaration =>
      val coloured =
        if theme.colors.isEmpty then declaration
        else CssLayout.recoloured(theme.slot(_).map(CssColor.rgb))(declaration)
      CssLayout.inPixels(
        window.fold(coloured)(CssLayout.fluid(_, WebLayout.LargeLetters)(coloured))
      )

  // The space between letters that get smaller with the window gets smaller with them.
  private def spaced(
      presentation: Vector[CssDeclaration],
      theme: ThemeNode
  ): Vector[CssDeclaration] =
    val growing = WebLayout
      .pageOf(theme, options)
      .window
      .flatMap(_ => presentation.find(_.property eq CssProperty.FontSize))
      .map(_.typed)
      .collect { case CssValue.Size(size) if size.toEmu > WebLayout.LargeLetters.toEmu => size }
    growing.fold(presentation)(size => presentation.map(CssLayout.spacedWith(size)))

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

  private def looks(
      node: NodeId,
      format: FormatSet,
      document: DocumentRead
  ): Vector[CssDeclaration] =
    if WebLayout.Looks.exists(format.contains) then WebLayout.looks(format, themeAt(node, document))
    else Vector.empty

  private def textBlock(
      block: ParagraphNode | HeadingNode,
      element: HtmlShape.Element,
      document: DocumentRead,
      profile: RenderProfile
  ): HtmlShape =
    val resolved = formatOf(block.id, document)
    val format   = resolved.format
    // Beside the mark that opens and closes it, not below; its lines are those of the whole fold.
    val closes = profile != RenderProfile.Editor && block.isInstanceOf[HeadingNode] &&
      format.contains(Collapsible.propertyId)
    val line = Option.when(closes)(CssLayout.inline)
    // A page has one line height, in the editor as for a reader: the font's own is a matter of Word's.
    val lines = resolved.lineSpacing.collect { case LineRule.Multiple(per240) =>
      Css.lineHeight(CssLineHeight.Multiple(math.round(per240 * 1000.0 / 240).toInt))
    }
    val weight = format.get(TextWeight).map(value => CssLayout.weight(value.weight))
    val marked = format.get(Ornament).toVector.flatMap(ornamentOf(_, resolved, block.id, document))
    val flush  =
      if format.contains(Flush.propertyId) then flushIn(block.id, document) else Vector.empty
    // Buttons have the gap to a line above them over themselves, also in the first line: there it is none.
    val buttons = format
      .get(ButtonLinks)
      .filter(_.gap != Length.zero)
      .map(links => Css.marginTop(resolved.spaceBefore - links.gap))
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
    val named  = block.format.get(ParagraphStyle).map(_.style.value)
    val silent = profile != RenderProfile.Editor && format.contains(Decorative.propertyId)
    val drawn  =
      if closes then
        without(element.presentation, Set(CssProperty.BorderTop, CssProperty.BorderBottom))
      else element.presentation
    element.copy(
      tag = tag,
      attributes = element.attributes ++ named.map(HtmlAttribute(WebLayout.StyleAttribute, _)) ++
        Option.when(silent)(HtmlAttribute("aria-hidden", "true")),
      presentation = over(
        drawn,
        lines.toVector ++ weight ++ narrow ++ marked ++ buttons ++ flush ++
          looks(block.id, format, document) ++ line
      )
    )

  private def ornamentOf(
      ornament: Ornament,
      block: ResolvedBlockFormat,
      node: NodeId,
      document: DocumentRead
  ): Vector[CssDeclaration] =
    val color = CssColor.rgb(themeAt(node, document).valueOf(ornament.color))
    val shape = ornament.shape match
      case OrnamentShape.Line => CssMark.Line
      case OrnamentShape.Dot  => CssMark.Dot
    val before = ornament.place == OrnamentPlace.Before
    val edge   = ornament.place match
      case OrnamentPlace.Above  => CssEdge.Top
      case OrnamentPlace.Below  => CssEdge.Bottom
      case OrnamentPlace.Before => CssEdge.Start
    val place = block.alignment match
      case Align.Center => CssPlace.Center
      case Align.End    => CssPlace.End
      case _            => CssPlace.Start
    // Before words that do not begin at the edge: there the block is as wide as they are.
    val around = place match
      case CssPlace.Center if before => CssLayout.asWideAsWords +: WebLayout.centred
      case CssPlace.End if before    => Vector(CssLayout.asWideAsWords, Css.marginAuto(true))
      case _                         => Vector.empty
    val size = if before then ornament.width else ornament.height
    around ++ CssLayout.mark(
      shape,
      color,
      ornament.width,
      ornament.height,
      edge,
      place,
      size + ornament.gap
    )

  // Over the space its cell keeps at the sides, and above the first and below the last of its blocks.
  private def flushIn(block: NodeId, document: DocumentRead): Vector[CssDeclaration] =
    WebLayout.cellAround(block, document).toVector.flatMap { cell =>
      val space                = spaceOf(cell, document)
      def past(length: Length) = Length.emu(-length.toEmu)
      val blocks               = WebLayout.blocksIn(cell.id, document)
      Vector(Css.marginStart(past(space.start)), Css.marginEnd(past(space.end))) ++
        Option.when(blocks.headOption.contains(block))(Css.marginTop(past(space.top))) ++
        Option.when(blocks.lastOption.contains(block))(Css.marginBottom(past(space.bottom)))
    }

  // ---------------------------------------------------------------------------------------
  // Links as buttons
  // ---------------------------------------------------------------------------------------

  private def quietAt(node: NodeId, document: DocumentRead): Boolean =
    TextBlocks.blockOf(document, node).map(formatOf(_, document).format).exists { format =>
      format.contains(ButtonLinks.propertyId) || format.contains(PlainLinks.propertyId)
    }

  private def linkOf(
      link: LinkNode,
      element: HtmlShape.Element,
      document: DocumentRead
  ): HtmlShape =
    TextBlocks.blockOf(document, link.id).fold(element) { block =>
      val format = formatOf(block, document).format
      format.get(ButtonLinks) match
        case Some(links) => button(link, element, WebIndex.linksIn(document, block), links)
        case None if format.contains(PlainLinks.propertyId) =>
          element.copy(presentation =
            over(
              element.presentation,
              Vector(CssLayout.colorAround, Css.textLines(Set.empty))
            )
          )
        case None => element
    }

  private def button(
      link: LinkNode,
      element: HtmlShape.Element,
      beside: Vector[NodeId],
      buttons: ButtonLinks
  ): HtmlShape =
    val first = beside.headOption.forall(_ == link.id)
    val look  = buttons.others.filterNot(_ => first).getOrElse(buttons.first)
    val bare  = look.fill.isEmpty && !look.framed
    val text  = FormatCss.color(look.text)
    val frame = look.frame.orElse(look.fill).fold(text)(FormatCss.color)
    val edge  = CssBorder.Line(CssBorderStyle.Solid, WebLayout.ButtonFrame, frame)
    val box   = Vector(
      CssLayout.inlineBlock,
      CssLayout.within,
      CssLayout.wholeBox,
      CssLayout.padding(CssProperty.PaddingTop, buttons.above),
      CssLayout.padding(CssProperty.PaddingBottom, buttons.above)
    )
    val sides =
      if bare then Vector.empty
      else
        Vector(
          CssLayout.padding(CssProperty.PaddingLeft, buttons.beside),
          CssLayout.padding(CssProperty.PaddingRight, buttons.beside),
          Css.borderTop(edge),
          Css.borderBottom(edge),
          Css.borderStart(edge),
          Css.borderEnd(edge),
          CssLayout.radius(buttons.corners)
        )
    val whole =
      if buttons.whole then Vector(Css.widthPercent(100), Css.textAlign(CssTextAlign.Center))
      else Vector.empty
    val followed = !buttons.whole && !beside.lastOption.forall(_ == link.id)
    val gap      =
      if buttons.gap == Length.zero then Vector.empty
      else
        CssLayout.margin(CssProperty.MarginTop, buttons.gap) +:
          Option.when(followed)(CssLayout.margin(CssProperty.MarginRight, buttons.gap)).toVector
    element.copy(
      attributes = element.attributes :+
        HtmlAttribute(WebLayout.ButtonAttribute, if bare then "words" else "box"),
      presentation = over(
        element.presentation,
        box ++ sides ++ whole ++ gap ++ Vector(Css.color(text), Css.textLines(Set.empty)) ++
          look.fill.map(fill => Css.backgroundColor(FormatCss.color(fill)))
      )
    )

  // A link's words have the colour and the line of a link; a button's words have the button's, and those of a link that
  // is to look as the words around it have theirs.
  private def wordsOf(text: TextNode, run: HtmlShape.TextRun, document: DocumentRead): HtmlShape =
    val coloured = run.marks.contains(WebLayout.Underlined) ||
      run.presentation.exists(declaration => WebLayout.linkLooks(declaration.property))
    def linked = Iterator
      .iterate(document.parentOf(text.id))(_.flatMap(document.parentOf))
      .takeWhile(_.isDefined)
      .flatten
      .flatMap(document.node)
      .takeWhile(_.isInstanceOf[InlineElementNode])
      .exists(_.isInstanceOf[LinkNode])
    if coloured && linked && quietAt(text.id, document) then
      run.copy(
        marks = run.marks.filterNot(_ == WebLayout.Underlined),
        presentation = without(run.presentation, WebLayout.linkLooks)
      )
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
    val most  = format.get(MaxWidth).map(_.width)
    val named = table.format
      .get(TableStyle)
      .map(style => HtmlAttribute(WebLayout.StyleAttribute, style.style.value))
    val look = looks(table.id, format, document)
    format.get(GridLayout) match
      case Some(grid) =>
        val width = (format.get(TableWidth).map(_.width), most) match
          case (Some(TableMeasure.Fixed(length)), _)  => Vector(CssLayout.upTo(length))
          case (Some(TableMeasure.Percent(share)), _) => Vector(Css.widthPercent(share))
          case (_, Some(length))                      => Vector(CssLayout.upTo(length))
          case _                                      => Vector(Css.widthPercent(100))
        HtmlShape.Element(
          "div",
          identity(element) ++ named,
          presentation =
            CssLayout.grid(shares(table, format, document), grid.columnGap, grid.rowGap) ++
              (CssLayout.wholeBox +: width) ++ place ++ look
        )
      case None =>
        // As wide as it states, as long as there is so much room.
        val width = element.presentation.collectFirst {
          case declaration if declaration.property == CssProperty.Width => declaration.typed
        } match
          case Some(CssValue.Size(length)) =>
            Vector(CssLayout.upTo(most.fold(length)(shorter(length, _))))
          case _ => most.map(CssLayout.upTo).toVector
        element.copy(
          attributes = element.attributes ++ named,
          presentation = over(element.presentation, width ++ look)
        )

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
      // What reaches a round edge ends there.
      val cut = Option.when(
        format.contains(Corners.propertyId) && WebLayout
          .blocksIn(cell.id, document)
          .exists(formatOf(_, document).format.contains(Flush.propertyId))
      )(CssLayout.cut)
      val look = looks(cell.id, format, document) ++ cut
      if whole.get(GridLayout).isEmpty then
        if cell.covered || whole.get(ColumnWidths).isEmpty then
          element.copy(presentation = element.presentation ++ look)
        else
          val all  = shares(table, whole, document)
          val mine = columns.map(all.lift(_).getOrElse(0).toDouble).sum
          val wide = Css.widthPercent(mine / all.map(_.toDouble).sum * 100)
          element.copy(presentation = over(element.presentation, wide +: look))
      else if cell.covered then
        HtmlShape.Element("div", identity(element) :+ HtmlAttribute("hidden", ""))
      else
        val kept = without(
          element.presentation,
          Set(CssProperty.Width, CssProperty.VerticalAlign) ++
            (if hasMargins(cell, table) then Set.empty else WebLayout.paddings)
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
              Vector(CssLayout.shrinking, CssLayout.wholeBox) ++ kept ++ stands ++ look
        )
    }

  // What every table has from the document's default style is a table's margin, not a grid's: its columns have gaps.
  private def hasMargins(cell: TableCellNode, table: TableNode): Boolean =
    cell.format.contains(CellMargins.propertyId) ||
      table.format.contains(TableCellMargins.propertyId) ||
      table.format.contains(TableStyle.propertyId)

  /** The space a cell keeps within its edges, as it is shown. */
  private def spaceOf(cell: TableCellNode, document: DocumentRead): CellSpace =
    val none = CellSpace(Length.zero, Length.zero, Length.zero, Length.zero)
    Tables.contextOfCell(document, cell.id).fold(none) { at =>
      val context = contexts.contextOf(document)
      val table   = context.table(document, at.grid.table.id).format
      if table.contains(GridLayout.propertyId) && !hasMargins(cell, at.grid.table) then none
      else TableLooks.margins(table, context.cell(document, cell.id).fold(cell.format)(_.format))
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
      document: DocumentRead,
      profile: RenderProfile
  ): HtmlShape =
    val floating = image.format.get(Floating)
    val most     = image.format.get(MaxWidth).map(_.width)
    val size     = image.format.get(PictureCut) match
      // As wide as it may be: where it is cut, its own size says nothing.
      case Some(cut) =>
        Vector(
          most.fold(Css.widthPercent(100))(CssLayout.upTo),
          CssLayout.heightFollows,
          CssLayout.ratio(cut.width, cut.height),
          Css.verticalAlign(CssVerticalAlign.Top)
        ) ++ CssLayout.filling(WebLayout.positionOf(cut.focus))
      case None =>
        Vector(most.fold(CssLayout.within)(CssLayout.atMost), CssLayout.heightFollows)
    val place  = floating.toVector.flatMap(value => CssLayout.block +: floated(value))
    val loaded =
      if profile == RenderProfile.Editor then Vector.empty
      else Vector(HtmlAttribute("loading", "lazy"), HtmlAttribute("decoding", "async"))
    element.copy(
      attributes = element.attributes ++ loaded ++ sizesOf(image, most),
      presentation =
        over(element.presentation, size ++ place ++ looks(image.id, image.format, document))
    )

  private def sizesOf(image: ImageNode, most: Option[Length]): Vector[HtmlAttribute] =
    // A source set is a list: a URL with a space or a comma at its end would be read as two.
    val sizes = WebLayout
      .sizesOf(image.source, options)
      .filterNot(size => size.src.value.exists(_.isWhitespace) || size.src.value.endsWith(","))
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

  private def boxOf(box: TextBoxNode, described: HtmlShape, document: DocumentRead): HtmlShape =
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
          place ++ looks(box.id, box.format, document)
    )

object WebLayout:

  /** The key of the band before the first section break. */
  val FirstBand: String = "first"

  /** The attribute that names a band in an editor's HTML: its section break's id, or [[FirstBand]].
    */
  val BandAttribute: String = "data-ember-band"

  /** The attribute that names the style of a band, a paragraph, a heading or a table by its id, in
    * an editor and on a page: where a site's style sheet adds what a design has no word for.
    */
  val StyleAttribute: String = "data-ember-style"

  /** The attribute of a link that is a button: `box`, or `words` for one without a colour and a
    * frame.
    */
  val ButtonAttribute: String = "data-ember-button"

  /** The attribute of the element that is the picture behind a band. */
  val PictureAttribute: String = "data-ember-picture"

  private val ButtonFrame = Length.pixels(1)
  private val BesideFloat = Length.pixels(16)

  // Letters of text stay as they are in a narrow window; those of a title have to fit in.
  private val LargeLetters = Length.pixels(28)

  // The window of a design that does not say its own, and the points of a fine screen a pixel of a page has.
  private val DesignWindow = Length.pixels(1440)
  private val FineScreen   = 2

  private val Looks = Vector(Corners.propertyId, Shadow.propertyId, Backdrop.propertyId)

  private def positionOf(focus: PictureFocus): CssPosition = CssPosition(focus.x, focus.y)

  private def pageOf(theme: ThemeNode, options: WebOptions): PageWidth =
    theme.setup.get(PageWidth).getOrElse(PageWidth(options.content, options.side))

  private def sizesOf(picture: MediaReference, options: WebOptions): Vector[PictureSize] =
    options.pictures.of(picture).distinctBy(_.width).sortBy(_.width)

  private val paddings =
    Set(
      CssProperty.PaddingTop,
      CssProperty.PaddingBottom,
      CssProperty.PaddingLeft,
      CssProperty.PaddingRight
    )

  private val Underlined = "u"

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

  /** The cell a block stands in, by itself or in a region that has its place there. */
  @tailrec
  private def cellAround(block: NodeId, document: DocumentRead): Option[TableCellNode] =
    document.parentOf(block).flatMap(document.node) match
      case Some(cell: TableCellNode)     => Some(cell)
      case Some(region: RegionBlockNode) => cellAround(region.id, document)
      case _                             => None

  /** The blocks of a cell in their order; a region in it is as good as what it holds. */
  private def blocksIn(node: NodeId, document: DocumentRead): Vector[NodeId] =
    document
      .childrenOf(node)
      .flatMap(child =>
        document.node(child) match
          case Some(region: RegionBlockNode) => blocksIn(region.id, document)
          case _                             => Vector(child)
      )

  private def looks(format: FormatSet, theme: ThemeNode): Vector[CssDeclaration] =
    def color(value: Color.Rgb) = CssColor.rgb(theme.valueOf(value))
    val shadow                  = format
      .get(Shadow)
      .map(_.depth match
        case ShadowDepth.Low    => CssShadow.Low
        case ShadowDepth.Medium => CssShadow.Medium
        case ShadowDepth.High   => CssShadow.High)
    val sheets = format
      .get(Backdrop)
      .fold(Vector.empty)(_.sheets)
      .map(sheet => CssSheet(color(sheet.color), sheet.right, sheet.down, sheet.ground.map(color)))
    format.get(Corners).map(corners => CssLayout.radius(corners.radius)).toVector ++
      CssLayout.behind(sheets, shadow)

  /** The element around a band's blocks. */
  private def band(
      key: String,
      dress: BandDress,
      anchor: Option[String],
      profile: RenderProfile,
      options: WebOptions
  ): HtmlShape.Element =
    val setup = dress.setup
    val page  = pageOf(dress.theme, options)
    val tag   = setup.get(BandRole).map(_.part) match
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
          padding.map(stated).filter(_ != Length.zero).getOrElse(page.side),
          page.window
        )
      case None => CssLayout.padding(property, padding.fold(Length.zero)(stated))
    val background = setup.get(BandBackground)
    val picture    = background.flatMap(_.picture)
    // The content begins below a picture across the top.
    val above = picture.map(_.area).collect { case PictureArea.Above(height) => height }
    // A band that stays in view is an element something can stand behind of as well.
    val stays  = setup.get(BandSticky).map(at => CssLayout.sticky(at.edge == BandEdge.Top))
    val placed =
      if picture.isEmpty then stays.getOrElse(Vector.empty)
      else stays.fold(CssLayout.holdsBehind)(_ :+ CssLayout.apart)
    // The colours of the band's style, for what stands in it: that of its text, and each by its name for the style sheets
    // of what knows no document.
    val colours = dress.style.toVector.flatMap(_.colors).flatMap { slot =>
      val color = CssColor.rgb(slot.value)
      Option.when(slot.slot == ThemeNode.slots.head)(Css.color(color)).toVector :+
        CssLayout.slot(slot.slot, color)
    }
    HtmlShape.Element(
      tag,
      anchor.map(HtmlAttribute("id", _)).toVector ++
        Option.when(profile == RenderProfile.Editor)(HtmlAttribute(BandAttribute, key)) ++
        dress.style.map(style => HtmlAttribute(StyleAttribute, style.id)),
      presentation = (CssLayout.wholeBox +: Css.column) ++ stands ++ height ++ Vector(
        CssLayout.padding(
          CssProperty.PaddingTop,
          padding.fold(Length.zero)(_.top) + above.getOrElse(Length.zero)
        ),
        side(CssProperty.PaddingRight, _.end),
        CssLayout.padding(CssProperty.PaddingBottom, padding.fold(Length.zero)(_.bottom)),
        side(CssProperty.PaddingLeft, _.start)
      ) ++ background.toVector.flatMap(behind(_, dress.theme)) ++ placed ++ colours
    )

  /** The picture behind a band, as an element of its own: it may take a part of the band, and pass
    * over into what else is behind it.
    */
  private def picture(key: String, dress: BandDress, options: WebOptions): Option[HtmlChild] =
    dress.setup.get(BandBackground).flatMap(_.picture).map { picture =>
      val (start, end, width, height) = picture.area match
        case PictureArea.Whole                           => (Some(0), None, 100, None)
        case PictureArea.Beside(PictureSide.Start, part) => (Some(0), None, part, None)
        case PictureArea.Beside(PictureSide.End, part)   => (None, Some(0), part, None)
        case PictureArea.Above(high)                     => (Some(0), None, 100, Some(high))
      // The smallest of the sizes a site has that fills its place on a fine screen.
      val window = pageOf(dress.theme, options).window.getOrElse(DesignWindow)
      val needed = window.toEmu / Length.PerPixel * width / 100 * FineScreen
      val sizes  = sizesOf(picture.source, options)
      val source =
        sizes.find(_.width >= needed).orElse(sizes.lastOption).fold(picture.source.src)(_.src)
      val fades = picture.fades.map { fade =>
        val edge = fade.edge match
          case PictureEdge.Start  => CssEdge.Start
          case PictureEdge.End    => CssEdge.End
          case PictureEdge.Top    => CssEdge.Top
          case PictureEdge.Bottom => CssEdge.Bottom
        CssFade(edge, fade.reach, fade.rest)
      }
      val said =
        if picture.description.trim.isEmpty then Vector(HtmlAttribute("aria-hidden", "true"))
        else Vector(HtmlAttribute("role", "img"), HtmlAttribute("aria-label", picture.description))
      HtmlChild.Group(
        s"picture $key",
        HtmlShape.Element(
          "div",
          said :+ HtmlAttribute(PictureAttribute, ""),
          presentation = CssLayout.behindAll(start, end, width, height) ++
            CssLayout
              .background(Vector(CssLayer.Picture(source.value, positionOf(picture.focus)))) ++
            Option.when(picture.dimmed > 0)(CssLayout.light(100 - picture.dimmed)) ++
            CssLayout.fading(fades)
        ),
        Vector.empty
      )
    }

  private def behind(background: BandBackground, theme: ThemeNode): Vector[CssDeclaration] =
    def color(value: Color.Rgb) = CssColor.rgb(theme.valueOf(value))
    val layers                  = background.glows.map(glow =>
      CssLayer.Glow(color(glow.color), glow.strength, glow.x, glow.y, glow.width, glow.height)
    ) ++ background.gradient.map(gradient =>
      CssLayer.Gradient(color(gradient.from), color(gradient.to), gradient.angle)
    )
    background.fill.map(fill => Css.backgroundColor(color(fill))).toVector ++ CssLayout.background(
      layers
    )
