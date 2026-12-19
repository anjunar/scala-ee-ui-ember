package ember.editor.web

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.html.*
import ember.editor.json.DocumentJson
import ember.editor.richtext.*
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

  private def themed(document: Document, theme: ThemeNode): Document =
    Document
      .build(
        document.schema,
        document.rootId,
        document.nodes.toVector
          .map {
            case head: HeadNode => head.copy(children = head.children :+ theme.id)
            case node           => node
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
      "padding-left: max(20px, calc(50% - 400px))"
    )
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
    setup = FormatSet.of(PageWidth(px(800), px(20)))
  )
