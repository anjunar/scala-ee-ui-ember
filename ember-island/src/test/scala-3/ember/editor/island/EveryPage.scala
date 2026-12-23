package ember.editor.island

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import ember.editor.addin.*
import ember.editor.browseraddin.*
import ember.editor.code.{CodeBlockNode, CodeInfo}
import ember.editor.core.*
import ember.editor.document.*
import ember.editor.field.*
import ember.editor.format.*
import ember.editor.image.{ImageNode, MediaId, MediaReference, MediaUrlPolicy, PositivePixels}
import ember.editor.json.JsonValue
import ember.editor.link.{LinkNode, LinkTarget, LinkUrlPolicy}
import ember.editor.list.*
import ember.editor.richtext.*
import ember.editor.sdt.*
import ember.editor.section.*
import ember.editor.table.*
import ember.editor.web.*

/** Pages with every node, mark and property there is in the documents of a page's editor.
  *
  * What they are as JSON and as HTML with Ember 3.7.0 is in [[Ember37]]: `tools/ember-3.7` compiles
  * this file with that release and writes it down.
  */
object EveryPage:

  // -----------------------------------------------------------------------------------------------
  // An add-in
  // -----------------------------------------------------------------------------------------------

  private final class Named(name: String, val title: String, val placement: Placement)
      extends PartType[String]:
    val key: PartKey                   = PartKey(s"shop.$name")
    val defaults: String               = "?"
    def text(settings: String): String = s"$title $settings"
    val codec: SettingsCodec[String]   =
      SettingsCodec.of[String](value =>
        JsonValue.obj("value" -> JsonValue.Str(value), "count" -> JsonValue.num(3))
      )((settings, at) => settings.string("value", at))

  private val offer = new Named("offer", "Angebot", Placement.Block)
  private val price = new Named("price", "Preis", Placement.Inline)

  private final class Element(tag: String, name: String, text: String) extends ElementComponent:
    val tagName                  = tag
    override def compose(): Unit =
      addClass(name)
      Runtime.mount(TextComponent(text), this): Unit

  private final class Plain(val part: PartType[String], tag: String) extends PartView[String]:
    def show(settings: String, context: PartContext): AbstractComponent =
      new Element(tag, part.key.name, s"${part.title}: $settings & mehr")

  private object Shop extends BrowserAddIn:
    val addIn: AddIn = new AddIn:
      val manifest: AddInManifest             = AddInManifest(AddInId("shop"), "1.0.0", "Laden")
      override val parts: Vector[PartType[?]] = Vector(offer, price)
    val views: Vector[PartView[?]] = Vector(new Plain(offer, "section"), new Plain(price, "strong"))

  val addIns: BrowserAddIns = BrowserAddIns.of(Vector(Shop))

  /** The sizes a site has of a picture. */
  val pictures: PictureSizes = picture =>
    if picture.src.value != "/media/pic.jpg" then Vector.empty
    else Vector(1200, 400).map(width => PictureSize(media(s"/media/pic-$width.webp"), width))

  // -----------------------------------------------------------------------------------------------
  // The nodes
  // -----------------------------------------------------------------------------------------------

  private val root = NodeId("root")

  private def media(path: String)                 = MediaUrlPolicy.default.unsafe(path)
  private def px(value: Int): Length              = Length.pixels(value)
  private def pt(value: Double): Length           = Length.ofUnits(value, Length.PerPoint).get
  private def ids(names: String*): Vector[NodeId] = names.map(NodeId(_)).toVector
  private def formats(all: FormatProperty*)       = FormatSet.of(all*)
  private def words(name: String, text: String, marks: TextMark*): TextNode =
    TextNode(NodeId(name), text, MarkSet.of(marks*))

  private def paragraph(name: String, text: String, all: FormatProperty*): Vector[EditorNode] =
    Vector(ParagraphNode(NodeId(name), ids(s"$name-t"), formats(all*)), words(s"$name-t", text))

  private def broken(reasons: Iterable[String]): Nothing =
    throw new IllegalStateException(reasons.mkString("; "))

  private def built(schema: Schema, body: Vector[EditorNode], head: Vector[HeadPartNode])(
      beside: EditorNode*
  ): Document = Document
    .build(
      schema,
      root,
      body ++ (HeadNode(NodeId("head"), head.map(_.id)) +: head) ++ beside,
      Some(NodeId("head"))
    )
    .fold(violations => broken(violations.map(_.render)), identity)

  /** The pages by their names. */
  def all(schema: Schema): Vector[(String, Document)] = Vector(
    "bands"   -> bands(schema),
    "text"    -> text(schema),
    "tables"  -> tables(schema),
    "regions" -> regions(schema)
  )

  // -----------------------------------------------------------------------------------------------
  // The page of a site
  // -----------------------------------------------------------------------------------------------

  private val dark: Color.Rgb   = Color.rgb(0x102030)
  private val light: Color.Rgb  = Color.rgb(0xffffff)
  private val accent: Color.Rgb = Color.Rgb(0x010203, Some(ThemeColor("accent1", 0, 191)))

  private val picture = BandPicture(
    MediaReference(media("/media/hero.jpg"), MediaId.parse("hero-1")),
    PictureFocus.Top,
    40,
    PictureArea.Beside(PictureSide.End, 58),
    Vector(PictureFade(PictureEdge.Start, 38, 5), PictureFade(PictureEdge.Bottom, 20)),
    "Ein Garten"
  )

  private def image(name: String, all: FormatProperty*): ImageNode = ImageNode(
    NodeId(name),
    MediaReference(media("/media/pic.jpg"), None),
    "Ein \"Bild\" <1>",
    Some("Titel"),
    PositivePixels.parse(600),
    PositivePixels.parse(400),
    formats(all*)
  )

  private def bands(schema: Schema): Document =
    val first = formats(
      BandBackground(
        Some(dark),
        Some(BandGradient(dark, accent, 90)),
        Some(picture),
        Vector(BandGlow(light, 12, 85, 0, 60, 70))
      ),
      BandHeight(BandMeasure.Window(60)),
      BandPadding(px(32), px(48), px(3), px(4)),
      BandAlignment(BandAlign.Center),
      BandRole(BandPart.Header),
      BandSticky(BandEdge.Top)
    )
    val second = formats(
      SectionBreak(SectionStart.Continuous),
      BandWidth.limited(px(700)),
      BandHeight(BandMeasure.Fixed(px(300))),
      StyledBand("dark"),
      BandRole(BandPart.Main),
      BandAnchor("alles_Neue-1")
    )
    val third   = formats(SectionBreak(SectionStart.Continuous), BandWidth.full)
    val heading = formats(
      Corners(px(4)),
      Shadow(ShadowDepth.High),
      Backdrop(
        Vector(
          BackSheet(dark, px(16), px(-16)),
          BackSheet(dark, px(-8), px(8), ground = Some(light))
        )
      ),
      MaxWidth(px(500)),
      PlainLinks(),
      TextWeight(600),
      Ornament(OrnamentShape.Dot, dark, OrnamentPlace.Before, px(6), px(6), px(10)),
      Flush(),
      Collapsible(open = true)
    )
    val buttons = ButtonLinks(
      Some(accent),
      Color.rgb(0x112233),
      px(2),
      frame = Some(light),
      above = px(14),
      beside = px(28),
      gap = px(12),
      others = Some(ButtonLook(Some(dark), light, Some(light), framed = false))
    )
    val theme = ThemeNode(
      colors = Vector(ThemeSlot("text1", 0x20201e), ThemeSlot("accent1", 0xaf491f)),
      fonts = Vector(FontName("Inter"), FontName("Libre Baskerville")),
      setup = formats(
        PageWidth(px(800), px(20), Some(px(1280))),
        BandStyles(
          Vector(
            BandStyle(
              "dark",
              "Dunkel",
              Vector(ThemeSlot("text1", 0xfefefe), ThemeSlot("background1", 0x112233)),
              formats(BandBackground(fill = Some(Color.Rgb(0, Some(ThemeColor("background1"))))))
            )
          )
        )
      )
    )
    val body = Vector(
      RootNode(
        root,
        ids("h", "under", "cta", "s2", "grid", "deco", "p", "s3", "part", "line", "foot")
      ),
      HeadingNode(NodeId("h"), ids("h-t"), HeadingLevel.H1, heading),
      words(
        "h-t",
        "Willkommen & hallo",
        FontSize(px(64)),
        CharacterSpacing(px(-3)),
        TextColor(accent)
      )
    ) ++ paragraph("under", "Unter der Überschrift", TextWeight(300)) ++ Vector(
      ParagraphNode(
        NodeId("cta"),
        ids("cta-t", "link", "mail"),
        formats(Alignment(Align.Center), buttons)
      ),
      words("cta-t", "Gleich "),
      LinkNode(
        NodeId("link"),
        ids("link-t"),
        LinkTarget(LinkUrlPolicy.default.unsafe("/kontakt?a=1&b=2"), Some("Zum Formular"))
      ),
      words("link-t", "schreiben", StandardMarks.Underline),
      LinkNode(
        NodeId("mail"),
        ids("mail-t"),
        LinkTarget(LinkUrlPolicy.default.unsafe("mailto:info@example.org"))
      ),
      words("mail-t", "oder mailen"),
      SectionNode(NodeId("s2"), second),
      TableNode(
        NodeId("grid"),
        ids("r0"),
        header = false,
        format =
          formats(GridLayout(px(30), px(20)), ColumnWidths(Vector(px(100), px(200), px(100))))
      ),
      TableRowNode(NodeId("r0"), ids("c0", "c1", "c2")),
      TableCellNode(NodeId("c0"), ids("c0-p"), format = formats(Corners(px(3)))),
      TableCellNode(
        NodeId("c1"),
        ids("c1-p"),
        format = formats(CellShading(Color.rgb(0xeeeeee)), Shadow(ShadowDepth.Low))
      ),
      TableCellNode(
        NodeId("c2"),
        ids("c2-p"),
        format = formats(CellVerticalAlignment(VerticalAlign.Center))
      )
    ) ++ paragraph("c0-p", "Eins") ++ paragraph("c1-p", "Zwei") ++ paragraph("c2-p", "Drei") ++
      paragraph("deco", "★", Decorative()) ++ Vector(
        ParagraphNode(NodeId("p"), ids("p-t", "box", "pic", "turned")),
        words("p-t", "Daneben steht ein Kasten."),
        TextBoxNode(
          NodeId("box"),
          px(240),
          px(90),
          ids("b"),
          formats(
            Floating(
              horizontal = FloatAxis(FloatFrom.Column, align = Some(FloatAlign.End)),
              wrap = FloatWrap.Square
            )
          )
        ),
        image("pic", PictureCut(4, 5, PictureFocus(50, 30)), Corners(px(12))),
        image("turned", PictureRotation(900000), PictureCrop(10000, 5000, 0, 333)),
        SectionNode(NodeId("s3"), third),
        PartBlockNode(NodeId("part"), PartPayload.of(offer, "Kaffee <frisch>")),
        ThematicBreakNode(NodeId("line"), formats(DeviceBlock())),
        ParagraphNode(NodeId("foot"), ids("foot-t", "cost")),
        words("foot-t", "Heute "),
        PartInlineNode(NodeId("cost"), PartPayload.of(price, "4,50 €"))
      ) ++ paragraph("b", "Im Kasten")
    built(
      schema,
      body,
      DefaultTemplate.nodes.collect { case part: HeadPartNode => part } ++
        Vector(FirstSectionNode(FirstSectionNode.fixedId, first), theme)
    )(DefaultTemplate.nodes.filterNot(_.isInstanceOf[HeadPartNode])*)

  // -----------------------------------------------------------------------------------------------
  // Text
  // -----------------------------------------------------------------------------------------------

  private def text(schema: Schema): Document =
    val everything = formats(
      Alignment(Align.Distribute),
      TextDirection(Direction.RightToLeft),
      IndentStart(pt(36)),
      IndentEnd(pt(-4.5)),
      FirstLineIndent(pt(12)),
      SpaceBefore(pt(3)),
      SpaceAfter(pt(9.35)),
      LineSpacing(LineRule.AtLeast(pt(15))),
      ContextualSpacing(true),
      KeepWithNext(false),
      KeepLines(true),
      PageBreakBefore(false),
      WidowControl(true),
      TabStops(
        Vector(
          TabStop(pt(72)),
          TabStop(pt(144), TabAlign.Decimal, TabLeader.Dots),
          TabStop(pt(216), TabAlign.End, TabLeader.MiddleDot)
        ),
        Vector(pt(36))
      ),
      BorderTop(Border(BorderStyle.ThinThickSmallGap, pt(3), Color.Auto, pt(1))),
      BorderBottom(Border.none),
      BorderStart(Border(BorderStyle.Dotted)),
      BorderEnd(Border(BorderStyle.Wave, pt(0.75), accent)),
      BorderBetween(Border(BorderStyle.Single)),
      Shading(Color.rgb(0xd9e2f3)),
      ParagraphStyle(StyleId("ListParagraph")),
      OutlineLevel(7),
      SuppressHyphenation(true),
      SuppressLineNumbers(true)
    )
    val numbering = NumberingDefinitionNode.of(
      NumberingId("chapters"),
      Vector(
        NumberingLevel(NumberFormat.UpperRoman, "%1.", block = formats(IndentStart(pt(18)))),
        NumberingLevel(NumberFormat.LowerLetter, "%1.%2)", 2, suffix = LevelSuffix.Space)
      )
    )
    val body = Vector(
      RootNode(
        root,
        ids(
          "a",
          "b",
          "n1",
          "n2",
          "n3",
          "code",
          "quote",
          "rule",
          "list",
          "f",
          "toc",
          "alien",
          "tail"
        )
      ),
      ParagraphNode(NodeId("a"), ids("a1", "a2", "a3", "a4", "a5"), everything),
      words(
        "a1",
        "alles",
        StandardMarks.Strong,
        StandardMarks.Emphasis,
        StandardMarks.Strike,
        MarkOff(StandardMarks.Underline.markId),
        FontFamily(FontName("Yu Gothic", Some("Yu Gothic"), Some("Arial"))),
        FontSize.halfPoints(21),
        TextColor(Color.Auto),
        Highlight(Color.rgb(0x00ff00)),
        VerticalPosition(Script.Subscript),
        CharacterSpacing(pt(-0.5)),
        Language(LanguageTag("zh-Hant-TW")),
        UnderlineStyle(UnderlineKind.DashDotDotHeavy, Color.rgb(0x123456)),
        CharacterStyle(StyleId("Hyperlink"))
      ),
      words("a2", "GROSS\tund", AllCaps, NoProof),
      words("a3", " klein ", SmallCaps),
      words("a4", "geheim", Hidden),
      words("a5", "code & <mehr>", StandardMarks.InlineCode),
      ParagraphNode(
        NodeId("b"),
        ids("b1", "b2", "b3", "b4", "b5"),
        formats(Numbering.Unnumbered, LineSpacing(LineRule.Multiple(276)), OutlineLevel.BodyText)
      ),
      words("b1", "Erste  Zeile "),
      BreakNode(NodeId("b2"), BreakKind.Hard),
      words("b3", "zweite", StandardMarks.Underline),
      BreakNode(NodeId("b4"), BreakKind.Soft),
      words("b5", " dritte ")
    ) ++
      paragraph("n1", "Kapitel", Numbering.Numbered(NumberingId("chapters"), 0)) ++
      paragraph("n2", "Abschnitt", Numbering.Numbered(NumberingId("chapters"), 1)) ++
      paragraph("n3", "Neu", Numbering.Numbered(NumberingId("chapters"), 0), NumberingRestart(4)) ++
      Vector(
        CodeBlockNode(NodeId("code"), ids("code-t"), CodeInfo.of("scala")),
        words("code-t", "val a = \"<b>\"\n  a && b"),
        QuoteNode(NodeId("quote"), ids("quote-p")),
        ThematicBreakNode(NodeId("rule")),
        ListNode(
          NodeId("list"),
          ids("i1", "i2"),
          ListKind.Ordered,
          start = 3,
          format = formats(ListNumbering(NumberingId("chapters"), continues = true))
        ),
        ListItemNode(NodeId("i1"), ids("i1-p", "inner")),
        ListItemNode(NodeId("i2"), ids("i2-p")),
        ListNode(NodeId("inner"), ids("i3"), ListKind.Unordered, tight = false),
        ListItemNode(NodeId("i3"), ids("i3-p"))
      ) ++ paragraph("quote-p", "Zitat") ++ paragraph("i1-p", "Drei") ++ paragraph(
        "i2-p",
        "Vier"
      ) ++
      paragraph("i3-p", "Innen") ++ Vector(
        ParagraphNode(NodeId("f"), ids("f1", "f2", "f3", "f4", "f5", "f6", "f7")),
        FieldNode(NodeId("f1"), FieldKind.MergeField("title"), MarkSet.of(StandardMarks.Strong)),
        FieldNode(NodeId("f2"), FieldKind.DocumentProperty("title")),
        FieldNode(NodeId("f3"), FieldKind.Sequence("Bild")),
        FieldNode(NodeId("f4"), FieldKind.CrossReference(NodeId("n1"), ReferenceShow.Text)),
        FieldNode(NodeId("f5"), FieldKind.PageNumber, cached = "7"),
        FieldNode(NodeId("f6"), FieldKind.Raw("ADDIN x"), cached = "roh"),
        ForeignInlineNode(
          NodeId("f7"),
          ForeignPayload("docx", "<w:x/>"),
          ForeignDisplay.Box("Formel")
        ),
        TocNode(NodeId("toc"), TocSpec(2, pageNumbers = false)),
        ForeignBlockNode(
          NodeId("alien"),
          ForeignPayload("docx", "<w:chart/>"),
          ForeignDisplay.Picture(
            MediaReference(media("/media/chart.png"), None),
            "Diagramm",
            PositivePixels.parse(320)
          )
        )
      ) ++ paragraph("tail", "Ende")
    val first = FirstSectionNode(
      FirstSectionNode.fixedId,
      formats(
        PageSize.Letter,
        PageMargins.Wide.copy(gutter = Length.millimetres(5)),
        SectionColumns(2, separator = true),
        PageNumbering(NumberFormat.LowerRoman, Some(1)),
        TitlePage(true),
        PageVerticalAlignment(PageAlign.Center),
        OddEvenPages(true),
        LineNumbering(5, 3, Some(Length.millimetres(4)), LineNumberRestart.EachSection),
        Hyphenation(zone = Some(Length.millimetres(5)), limit = 2, caps = false)
      ),
      ids("header")
    )
    val style = StyleNode.of(
      StyleId("MyQuote"),
      StyleKind.Paragraph,
      name = "Mein Zitat",
      basedOn = Some(DefaultTemplate.Normal),
      next = Some(DefaultTemplate.Normal),
      format = StyleFormat(formats(IndentStart(pt(18))), MarkSet.of(StandardMarks.Emphasis))
    )
    val styles = DefaultTemplate.styles :+ style
    built(
      schema,
      body,
      Vector(
        StyleSheetNode.of(DefaultTemplate.defaults, styles),
        NumberingSheetNode.of(Vector(numbering)),
        first,
        MetadataNode(MetadataNode.fixedId, "Der Titel", creator = "Jemand"),
        MailMergeNode(
          MailMergeNode.fixedId,
          MergeData(Vector("title", "no"), Vector(Vector("Kaffee", "1"), Vector("Tee", "2"))),
          Some(1)
        )
      )
    )(
      (styles :+ numbering) ++
        (HeaderFooterNode(
          NodeId("header"),
          HeaderFooterRole.Header,
          HeaderFooterVariant.First,
          ids("hp")
        ) +: paragraph("hp", "Kopf"))*
    )

  // -----------------------------------------------------------------------------------------------
  // Tables
  // -----------------------------------------------------------------------------------------------

  private def tables(schema: Schema): Document =
    val line = Border(BorderStyle.Single, Length.emu(Length.PerPoint / 2), Color.rgb(0x112233))
    def cell(name: String, header: Boolean, all: FormatProperty*): Vector[EditorNode] =
      TableCellNode(NodeId(name), ids(s"$name-p"), header, format = formats(all*)) +:
        paragraph(s"$name-p", name)
    val body = Vector(
      RootNode(root, ids("t", "u")),
      TableNode(
        NodeId("t"),
        ids("r0", "r1", "r2"),
        header = true,
        Vector(ColumnAlignment.Default, ColumnAlignment.Center, ColumnAlignment.Right),
        formats(
          TableStyle(DefaultTemplate.GridTable4),
          TableStyleOptions(TableLook(firstRow = true, lastRow = true, columnBands = false)),
          TableWidth(TableMeasure.Percent(100.0 / 3)),
          TableAlignment(TableAlign.Center),
          TableIndent(pt(-5)),
          TableBorders(top = Some(line), insideVertical = Some(Border.none)),
          TableCellMargins(CellSpace(pt(0), pt(5), pt(0), pt(5.25))),
          TableLayout(TableLayoutKind.Fixed),
          ColumnWidths(Vector(pt(120), pt(50), pt(33.3)))
        )
      ),
      TableRowNode(
        NodeId("r0"),
        ids("a", "b", "c"),
        formats(RowHeight(pt(30), HeightRule.Exactly), RowKeepTogether(true), RepeatHeaderRow(true))
      ),
      TableRowNode(NodeId("r1"), ids("d", "e", "f"), formats(RowHeight(pt(20)))),
      TableRowNode(NodeId("r2"), ids("g", "h", "i")),
      TableNode(
        NodeId("u"),
        ids("v0"),
        header = false,
        format = formats(TableWidth(TableMeasure.Percent(80)))
      ),
      TableRowNode(NodeId("v0"), ids("w"))
    ) ++ cell("a", true, ColumnSpan(2)) ++ cell("b", true, Covered) ++ cell("c", true) ++
      cell(
        "d",
        false,
        RowSpan(2),
        CellBorders(start = Some(line), bottom = Some(line)),
        CellMargins(CellSpace(pt(1), pt(2), pt(3), pt(4))),
        CellVerticalAlignment(VerticalAlign.Bottom)
      ) ++ cell("e", false, CellShading(Color.rgb(0xeeeeee))) ++ cell("f", false) ++
      cell("g", false, Covered) ++ cell("h", false) ++ cell("i", false) ++ cell("w", false)
    built(schema, body, DefaultTemplate.nodes.collect { case part: HeadPartNode => part })(
      DefaultTemplate.nodes.filterNot(_.isInstanceOf[HeadPartNode])*
    )

  // -----------------------------------------------------------------------------------------------
  // Regions
  // -----------------------------------------------------------------------------------------------

  private def regions(schema: Schema): Document =
    def loose(tops: Seq[String], nodes: Vector[EditorNode]) = Document
      .build(schema, root, RootNode(root, ids(tops*)) +: nodes, None)
      .fold(violations => broken(violations.map(_.render)), identity)
    def region(name: String, kind: RegionKind, tops: String*)(nodes: Vector[EditorNode]) = Region
      .of(RegionKey(name), kind, loose(tops, nodes))
      .fold(error => broken(Some(error.message)), identity)
    val hidden = RegionBlockNode.empty(NodeId("x"), RegionKey("phone"))
    val layout = built(
      schema,
      Vector(
        RootNode(root, ids("h", "a") :+ RegionRestNode.fixedId),
        HeadingNode(NodeId("h"), ids("h-r"), HeadingLevel.H2),
        RegionInlineNode.empty(NodeId("h-r"), RegionKey("title")),
        RegionBlockNode.empty(NodeId("a"), RegionKey("intro")),
        RegionRestNode.empty
      ),
      Vector(HiddenRegionsNode.of(hidden))
    )(hidden)
    Regions
      .compose(
        layout,
        Vector(
          region("title", RegionKind.Inline, "p")(paragraph("p", "Willkommen")),
          region("intro", RegionKind.Block, "p", "q")(
            paragraph("p", "Schön, dass Sie da sind.") ++ paragraph("q", "Sehen Sie sich um.")
          ),
          region("phone", RegionKind.Block, "p")(paragraph("p", "Nur am Telefon")),
          region("more", RegionKind.Block, "part")(
            Vector(PartBlockNode(NodeId("part"), PartPayload.of(offer, "Tee")))
          )
        )
      )
      .fold(error => broken(Some(error.message)), identity)
