package ember.editor.web

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.html.*
import ember.editor.image.MediaReference
import ember.editor.json.DocumentJson
import ember.editor.richtext.*
import ember.editor.section.SectionNode
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** A page under the theme of its site's design (3.6): another theme, another look, the same page.
  */
final class ThemeSpec extends AnyFlatSpec with Matchers:
  import ThemeSpec.*

  // Everything of the page that has a colour, in the colour of a slot: with a value long out of date.
  private val accent = Color.Rgb(0x010203, Some(ThemeColor("accent1")))
  private val pale   = Color.Rgb(0xeeeeee, Some(ThemeColor("accent1", tint = 0x99)))

  private def coloured(schema: Schema = schema): Document = document(
    Vector(RootNode(root, ids("h", "cta", "box"))) ++
      Vector(
        HeadingNode(
          NodeId("h"),
          ids("h-t"),
          HeadingLevel.H1,
          FormatSet.of(BorderBottom(Border(BorderStyle.Single, color = accent)), Shading(pale))
        ),
        words("h-t", "Farbe", MarkSet.of(TextColor(accent), Highlight(accent)))
      ) ++ paragraph("cta", "Mehr") ++ paragraph("box", "Text"),
    FormatSet.of(BandBackground(fill = Some(accent), gradient = Some(BandGradient(accent, light)))),
    schema
  )

  private def themed(
      document: Document,
      theme: ThemeNode,
      look: StyleFormat = StyleFormat.empty
  ): Document =
    Document
      .build(
        document.schema,
        document.rootId,
        document.nodes.toVector
          .map {
            case head: HeadNode        => head.copy(children = head.children :+ theme.id)
            case sheet: StyleSheetNode => sheet.copy(defaults = sheet.defaults.overlaid(look))
            case node                  => node
          } :+ theme,
        document.headId
      )
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)

  "A page" should "show the colours of its theme, and without one those beside the slots" in {
    val plain = html(coloured())
    plain should include("#010203")
    val shown = html(themed(coloured(), theme))
    shown should not include "#010203"
    shown should include("color: #af491f")
    shown should include("background-color: #af491f")
    shown should include("linear-gradient(180deg, #af491f, #ffffff)")
    shown should include regex "border-bottom: [^;]+ solid #af491f"
    // A tint is a colour of its own.
    shown should include("#eeeeee")
  }

  it should "be as wide as its theme says" in {
    val band = elements(themed(coloured(), theme)).find(_.tag == "section").get
    band.presentation.map(_.render) should contain(
      // In a window narrower than the design is made for the space beside it is smaller by as much.
      "padding-left: max(min(20px, 1.56cqi), calc(50% - 400px))"
    )
  }

  it should "have large letters that fit into a narrower window" in {
    def sizes(size: Int) =
      val nodes = RootNode(root, ids("a")) +:
        Vector(
          ParagraphNode(NodeId("a"), ids("a-t")),
          words("a-t", "Text", MarkSet.of(FontSize(px(size))))
        )
      "font-size: [^;\"]+".r.findAllIn(html(themed(document(nodes), theme))).toVector
    sizes(64) should contain("font-size: clamp(28px, 5cqi, 64px)")
    sizes(20) should contain("font-size: 20px")
  }

  it should "set large letters as close in a narrower window" in {
    def spaces(size: Int) =
      val marks = MarkSet.of(FontSize(px(size)), CharacterSpacing(px(-3)))
      val nodes = RootNode(root, ids("a")) +:
        Vector(ParagraphNode(NodeId("a"), ids("a-t")), words("a-t", "Text", marks))
      "letter-spacing: [^;\"]+".r.findAllIn(html(themed(document(nodes), theme))).toVector
    spaces(64) should contain("letter-spacing: -0.047em")
    spaces(20) should contain("letter-spacing: -3px")
  }

  it should "tell two of its colours apart that are the same for now" in {
    def slot(name: String) = TextColor(Color.Rgb(0x808080, Some(ThemeColor(name))))
    val look               = StyleFormat(marks = MarkSet.of(slot("text1")))
    val nodes              = RootNode(root, ids("a")) +:
      Vector(
        ParagraphNode(NodeId("a"), ids("a-t", "a-u")),
        words("a-t", "One", MarkSet.empty),
        words("a-u", "two", MarkSet.of(slot("accent1")))
      )
    val shown = html(themed(document(nodes), theme, look))
    shown should include regex "color: #af491f[^>]*>(<[^>]+>)*two"
  }

  // A light band, one of the theme's dark ones, and a dark one with a background of its own.
  private def banded(schema: Schema = schema): Document =
    val ink                = TextColor(Color.Rgb(0, Some(ThemeColor("text1"))))
    def said(name: String) =
      Vector(ParagraphNode(NodeId(name), ids(s"$name-t")), words(s"$name-t", name, MarkSet.of(ink)))
    val picture = BandPicture(MediaReference(media("/media/hero.jpg"), None))
    val plain   = document(
      Vector(RootNode(root, ids("hell", "m1", "dunkel", "m2", "bild"))) ++ said("hell") ++
        Vector(SectionNode(NodeId("m1"), FormatSet.of(StyledBand("dark")))) ++ said("dunkel") ++
        Vector(
          SectionNode(
            NodeId("m2"),
            FormatSet.of(StyledBand("dark"), BandBackground(picture = Some(picture)))
          )
        ) ++ said("bild"),
      FormatSet.empty,
      schema
    )
    themed(plain, theme)

  "A band of a style" should "look as the style says, with its colours in it" in {
    val bands = elements(banded()).filter(_.tag == "section")
    bands.map(_.presentation.map(_.render).filter(_.startsWith("background-color"))) shouldBe
      Vector(Vector.empty, Vector("background-color: #112233"), Vector("background-color: #112233"))
    bands(1).presentation.map(_.render) should contain allOf (
      "padding-top: 80px",
      "color: #fefefe",
      "--ember-text1: #fefefe",
      "--ember-background1: #112233"
    )
    val page = html(banded())
    page should include("color: #20201e\">hell")
    page should include("color: #fefefe\">dunkel")
    page should include("color: #fefefe\">bild")
    // The picture of its own stands on the colour of the style.
    page should include("/media/hero.jpg")
  }

  it should "name its style for a style sheet" in {
    val read = banded()
    Vector(RenderProfile.Editor, RenderProfile.Content).foreach { kind =>
      profile.html
        .arrange(read.root.asInstanceOf[ElementNode], read.childrenOf(root), read, kind)
        .collect { case HtmlChild.Group(_, shape, _) =>
          shape.attributes.filter(_.name == WebLayout.StyleAttribute).map(_.value)
        } shouldBe Vector(Vector.empty, Vector("dark"), Vector("dark"))
    }
  }

  it should "be drawn again with all that stands in it when its style changes" in {
    val page = session(
      RootNode(root, ids("a", "m", "b")) +:
        (paragraph("a", "Erst") ++
          Vector(SectionNode(NodeId("m"), FormatSet.of(BandRole(BandPart.Main)))) ++
          paragraph("b", "Dann")),
      FormatSet.empty
    )
    exec(page, ThemeExtension.SetTheme, theme)
    val commits = Vector.newBuilder[Commit]
    page.onCommit(commits += _): Unit
    caret(page, "b-t")
    page
      .update(
        _.replace(NodeId("m"), SectionNode(NodeId("m"), FormatSet.of(StyledBand("dark")))): Unit
      )
      .fold(error => fail(error.render), _ => ())
    val touched = commits.result().last.invalidated
    touched should contain allOf (NodeId("b"), NodeId("b-t"))
    touched should contain noneOf (NodeId("a"), NodeId("a-t"))
  }

  "A style of bands" should "say what a band does, and no name" in {
    an[EditorContractViolation] should be thrownBy
      BandStyle("dark", "Dunkel", setup = FormatSet.of(BandAnchor("oben")))
    an[EditorContractViolation] should be thrownBy
      BandStyle("dark", "Dunkel", setup = FormatSet.of(PageWidth(px(1), px(1))))
    an[EditorContractViolation] should be thrownBy
      BandStyle("dark", "Dunkel", colors = Vector(ThemeSlot("plum", 1)))
    an[EditorContractViolation] should be thrownBy BandStyle("so nicht", "Dunkel")
  }

  "A theme" should "be given to a document by a program, and taken from it" in {
    def put(theme: Option[ThemeNode], to: Document) = ThemeNode
      .put(to, theme)
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)
    val plain = coloured()
    val first = put(Some(theme), plain)
    ThemeNode.of(first) shouldBe Some(theme)
    val other = put(Some(theme.copy(colors = Vector.empty)), first)
    ThemeNode.in(other).colors shouldBe empty
    put(None, other).nodes.toSet shouldBe plain.nodes.toSet
  }

  it should "be kept in JSON" in {
    val before = themed(coloured(), theme)
    val json   = DocumentJson
      .encodeToString(before, profile.json)
      .fold(error => fail(error.toString), identity)
    val back = DocumentJson
      .decodeString(json, schema, profile.json)
      .fold(error => fail(error.toString), identity)
    back.diagnostics shouldBe empty
    ThemeNode.of(back.document) shouldBe Some(theme)
    val evil = json.replace("\"#af491f\"", "\"url(evil)\"")
    evil should not be json
    DocumentJson.decodeString(evil, schema, profile.json).isLeft shouldBe true
  }

  it should "be set by a command, and have everything drawn again when it changes" in {
    val page = session(
      paragraph("p", "Text").prepended(RootNode(root, ids("p")))
    )
    val commits = Vector.newBuilder[Commit]
    page.onCommit(commits += _): Unit
    exec(page, ThemeExtension.SetTheme, theme)
    exec(page, ThemeExtension.SetTheme, theme)
    val commit = commits.result().head
    commit.invalidated should contain allOf (root, NodeId("p"), NodeId("p-t"))
    commits.result().tail.flatMap(_.invalidated) shouldBe empty
    ThemeNode.of(page.document) shouldBe Some(theme)
  }

object ThemeSpec:

  val theme: ThemeNode = ThemeNode(
    colors = Vector(ThemeSlot("text1", 0x20201e), ThemeSlot("accent1", 0xaf491f)),
    fonts = Vector(FontName("Inter"), FontName("Libre Baskerville")),
    setup = FormatSet.of(
      PageWidth(px(800), px(20), Some(px(1280))),
      BandStyles(
        Vector(
          BandStyle(
            "dark",
            "Dunkel",
            Vector(ThemeSlot("text1", 0xfefefe), ThemeSlot("background1", 0x112233)),
            FormatSet.of(
              BandBackground(fill = Some(Color.Rgb(0, Some(ThemeColor("background1"))))),
              BandPadding(px(80), px(80))
            )
          ),
          BandStyle("plain", "Schlicht")
        )
      )
    )
  )
