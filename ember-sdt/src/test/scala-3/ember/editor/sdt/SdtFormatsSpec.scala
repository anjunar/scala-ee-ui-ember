package ember.editor.sdt

import ember.editor.core.*
import ember.editor.html.*
import ember.editor.json.*
import ember.editor.richtext.{HeadingLevel, HeadingNode}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The JSON of layouts and content, and the HTML of a page. */
final class SdtFormatsSpec extends AnyFlatSpec with Matchers:

  import Pages.*

  private def written(document: Document): String = DocumentJson
    .encodeToString(document, profile.json)
    .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private def read(source: String): Document = DocumentJson
    .decodeString(source, schema, profile.json)
    .fold(errors => fail(errors.map(_.render).mkString("; ")), _.document)

  private def contentJson(regions: Vector[Region]): String = SdtJson
    .encodeToString(regions, profile.json)
    .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  "The JSON" should "keep layouts, pages and content as they are" in {
    (1 to 100).foreach { seed =>
      val made = new PageGenerator(seed)
      withClue(s"seed $seed: ") {
        read(written(made.layout)) shouldBe made.layout
        val page = right(Regions.compose(made.layout, made.content))
        read(written(page)) shouldBe page
        SdtJson.decodeString(contentJson(made.content), schema, profile.json) shouldBe
          Right(RegionsResult(made.content, Vector.empty))
      }
    }
  }

  it should "write a region with its key, its kind and a document of its own" in {
    contentJson(Vector(line("title", "Hi"))) shouldBe
      """{"format":"ember-regions","formatVersion":1,"regions":[{"key":"title","kind":"inline",""" +
      """"content":{"format":"ember-document","formatVersion":1,"schemaVersion":1,"root":"root",""" +
      """"nodes":[{"id":"root","type":"ember.core.root/1","codecVersion":1,"children":["line"]},""" +
      """{"id":"line","type":"ember.rich-text.paragraph/1","codecVersion":1,"children":["p-t"]},""" +
      """{"id":"p-t","type":"ember.core.text/1","codecVersion":1,"text":"Hi"}]}}]}"""
    written(
      layout(
        Vector(
          Vector(RegionBlockNode.empty(NodeId("a"), keyed("hero"))),
          Vector(RegionRestNode.empty)
        )
      )
    ) should include(
      """{"id":"a","type":"ember.sdt.block/1","codecVersion":1,"key":"hero","children":[]}"""
    )
  }

  it should "keep what a draft remembers of joined and deleted regions" in {
    val page = new PageEditor(
      plain,
      Vector("a", "b", "c", "d").map(name => block(name, paragraph(s"p-$name", name)))
    )
    page.caretIn("a")
    page.run(RegionCommands.Join) shouldBe CommandResult.Handled
    page.run(RegionCommands.Delete, keyed("c")) shouldBe CommandResult.Handled
    val draft = page.page
    val json  = DocumentJson
      .encodeToString(draft, page.json)
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)
    json should include(""""joined":[["b","a"]],"deleted":["c"]""")
    val back = DocumentJson
      .decodeString(json, draft.schema, page.json)
      .fold(errors => fail(errors.map(_.render).mkString("; ")), _.document)
    ComposedNode.of(back) shouldBe ComposedNode.of(draft)
    Regions.changes(back) shouldBe Regions.changes(draft)
  }

  it should "refuse what is not the content of a page, and say where" in {
    def refused(source: String): String =
      SdtJson
        .decodeString(source, schema, profile.json)
        .fold(_.map(_.render).mkString("; "), _ => "")
    refused("[]") should include("object")
    refused("""{"format":"ember-document","formatVersion":1,"regions":[]}""") should
      include("ember-document")
    refused("""{"format":"ember-regions","formatVersion":2,"regions":[]}""") should include("2")
    val good = contentJson(Vector(line("title", "Hi")))
    refused(good) shouldBe ""
    refused(good.replace("\"title\"", "\"A title\"")) should include("A title")
    refused(good.replace("\"inline\"", "\"both\"")) should include("both")
    refused(good.replace("\"ember.core.text/1\"", "\"x/1\"")) should include("x/1")
    val entry = good.drop(good.indexOf('[') + 1).dropRight(2)
    refused(good.replace(entry, s"$entry,$entry")) should include("twice")
  }

  "The HTML" should "have the regions' elements, and their keys only for an editor" in {
    val placed = layout(
      Vector(
        Vector(
          HeadingNode(NodeId("h"), Vector(NodeId("t")), HeadingLevel.H1),
          RegionInlineNode.empty(NodeId("t"), keyed("title"))
        ),
        Vector(RegionRestNode.empty)
      )
    )
    val page = right(
      Regions.display(placed, Vector(line("title", "Hi"), block("text", paragraph("p", "There"))))
    )
    HtmlExport.render(page, profile.html).get.replaceAll(" style=\"[^\"]*\"", "") shouldBe
      "<h1><span>Hi</span></h1><div><div><p>There</p></div></div>"
    SdtHtml.inline.shapeOf(
      RegionInlineNode.empty(NodeId("t"), keyed("title")),
      RenderProfile.Editor
    ) shouldBe HtmlShape.Element(
      "span",
      Vector(HtmlAttribute.editor("node", "t"), HtmlAttribute("data-ember-region", "title"))
    )
  }
