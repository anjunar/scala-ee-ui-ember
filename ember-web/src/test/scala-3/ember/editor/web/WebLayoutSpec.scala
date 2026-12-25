package ember.editor.web

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.html.*
import ember.editor.image.{ImageNode, MediaReference, PositivePixels}
import ember.editor.link.{LinkNode, LinkTarget, LinkUrlPolicy}
import ember.editor.richtext.*
import ember.editor.section.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** A document as a web page (W2.2 of the add-ins' plan, 10.1): what the server writes and what the
  * editor shows.
  */
final class WebLayoutSpec extends AnyFlatSpec with Matchers:

  private def styleOf(element: HtmlFragment.Element): Map[String, String] =
    element.presentation.map(declaration => declaration.property.name -> declaration.value).toMap

  private def only(tag: String, document: DocumentRead = document()): HtmlFragment.Element =
    elements(document).filter(_.tag == tag) match
      case Vector(found) => found
      case other         => fail(s"${other.length} x <$tag>")

  private def textIn(fragment: HtmlFragment): String = fragment match
    case HtmlFragment.Text(value)                => value
    case HtmlFragment.Element(_, _, children, _) => children.map(textIn).mkString

  private def shape(node: String, document: DocumentRead, kind: RenderProfile): HtmlShape.Element =
    document.node(NodeId(node)).flatMap(profile.html.shapeIn(_, document, kind)) match
      case Some(element: HtmlShape.Element) => element
      case other                            => fail(s"$node: $other")

  "A band" should "be an element around the blocks of its section, named by its role" in {
    val top = HtmlExport.fragments(document(), profile.html).get.collect {
      case element: HtmlFragment.Element => element
    }
    top.map(_.tag) shouldBe Vector("header", "main", "footer")
    top.map(textIn) shouldBe
      Vector(
        "WillkommenGleich schreiben",
        "EinsZweiDreiDaneben steht ein Kasten.Im Kasten",
        "Impressum"
      )
    // A reader's page has neither the editor's names nor the section breaks.
    html() should not include "data-ember"
    html() should not include " hidden"
  }

  it should "be a plain section without a role, and there is always one" in {
    val plain = document(RootNode(root, ids("a")) +: paragraph("a", "Nur Text"), FormatSet.empty)
    val band  = only("section", plain)
    textIn(band) shouldBe "Nur Text"
    styleOf(band) should contain allOf (
      "display"        -> "flex",
      "flex-direction" -> "column",
      // No wider than the site says, and never closer to the window's edges than it says.
      "padding-left"  -> "max(16px, calc(50% - 480px))",
      "padding-right" -> "max(16px, calc(50% - 480px))"
    )
  }

  it should "look as its setup says" in {
    styleOf(only("header")) should contain allOf (
      "background-color" -> "#102030",
      "background-image" -> "linear-gradient(90deg, #102030, #ffffff)",
      "min-height"       -> "60vh",
      "justify-content"  -> "center",
      "padding-top"      -> "32px",
      "padding-bottom"   -> "48px",
      "position"         -> "relative",
      "isolation"        -> "isolate"
    )
    styleOf(only("main")).get("padding-left") shouldBe Some("max(40px, calc(50% - 480px))")
    styleOf(only("footer")) should contain allOf (
      "padding-left" -> "0",
      "min-height"   -> "80px",
      "position"     -> "sticky",
      "bottom"       -> "0"
    )
  }

  private def behind(picture: BandPicture): HtmlFragment.Element =
    val page = document(
      RootNode(root, ids("a")) +: paragraph("a", "Text"),
      FormatSet.of(BandBackground(picture = Some(picture)), BandPadding(px(32)))
    )
    only("section", page).children.head match
      case element: HtmlFragment.Element => element
      case other                         => fail(s"not a picture: $other")

  it should "have its picture behind everything that stands in it" in {
    val picture = only("header").children.head match
      case element: HtmlFragment.Element => element
      case other                         => fail(s"not a picture: $other")
    styleOf(picture) shouldBe Map(
      "position"            -> "absolute",
      "top"                 -> "0",
      "left"                -> "0%",
      "width"               -> "100%",
      "height"              -> "100%",
      "z-index"             -> "-1",
      "pointer-events"      -> "none",
      "background-image"    -> "url(\"/media/hero.jpg\")",
      "background-position" -> "50% 0%",
      "background-size"     -> "cover",
      "background-repeat"   -> "no-repeat",
      "filter"              -> "brightness(0.6)"
    )
    picture.attributes shouldBe Vector(HtmlAttribute("aria-hidden", "true"))
  }

  it should "have a picture at a side that passes over into the band" in {
    val source  = MediaReference(media("/media/pic.jpg"), None)
    val picture = behind(
      BandPicture(
        source,
        PictureFocus(50, 30),
        area = PictureArea.Beside(PictureSide.End, 58),
        fades = Vector(PictureFade(PictureEdge.Start, 38), PictureFade(PictureEdge.Bottom, 20, 10)),
        description = "Ein Garten"
      )
    )
    styleOf(picture) should contain allOf (
      "right"               -> "0%",
      "width"               -> "58%",
      "background-position" -> "50% 30%",
      "mask-image"          ->
        ("linear-gradient(90deg, rgba(0, 0, 0, 0), #000000 38%), " +
          "linear-gradient(0deg, rgba(0, 0, 0, 0.1), #000000 20%)"),
      "mask-composite" -> "intersect",
      // None of the site's sizes fills it on a fine screen: the largest there is.
      "background-image" -> "url(\"/media/pic-1200.webp\")"
    )
    styleOf(picture).keySet should contain noneOf ("left", "filter")
    picture.attributes shouldBe
      Vector(HtmlAttribute("role", "img"), HtmlAttribute("aria-label", "Ein Garten"))
  }

  it should "begin below a picture across its top" in {
    val picture = BandPicture(
      MediaReference(media("/media/hero.jpg"), None),
      area = PictureArea.Above(px(300))
    )
    styleOf(behind(picture)) should contain allOf ("height" -> "300px", "width" -> "100%")
    val page = document(
      RootNode(root, ids("a")) +: paragraph("a", "Text"),
      FormatSet.of(BandBackground(picture = Some(picture)), BandPadding(px(32)))
    )
    styleOf(only("section", page)).get("padding-top") shouldBe Some("332px")
  }

  it should "shine in colours of its own" in {
    val page = document(
      RootNode(root, ids("a")) +: paragraph("a", "Text"),
      FormatSet.of(
        BandBackground(fill = Some(dark), glows = Vector(BandGlow(light, 12, 85, 0, 60, 70)))
      )
    )
    styleOf(only("section", page)).get("background-image") shouldBe Some(
      "radial-gradient(60% 70% at 85% 0%, rgba(255, 255, 255, 0.12), rgba(255, 255, 255, 0))"
    )
  }

  it should "take nothing from the band before it" in {
    styleOf(only("main")).keySet should contain noneOf (
      "background-color",
      "min-height",
      "justify-content"
    )
  }

  it should "hold its section break in the editor, hidden" in {
    val read     = document()
    val arranged = profile.html.arrange(
      read.root.asInstanceOf[ElementNode],
      read.childrenOf(root),
      read,
      RenderProfile.Editor
    )
    arranged.collect { case HtmlChild.Group(key, shape, held) =>
      (key, shape.tag, held.nodes)
    } shouldBe Vector(
      (WebLayout.FirstBand, "header", ids("h", "cta")),
      ("m1", "main", ids("m1", "grid", "p")),
      ("m2", "footer", ids("m2", "foot"))
    )
    shape("m1", read, RenderProfile.Editor).attributes should contain allOf (
      HtmlAttribute.editor("node", "m1"),
      HtmlAttribute("hidden", "")
    )
  }

  it should "have the name links lead to, once in a page and in no editor" in {
    val prices = BandAnchor("prices")
    val page   = document(
      (RootNode(root, ids("a", "m", "b")) +: paragraph("a", "Erst")) ++
        (SectionNode(
          NodeId("m"),
          FormatSet.of(SectionBreak(SectionStart.Continuous), prices)
        ) +: paragraph("b", "Dann")),
      FormatSet.of(prices)
    )
    val bands = elements(page).filter(_.tag == "section")
    bands.map(_.attributes.filter(_.name == "id")) shouldBe
      Vector(Vector(HtmlAttribute("id", "prices")), Vector.empty)
    profile.html
      .arrange(
        page.root.asInstanceOf[ElementNode],
        page.childrenOf(root),
        page,
        RenderProfile.Editor
      )
      .collect { case HtmlChild.Group(_, shape, _) => shape.attributes.map(_.name) } shouldBe
      Vector(Vector(WebLayout.BandAttribute), Vector(WebLayout.BandAttribute))
    Vector("", "1a", "a b", "ü", "a" * 65).filter(BandAnchor.accepts) shouldBe empty
  }

  "A grid" should "share the width by the columns' widths, without a table" in {
    elements().map(_.tag) should contain noneOf ("table", "tbody", "tr", "td")
    val grid =
      elements().find(styleOf(_).get("display").contains("grid")).getOrElse(fail("no grid"))
    styleOf(grid) should contain allOf (
      "grid-template-columns" -> "minmax(0, 1fr) minmax(0, 2fr) minmax(0, 1fr)",
      "column-gap"            -> "30px",
      "row-gap"               -> "20px",
      "width"                 -> "100%"
    )
    val row = grid.children.collect { case element: HtmlFragment.Element => element }.head
    styleOf(row) shouldBe Map("display" -> "contents")
    val cells = row.children.collect { case element: HtmlFragment.Element => styleOf(element) }
    cells.map(_("grid-column")) shouldBe Vector("1", "2", "3")
    cells.flatMap(_.get("grid-row")).distinct shouldBe Vector("1")
    // Word's margins of a cell are a table's: a grid has its gaps.
    cells.flatMap(_.keySet).filter(_.startsWith("padding")) shouldBe empty
    cells(1) should contain allOf (
      "background-color" -> "#eeeeee",
      "border-radius"    -> "8px",
      "box-shadow"       -> "0 1px 3px rgba(0, 0, 0, 0.18)"
    )
    cells(2).get("justify-content") shouldBe Some("center")
  }

  "A table" should "stay one, its columns as shares and no wider than the page" in {
    val format = FormatSet.of(ColumnWidths(Vector(px(300), px(100))))
    val nodes  = RootNode(root, ids("t")) +:
      (Vector(
        ember.editor.table.TableNode(NodeId("t"), ids("r"), header = false, format = format),
        ember.editor.table.TableRowNode(NodeId("r"), ids("c0", "c1"))
      ) ++ cell("c0", "Links") ++ cell("c1", "Rechts"))
    val read = document(nodes, FormatSet.empty)
    styleOf(only("table", read)).get("width") shouldBe Some("min(100%, 400px)")
    elements(read).filter(_.tag == "td").map(styleOf(_)("width")) shouldBe Vector("75%", "25%")
  }

  "A text box" should "stand in the text where it is anchored, with its own text" in {
    val page = html()
    page.indexOf("Daneben steht") should be < page.indexOf("Im Kasten")
    val box = elements().filter(element => textIn(element) == "Im Kasten").head
    box.tag shouldBe "div"
    styleOf(box) should contain allOf (
      "float"       -> "right",
      "width"       -> "min(100%, 240px)",
      "min-height"  -> "90px",
      "margin-left" -> "16px"
    )
    // HTML's paragraph holds no paragraph.
    elements().filter(_.tag == "p").map(textIn) should contain noneOf (
      "Daneben steht ein Kasten.Im Kasten",
      ""
    )
  }

  "A picture" should "fit its place, come in the sizes the site has, and load when it is needed" in {
    val picture = only("img")
    styleOf(picture) should contain allOf (
      "max-width"     -> "100%",
      "height"        -> "auto",
      "border-radius" -> "12px"
    )
    picture.attributes.map(attribute => attribute.name -> attribute.value) should contain allOf (
      "src"     -> "/media/pic.jpg",
      "loading" -> "lazy",
      "srcset"  -> "/media/pic-400.webp 400w, /media/pic-1200.webp 1200w",
      "sizes"   -> "(max-width: 600px) 100vw, 600px"
    )
    shape("pic", document(), RenderProfile.Editor).attributes
      .map(_.name) should not contain "loading"
  }

  "A link" should "be a button where its paragraph says so" in {
    styleOf(only("a")) should contain allOf (
      "display"          -> "inline-block",
      "background-color" -> "#0055aa",
      "color"            -> "#ffffff",
      "border-radius"    -> "6px",
      "text-decoration"  -> "none"
    )
  }

  private def linked(links: Int, format: FormatProperty*): Vector[HtmlFragment.Element] =
    val names = Vector.tabulate(links)(index => s"l$index")
    val nodes = Vector(
      RootNode(root, ids("a")),
      ParagraphNode(NodeId("a"), ids(names*), FormatSet.of(format*))
    ) ++ names.flatMap(name =>
      Vector(
        LinkNode(
          NodeId(name),
          ids(s"$name-t"),
          LinkTarget(LinkUrlPolicy.default.unsafe(s"/$name"))
        ),
        words(s"$name-t", name, MarkSet.of(StandardMarks.Underline))
      )
    )
    elements(document(nodes, FormatSet.empty)).filter(element => Set("a", "p")(element.tag))

  it should "look another way than the first, with a gap between them" in {
    val all = linked(
      3,
      button.copy(
        frame = Some(light),
        above = px(14),
        beside = px(28),
        gap = px(12),
        others = Some(ButtonLook(None, dark, framed = false))
      )
    )
    val links = all.filter(_.tag == "a").map(styleOf)
    links.map(_.get("margin-right")) shouldBe Vector(Some("12px"), Some("12px"), None)
    links.map(_.get("margin-top")) shouldBe Vector.fill(3)(Some("12px"))
    links.head should contain allOf (
      "padding-top"  -> "14px",
      "padding-left" -> "28px",
      "border-top"   -> "1px solid #ffffff"
    )
    links(1).keySet should contain noneOf ("background-color", "border-top", "padding-left")
    links(1).get("color") shouldBe Some("#102030")
    // The gap above the buttons of the first line is none.
    styleOf(all.find(_.tag == "p").get).get("margin-top") shouldBe Some("-12px")
  }

  it should "be as wide as its paragraph where that says so" in {
    val links = linked(2, button.copy(whole = true, gap = px(8))).filter(_.tag == "a").map(styleOf)
    links.map(_("width")) shouldBe Vector("100%", "100%")
    links.flatMap(_.get("margin-right")) shouldBe empty
  }

  it should "look as the words around it where its paragraph says so" in {
    val link = linked(1, PlainLinks()).filter(_.tag == "a").head
    styleOf(link) shouldBe Map("color" -> "inherit", "text-decoration" -> "none")
    // Nor are its words underlined as a link's are.
    link.children shouldBe Vector(HtmlFragment.Text("l0"))
  }

  "Words" should "be as bold as their paragraph says, and have a line of their own" in {
    val line  = Ornament(OrnamentShape.Line, dark, OrnamentPlace.Below, px(72), px(2), px(16))
    val nodes = RootNode(root, ids("a", "b")) +:
      (heading(
        "a",
        "Titel",
        HeadingLevel.H2,
        FormatSet.of(Alignment(Align.Center), TextWeight(600), line)
      ) ++ paragraph(
        "b",
        "Vorweg",
        FormatSet.of(
          Alignment(Align.Center),
          Decorative(),
          line.copy(place = OrnamentPlace.Before, shape = OrnamentShape.Dot, width = px(6))
        )
      ))
    val read = document(nodes, FormatSet.empty)
    styleOf(only("h2", read)) should contain allOf (
      "font-weight"         -> "600",
      "background-image"    -> "linear-gradient(#102030, #102030)",
      "background-position" -> "50% 100%",
      "background-size"     -> "72px 2px",
      "background-repeat"   -> "no-repeat",
      "padding-bottom"      -> "18px"
    )
    val before = only("p", read)
    before.attributes should contain(HtmlAttribute("aria-hidden", "true"))
    styleOf(before) should contain allOf (
      "width"               -> "fit-content",
      "margin-left"         -> "auto",
      "margin-right"        -> "auto",
      "background-position" -> "0 50%",
      "padding-left"        -> "22px"
    )
    // An author's words are said to them.
    shape("b", read, RenderProfile.Editor).attributes.map(_.name) should not contain "aria-hidden"
  }

  it should "be as text is where they are switched off in a bold paragraph" in {
    val off   = MarkSet.of(MarkOff.of(StandardMarks.Strong), MarkOff.of(StandardMarks.Emphasis))
    val nodes = Vector(
      RootNode(root, ids("a")),
      ParagraphNode(NodeId("a"), ids("a-0", "a-1"), FormatSet.of(TextWeight(600))),
      words("a-0", "Fett, "),
      words("a-1", "und nicht", off)
    )
    val spans = only("p", document(nodes, FormatSet.empty)).children.collect {
      case element: HtmlFragment.Element => element
    }
    spans.map(styleOf) shouldBe Vector(Map("font-weight" -> "400", "font-style" -> "normal"))
  }

  "A cell" should "have a picture from edge to edge, and a sheet that lies under it" in {
    val space = CellMargins(CellSpace(px(20), px(24), px(20), px(24)))
    val nodes = RootNode(root, ids("t")) +:
      (Vector(
        ember.editor.table
          .TableNode(NodeId("t"), ids("r"), header = false, format = FormatSet.of(GridLayout())),
        ember.editor.table.TableRowNode(NodeId("r"), ids("c")),
        ember.editor.table.TableCellNode(
          NodeId("c"),
          ids("top", "text"),
          header = false,
          format = FormatSet.of(
            space,
            Corners(px(16)),
            Shadow(ShadowDepth.Low),
            Backdrop(Vector(BackSheet(dark, px(16), px(12), ground = Some(light))))
          )
        ),
        ParagraphNode(NodeId("top"), ids("pic"), FormatSet.of(Flush())),
        ImageNode(
          NodeId("pic"),
          MediaReference(media("/media/pic.jpg"), None),
          "Ein Bild",
          width = PositivePixels.parse(600),
          height = PositivePixels.parse(400),
          format = FormatSet.of(PictureCut(16, 9, PictureFocus.Top))
        )
      ) ++ paragraph("text", "Text"))
    val read = document(nodes, FormatSet.empty)
    val grid = elements(read).find(styleOf(_).get("display").contains("grid")).get
    val card = elements(read).filter(styleOf(_).contains("border-radius")).head
    styleOf(card) should contain allOf (
      "overflow"   -> "clip",
      "box-shadow" ->
        "16px 12px 0 -1px #ffffff, 16px 12px 0 0 #102030, 0 1px 3px rgba(0, 0, 0, 0.18)"
    )
    textIn(grid) shouldBe "Text"
    styleOf(elements(read).filter(_.tag == "p").head) should contain allOf (
      "margin-top"   -> "-20px",
      "margin-left"  -> "-24px",
      "margin-right" -> "-24px"
    )
    styleOf(only("img", read)) should contain allOf (
      "width"           -> "100%",
      "aspect-ratio"    -> "16 / 9",
      "object-fit"      -> "cover",
      "object-position" -> "50% 0%"
    )
  }

  "A heading that closes" should "hold what follows it up to the next of its level, for a reader" in {
    val nodes = RootNode(root, ids("a", "q1", "a1", "s", "a2", "q2", "a3")) +:
      (paragraph("a", "Fragen") ++
        heading("q1", "Eins?", HeadingLevel.H2, FormatSet.of(Collapsible(open = true))) ++
        paragraph("a1", "Ja.") ++
        heading("s", "Mehr", HeadingLevel.H3, FormatSet.of(Collapsible())) ++
        paragraph("a2", "Dazu.") ++
        heading("q2", "Zwei?", HeadingLevel.H2) ++
        paragraph("a3", "Nein."))
    val read = document(nodes, FormatSet.empty)
    val all  = elements(read).filter(_.tag == "details")
    all.map(textIn) shouldBe Vector("Eins?Ja.MehrDazu.", "MehrDazu.")
    all.map(_.attributes.map(_.name)) shouldBe Vector(Vector("open"), Vector.empty)
    elements(read).filter(_.tag == "summary").map(textIn) shouldBe Vector("Eins?", "Mehr")
    // Every element around blocks has a name of its own, by which a view finds it again.
    def named(children: Vector[HtmlChild]): Vector[String] = children.flatMap {
      case HtmlChild.Group(key, _, held) => key +: named(held)
      case _                             => Vector.empty
    }
    val keys = named(
      profile.html
        .arrange(
          read.root.asInstanceOf[ElementNode],
          read.childrenOf(root),
          read,
          RenderProfile.Content
        )
    )
    keys should have length 7
    keys.distinct shouldBe keys
    // Its lines are those of the question with its answer.
    val ruled = document(
      RootNode(root, ids("q", "a")) +:
        (heading(
          "q",
          "Frage?",
          HeadingLevel.H2,
          FormatSet.of(Collapsible(), BorderBottom(Border(BorderStyle.Single, color = dark)))
        ) ++ paragraph("a", "Antwort.")),
      FormatSet.empty
    )
    styleOf(only("details", ruled)).keySet shouldBe Set("border-bottom")
    styleOf(only("h2", ruled)).keySet should not contain "border-bottom"
    // An author sees all of it, always.
    profile.html
      .arrange(
        read.root.asInstanceOf[ElementNode],
        read.childrenOf(root),
        read,
        RenderProfile.Editor
      )
      .collect { case HtmlChild.Group(_, _, held) => held } shouldBe
      Vector(read.childrenOf(root).map(HtmlChild.Node(_)))
  }

  "Lines" should "be as high in the editor as for a reader" in {
    val nodes = RootNode(root, ids("a")) +:
      paragraph("a", "Text", FormatSet.of(LineSpacing(LineRule.Multiple(360))))
    val read = document(nodes, FormatSet.empty)
    Vector(RenderProfile.Editor, RenderProfile.Content)
      .map(kind => shape("a", read, kind).presentation.map(_.render).filter(_.contains("line-h")))
      .distinct shouldBe Vector(Vector("line-height: 1.5"))
  }

  "Lengths" should "be written in pixels" in {
    html() should not include regex("\\d(pt)\\b")
    html() should include("font-size: ")
  }

  "A block" should "be held narrower where its alignment says" in {
    def block(align: Align) =
      val nodes = RootNode(root, ids("a")) +: paragraph(
        "a",
        "Schmal",
        FormatSet.of(Alignment(align), MaxWidth(px(400)))
      )
      styleOf(only("p", document(nodes, FormatSet.empty)))
    block(Align.Start).get("max-width") shouldBe Some("400px")
    block(Align.Center) should contain allOf (
      "width"        -> "min(100%, 400px)",
      "margin-left"  -> "auto",
      "margin-right" -> "auto"
    )
    block(Align.End) should contain allOf ("margin-left" -> "auto", "margin-right" -> "0")
  }

  "A copy to the clipboard" should "be the document, not its page" in {
    val copied = HtmlExport.render(document(), profile.html.withoutLayout).get
    copied should include("<table")
    copied should not include "<header"
    copied should include("pt")
  }

  "A profile without the addition" should "know nothing of it" in {
    new ember.editor.document.DocumentProfile().html.arranges shouldBe false
  }
