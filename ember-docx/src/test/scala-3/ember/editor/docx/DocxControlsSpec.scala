package ember.editor.docx

import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.json.{JsonText, JsonValue}
import ember.editor.link.{LinkNode, LinkTarget, LinkUrlPolicy}
import ember.editor.list.{ListItemNode, ListKind, ListNode}
import ember.editor.richtext.*
import ember.editor.sdt.*
import ember.editor.note.{NoteKind, NoteNode}
import ember.editor.section.{SectionNode, TextBoxNode}
import ember.editor.table.{ColumnAlignment, TableCellNode, TableNode, TableRowNode}
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.concurrent.Future

/** Regions of a layout and parts of add-ins as Word's content controls, and back. */
final class DocxControlsSpec extends AsyncFlatSpec with Matchers:

  implicit override def executionContext: scala.concurrent.ExecutionContext =
    TestPlatform.executionContext

  import DocxControlsSpec.*

  private def right[E, A](value: Either[E, A]): A = value.fold(e => fail(e.toString), identity)

  // The page has the styles of every new document, the headings' among them.
  private val styles: Vector[EditorNode] =
    val empty = right(
      DocxRoundTripSpec.profile.emptyDocument(schema, NodeIdGenerator.sequential("s"))
    )
    empty.headId.toVector.flatMap(empty.subtreeOf).drop(1).flatMap(empty.node)

  private def page(body: Vector[NodeId], nodes: EditorNode*): Document =
    val all  = styles ++ nodes
    val head = all.collect { case part: HeadPartNode => part.id }
    right(
      Document.build(
        schema,
        NodeId("root"),
        Vector(RootNode(NodeId("root"), body), HeadNode(NodeId("head"), head)) ++ all,
        Some(NodeId("head"))
      )
    )

  private def ids(names: String*): Vector[NodeId] = names.toVector.map(NodeId(_))
  private def paragraph(id: String, children: String*): ParagraphNode =
    ParagraphNode(NodeId(id), ids(children*))
  private def text(id: String, words: String): TextNode = TextNode(NodeId(id), words)

  private def write(document: Document): Future[DocxExported] =
    DocxExport.write(document, DocxMediaStore.inMemory()).map(right)

  private def read(bytes: Array[Byte], in: Schema = schema): Future[DocxImported] =
    DocxImport
      .read(bytes, in, DocxMediaStore.inMemory(), NodeIdGenerator.sequential("n"))
      .map(right)

  private def there(document: Document): Future[(DocxExported, DocxImported)] =
    for
      written <- write(document)
      back    <- read(written.bytes)
    yield (written, back)

  /** What stands in the body, without the names of the nodes. */
  private def outline(document: Document, id: NodeId): String =
    val node  = document.node(id).get
    val inner = document.childrenOf(id).map(outline(document, _)).mkString("(", " ", ")")
    node match
      case text: TextNode           => s"'${text.text}'"
      case region: RegionBlockNode  => s"region:${region.key.value}$inner"
      case region: RegionInlineNode => s"line:${region.key.value}$inner"
      case _: RegionRestNode        => s"rest$inner"
      case part: PartNode           => s"part:${part.payload.key}"
      case _: SectionNode           => "section"
      case _: ElementNode           => node.getClass.getSimpleName.stripSuffix("Node") + inner
      case _                        => node.getClass.getSimpleName.stripSuffix("Node")

  private def body(document: Document): Vector[String] =
    document.childrenOf(document.rootId).map(outline(document, _))

  private val products = PartPayload(
    PartKey(AddInId("shop"), "products"),
    2,
    JsonValue.obj("category" -> JsonValue.Str("a \"b\" & <c> ü 🙂"), "count" -> JsonValue.num(3)),
    "Products of the shop"
  )
  private val price =
    PartPayload(
      PartKey(AddInId("shop"), "price"),
      1,
      JsonValue.obj("id" -> JsonValue.num(7)),
      "42 EUR"
    )

  behavior of "a region in DOCX"

  it should "be a content control with its key, and a region again" in {
    val document = page(
      ids("h", "intro", "t", "ember.sdt.rest"),
      HeadingNode(NodeId("h"), ids("title"), HeadingLevel.H1),
      RegionInlineNode(NodeId("title"), RegionKey("title"), ids("tt", "tb")),
      text("tt", "The "),
      TextNode(NodeId("tb"), "title", MarkSet.of(StandardMarks.Strong)),
      RegionBlockNode(NodeId("intro"), RegionKey("intro"), ids("i1", "list", "i2")),
      paragraph("i1", "i1t"),
      text("i1t", "First"),
      ListNode(NodeId("list"), ids("li"), ListKind.Ordered),
      ListItemNode(NodeId("li"), ids("lp")),
      paragraph("lp", "lt"),
      text("lt", "One"),
      ParagraphNode(NodeId("i2"), ids("i2t"), FormatSet.of(Alignment(Align.Center))),
      text("i2t", "Last"),
      TableNode(NodeId("t"), ids("r"), header = false, Vector.fill(2)(ColumnAlignment.Default)),
      TableRowNode(NodeId("r"), ids("c1", "c2")),
      TableCellNode(NodeId("c1"), ids("left")),
      TableCellNode(NodeId("c2"), ids("c2p")),
      paragraph("c2p", "c2t"),
      text("c2t", "Right"),
      RegionBlockNode(NodeId("left"), RegionKey("left.side"), ids("l1")),
      paragraph("l1", "l1t"),
      text("l1t", "Left"),
      RegionRestNode(RegionRestNode.fixedId, ids("more", "line")),
      RegionBlockNode(NodeId("more"), RegionKey("more"), ids("m1")),
      paragraph("m1", "m1t"),
      text("m1t", "More"),
      paragraph("line", "button"),
      RegionInlineNode(NodeId("button"), RegionKey("button"), ids("bt")),
      text("bt", "Go")
    )
    for
      (written, back) <- there(document)
      xml             <- DocxRoundTripSpec.part(written.bytes, "/word/document.xml")
      again           <- write(back.document)
      xmlAgain        <- DocxRoundTripSpec.part(again.bytes, "/word/document.xml")
    yield
      xml should include("""<w:tag w:val="left.side"/>""")
      xml should include("""<w:tag w:val="ember:rest"/>""")
      written.losses shouldBe empty
      back.losses shouldBe empty
      body(back.document) shouldBe body(document)
      body(back.document)(1) shouldBe
        "region:intro(Paragraph('First') List(ListItem(Paragraph('One'))) Paragraph('Last'))"
      xmlAgain shouldBe xml
  }

  it should "keep its content and its layout" in {
    val document = page(
      ids("intro", "ember.sdt.rest"),
      RegionBlockNode(NodeId("intro"), RegionKey("intro"), ids("p", "q")),
      paragraph("p", "pt"),
      text("pt", "First"),
      paragraph("q", "qt"),
      text("qt", "Second"),
      RegionRestNode(RegionRestNode.fixedId, ids("more")),
      RegionBlockNode(NodeId("more"), RegionKey("more"), ids("m")),
      paragraph("m", "mt"),
      text("mt", "More")
    )
    there(document).map { (_, back) =>
      val (layout, content)          = right(Regions.split(back.document))
      val (layoutBefore, textBefore) = right(Regions.split(document))
      body(layout) shouldBe body(layoutBefore)
      content.map(_.key) shouldBe textBefore.map(_.key)
      content.map(found => body(found.content)) shouldBe
        textBefore.map(found => body(found.content))
    }
  }

  it should "ask for text where it has none, and have none when it comes back" in {
    val document = page(
      ids("h", "intro", "ember.sdt.rest"),
      HeadingNode(NodeId("h"), ids("title"), HeadingLevel.H1),
      RegionInlineNode.empty(NodeId("title"), RegionKey("title")),
      RegionBlockNode.empty(NodeId("intro"), RegionKey("intro")),
      RegionRestNode.empty
    )
    for
      (written, back) <- there(document)
      xml             <- DocxRoundTripSpec.part(written.bytes, "/word/document.xml")
    yield
      xml should include("<w:showingPlcHdr/>")
      body(back.document) shouldBe body(document)
  }

  it should "stand twice where the layout shows it twice" in {
    val document = page(
      ids("a", "b", "ember.sdt.rest"),
      RegionBlockNode(NodeId("a"), RegionKey("teaser"), ids("p")),
      paragraph("p", "pt"),
      text("pt", "Look"),
      RegionBlockNode(NodeId("b"), RegionKey("teaser"), ids("q")),
      paragraph("q", "qt"),
      text("qt", "Look"),
      RegionRestNode.empty
    )
    there(document).map((_, back) => body(back.document) shouldBe body(document))
  }

  it should "leave the end of a section behind it to the layout" in {
    val document = page(
      ids("a", "s", "b", "ember.sdt.rest"),
      RegionBlockNode(NodeId("a"), RegionKey("hero"), ids("p")),
      paragraph("p", "pt"),
      text("pt", "Hero"),
      SectionNode(NodeId("s")),
      RegionBlockNode(NodeId("b"), RegionKey("text"), ids("q")),
      paragraph("q", "qt"),
      text("qt", "Text"),
      RegionRestNode.empty
    )
    for
      (written, back) <- there(document)
      xml             <- DocxRoundTripSpec.part(written.bytes, "/word/document.xml")
    yield
      // Word ends a section with a paragraph: the export adds one that takes no room.
      xml should include("<w:rPr><w:vanish/></w:rPr><w:sectPr>")
      body(back.document) shouldBe body(document)
  }

  it should "be reported where the layout hides it" in {
    val document = page(
      ids("ember.sdt.rest"),
      RegionRestNode.empty,
      HiddenRegionsNode(HiddenRegionsNode.fixedId, ids("a")),
      RegionBlockNode(NodeId("a"), RegionKey("hero"), ids("p")),
      // What a region may hold it holds in hiding too.
      paragraph("p", "pt", "note", "box"),
      text("pt", "Hero"),
      NoteNode(NodeId("note"), NoteKind.Footnote, ids("np"), MarkSet.empty),
      paragraph("np", "nt"),
      text("nt", "Note"),
      TextBoxNode(NodeId("box"), Length.points(90), Length.points(30), ids("bp"), FormatSet.empty),
      paragraph("bp", "bt"),
      text("bt", "Box")
    )
    for
      (written, _) <- there(document)
      xml          <- DocxRoundTripSpec.part(written.bytes, "/word/document.xml")
    yield
      xml should not include "Hero"
      written.losses shouldBe
        Vector(DocxLoss(DocxLossKind.DroppedContent, "a region the layout hides"))
  }

  it should "come of any control for text with a tag" in {
    val file =
      """<w:p><w:r><w:t xml:space="preserve">Dear </w:t></w:r><w:sdt><w:sdtPr><w:alias w:val="Name"/>""" +
        """<w:tag w:val="name"/><w:id w:val="5"/><w:text/></w:sdtPr><w:sdtContent><w:r><w:t>Ada</w:t>""" +
        """</w:r></w:sdtContent></w:sdt></w:p>""" +
        """<w:sdt><w:sdtPr><w:tag w:val="letter"/></w:sdtPr><w:sdtContent><w:p><w:r><w:t>One</w:t></w:r></w:p>""" +
        """<w:sdt><w:sdtPr><w:tag w:val="inner"/></w:sdtPr><w:sdtContent><w:p><w:r><w:t>Two</w:t></w:r></w:p>""" +
        """</w:sdtContent></w:sdt></w:sdtContent></w:sdt>""" +
        """<w:sdt><w:sdtPr><w:tag w:val="day"/><w:date/></w:sdtPr><w:sdtContent><w:p><w:r><w:t>Today</w:t>""" +
        """</w:r></w:p></w:sdtContent></w:sdt>""" +
        """<w:sdt><w:sdtPr><w:tag w:val="No Key"/></w:sdtPr><w:sdtContent><w:p><w:r><w:t>Else</w:t></w:r></w:p>""" +
        """</w:sdtContent></w:sdt>"""
    val bytes = DocxRoundTripSpec.docx(file)
    for
      back  <- read(bytes)
      plain <- read(bytes, DocxRoundTripSpec.schema)
      again <- write(back.document)
      xml   <- DocxRoundTripSpec.part(again.bytes, "/word/document.xml")
    yield
      // A region holds none; a date and a tag that is no key stay what the file says.
      body(back.document) shouldBe Vector(
        "Paragraph('Dear ' line:name('Ada'))",
        "region:letter(Paragraph('One') Paragraph('Two'))",
        "Paragraph('Today')",
        "Paragraph('Else')"
      )
      xml should include("<w:date/>")
      xml should include("""<w:tag w:val="No Key"/>""")
      xml should include("""<w:tag w:val="inner"/>""")
      body(plain.document) shouldBe Vector(
        "Paragraph('Dear ' 'Ada')",
        "Paragraph('One')",
        "Paragraph('Two')",
        "Paragraph('Today')",
        "Paragraph('Else')"
      )
  }

  it should "hold a link and stand in one, but not let a link into a link" in {
    val target   = LinkTarget(right(LinkUrlPolicy.default.parse("https://example.org/a")))
    val document = page(
      ids("p", "q", "ember.sdt.rest"),
      paragraph("p", "label"),
      RegionInlineNode(NodeId("label"), RegionKey("label"), ids("l1")),
      LinkNode(NodeId("l1"), ids("lt"), target),
      text("lt", "Here"),
      paragraph("q", "l2"),
      LinkNode(NodeId("l2"), ids("button"), target),
      RegionInlineNode(NodeId("button"), RegionKey("button"), ids("bt")),
      text("bt", "Buy"),
      RegionRestNode.empty
    )
    val nested =
      """<w:p><w:r><w:fldChar w:fldCharType="begin"/></w:r><w:r><w:instrText>HYPERLINK "https://example.org/b"""" +
        """</w:instrText></w:r><w:r><w:fldChar w:fldCharType="separate"/></w:r><w:sdt><w:sdtPr><w:tag w:val="a"/>""" +
        """</w:sdtPr><w:sdtContent><w:hyperlink w:anchor="x"><w:r><w:t>In</w:t></w:r></w:hyperlink></w:sdtContent>""" +
        """</w:sdt><w:r><w:fldChar w:fldCharType="end"/></w:r></w:p>"""
    for
      (_, back) <- there(document)
      inside    <- read(DocxRoundTripSpec.docx(nested))
    yield
      body(back.document) shouldBe body(document)
      body(inside.document).mkString should include("line:a(Link('In'))")
  }

  behavior of "a part of an add-in in DOCX"

  it should "be a locked control with its words, and the part again" in {
    val document = page(
      ids("a", "p", "b", "intro", "ember.sdt.rest"),
      PartBlockNode(NodeId("a"), products, FormatSet.of(Alignment(Align.Center))),
      paragraph("p", "pt", "pi"),
      text("pt", "Only "),
      PartInlineNode(NodeId("pi"), price, MarkSet.of(StandardMarks.Strong)),
      PartBlockNode(NodeId("b"), products),
      RegionBlockNode(NodeId("intro"), RegionKey("intro"), ids("c")),
      PartBlockNode(NodeId("c"), price),
      RegionRestNode.empty
    )
    for
      (written, back) <- there(document)
      xml             <- DocxRoundTripSpec.part(written.bytes, "/word/document.xml")
      settings        <- DocxRoundTripSpec.part(written.bytes, "/word/settings.xml")
      again           <- write(back.document)
      xmlAgain        <- DocxRoundTripSpec.part(again.bytes, "/word/document.xml")
      settingsAgain   <- DocxRoundTripSpec.part(again.bytes, "/word/settings.xml")
    yield
      xml should include("Products of the shop")
      xml should include("""<w:lock w:val="contentLocked"/>""")
      // Parts with the same settings share them.
      "<w:docVar ".r.findAllIn(settings).length shouldBe 2
      written.losses shouldBe empty
      back.losses shouldBe empty
      body(back.document) shouldBe body(document)
      PartNode.all(back.document).map(_.payload) shouldBe Vector(products, price, products, price)
      val parts = PartNode.all(back.document)
      parts.collect { case part: PartBlockNode => part.format } shouldBe
        Vector(FormatSet.of(Alignment(Align.Center)), FormatSet.empty, FormatSet.empty)
      parts.collect { case part: PartInlineNode => part.marks } shouldBe Vector(
        MarkSet.of(StandardMarks.Strong)
      )
      // What stands in the document is not in the settings Ember keeps of the file as well.
      back.document.nodes.collect {
        case part: PreservedPartNode if part.contentType == Wml.SettingsType => part.content
      }.mkString should not include "docVar"
      xmlAgain shouldBe xml
      settingsAgain shouldBe settings
  }

  it should "come back as its words where its settings are gone, and say so" in {
    for
      gone   <- read(withVariables(""))
      broken <- read(withVariables(variable("ember.part.1", "{}")))
      there  <- read(
        withVariables(variable("ember.part.1", JsonText.render(AddInJson.payload(price))))
      )
    yield
      body(gone.document) shouldBe Vector("Paragraph('42 EUR')")
      gone.losses shouldBe empty
      body(broken.document) shouldBe Vector("Paragraph('42 EUR')")
      broken.losses.map(_.kind) shouldBe Vector(DocxLossKind.BrokenReference)
      body(there.document) shouldBe Vector("part:shop.price")
  }

  it should "be its words where its settings are more than Word takes" in {
    val large = PartPayload(
      PartKey(AddInId("shop"), "products"),
      1,
      JsonValue.obj("text" -> JsonValue.Str("x" * 70_000)),
      "Products"
    )
    there(page(ids("a"), PartBlockNode(NodeId("a"), large))).map { (written, back) =>
      written.losses.map(_.kind) shouldBe Vector(DocxLossKind.DroppedContent)
      body(back.document) shouldBe Vector("Paragraph('Products')")
    }
  }

  it should "leave the variables of the file alone" in {
    val file = withVariables(
      variable("mine", "1") +
        variable("ember.part.1", JsonText.render(AddInJson.payload(price)))
    )
    for
      back  <- read(file)
      again <- write(back.document)
      after <- DocxRoundTripSpec.part(again.bytes, "/word/settings.xml")
    yield
      after should include(variable("mine", "1"))
      "ember.part.1".r.findAllIn(after).length shouldBe 1
  }

  private def variable(name: String, value: String): String =
    s"""<w:docVar w:name="$name" w:val="${value.replace("\"", "&quot;")}"/>"""

  /** A file with the part number one and these variables in its settings. */
  private def withVariables(variables: String): Array[Byte] =
    val office = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"
    DocxRoundTripSpec.docx(
      """<w:sdt><w:sdtPr><w:tag w:val="ember:part:1"/></w:sdtPr><w:sdtContent><w:p><w:r><w:t>42 EUR</w:t></w:r>""" +
        """</w:p></w:sdtContent></w:sdt>""",
      packageParts = Seq(
        (
          "word/settings.xml",
          s"""<w:settings xmlns:w="${Wml.W}"><w:docVars>$variables</w:docVars></w:settings>""",
          Wml.SettingsType,
          "urn:test:settings"
        )
      ),
      relationships = s"""<Relationship Id="rId9" Type="$office/settings" Target="settings.xml"/>"""
    )

object DocxControlsSpec:

  val schema: Schema =
    val generator = NodeIdGenerator.sequential("n")
    ExtensionResolver
      .resolve(
        DocxRoundTripSpec.profile.extensions(generator) ++
          Vector(SdtExtension(), AddInExtension(AddInRegistry.empty, generator))
      )
      .fold(
        errors => throw new IllegalStateException(errors.map(_.render).mkString("; ")),
        _.schema
      )
