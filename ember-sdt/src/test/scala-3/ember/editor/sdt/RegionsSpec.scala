package ember.editor.sdt

import ember.editor.core.*
import ember.editor.field.*
import ember.editor.format.*
import ember.editor.richtext.*
import ember.editor.table.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** A page from a layout and its content, and back. */
final class RegionsSpec extends AnyFlatSpec with Matchers:

  import Pages.*

  private def words(document: Document, id: NodeId): String =
    document
      .subtreeOf(id)
      .flatMap(document.node)
      .collect { case text: TextNode => text.text }
      .mkString

  private def keys(regions: Vector[Region]): Vector[String] = regions.map(_.key.value)

  private val title = line("title", "A title")
  private val intro = block("intro", paragraph("i", "First"), paragraph("j", "Second"))
  private val more  = block("more", paragraph("m", "More"))

  private def placing(nodes: Vector[EditorNode]*): Document =
    layout(nodes.toVector :+ Vector(RegionRestNode.empty))

  private def region(id: String, name: String): RegionBlockNode =
    RegionBlockNode.empty(NodeId(id), keyed(name))

  private def changed(page: Document, operations: Operation*): Document =
    page.applyAll(operations).fold(error => fail(error.render), _.document)

  // What a failing law is about: a document says no more of itself than its size.
  private def difference(
      is: Document,
      was: Document
  ): Vector[(Option[EditorNode], Option[EditorNode])] =
    (is.ids ++ was.ids).toVector.distinct.map(id => is.node(id) -> was.node(id)).filter(_ != _)

  "Composing and splitting" should "give back the layout and the content" in {
    val seen = (1 to 400).map { seed =>
      val made = new PageGenerator(seed)
      withClue(s"seed $seed: ") {
        val page              = right(Regions.compose(made.layout, made.content))
        val (layout, content) = right(Regions.split(page))
        difference(layout, made.layout) shouldBe empty
        content
          .zip(made.content)
          .foreach((is, was) =>
            withClue(s"${is.key.value}: ")(difference(is.content, was.content) shouldBe empty)
          )
        Regions.split(page) shouldBe Right((made.layout, made.content))
        // Content from elsewhere comes back normalized.
        Regions.compose(made.layout, made.raw).flatMap(Regions.split) shouldBe
          Right((made.layout, made.content))
        Regions.normalized(made.content) shouldBe made.content

        val shown = right(Regions.display(made.layout, made.content))
        shown.contains(ComposedNode.fixedId) shouldBe false
        page
      }
    }
    // The law is worth as much as the pages it was tried with: the generator makes difficult ones.
    seen.count(_.ids.exists(_.value.contains("~"))) should be > 100
    seen.count(_.contains(HiddenRegionsNode.fixedId)) should be > 100
    seen.count(_.contains(NumberingSheetNode.fixedId)) should be > 100
    seen.count(page =>
      RegionNode.all(page).groupBy(_.key).values.exists(_.count(_.children.nonEmpty) > 1)
    ) should be > 100
  }

  "A layout" should "show in the rest what it does not place, in the order of the content" in {
    val page = right(Regions.compose(plain, Vector(title, intro, more)))
    words(page, RegionRestNode.fixedId) shouldBe "A titleFirstSecondMore"
    page.childrenOf(RegionRestNode.fixedId).map(_.value) shouldBe
      Vector("line-title", "region-intro", "region-more")
    // The content keeps its ids where nobody else has them.
    page.contains(NodeId("i")) shouldBe true
  }

  it should "show a region it places there and nowhere else" in {
    val page = right(
      Regions.compose(placing(Vector(region("a", "more"))), Vector(title, intro, more))
    )
    words(page, NodeId("a")) shouldBe "More"
    words(page, RegionRestNode.fixedId) shouldBe "A titleFirstSecond"
  }

  it should "keep a hidden region for the editor and not show it to readers" in {
    val hiding = layout(Vector(Vector(RegionRestNode.empty)), hidden = Vector(region("h", "intro")))
    val page   = right(Regions.compose(hiding, Vector(title, intro)))
    words(page, page.rootId) shouldBe "A title"
    words(page, HiddenRegionsNode.fixedId) shouldBe "FirstSecond"

    val shown = right(Regions.display(hiding, Vector(title, intro)))
    shown.nodes.collect { case text: TextNode => text.text }.mkString shouldBe "A title"
    shown.contains(HiddenRegionsNode.fixedId) shouldBe false
  }

  it should "leave a region empty for which this language has no content, but for a place to write" in {
    val placed = placing(Vector(region("a", "more")))
    val page   = right(Regions.compose(placed, Vector(title)))
    page.childrenOf(NodeId("a")).map(page.subtreeOf(_).length) shouldBe Vector(2)
    words(page, NodeId("a")) shouldBe ""
    Regions.split(page) shouldBe Right((placed, Vector(title)))
    right(Regions.display(placed, Vector(title))).childrenOf(NodeId("a")) shouldBe empty
  }

  it should "keep its empty lines from a reader, but for the one a cell has to have" in {
    val cells = Vector(
      TableCellNode(NodeId("c1"), Vector(NodeId("l2"), NodeId("a"))),
      TableCellNode(NodeId("c2"), Vector(NodeId("l3")))
    )
    val table = Vector(
      TableNode(
        NodeId("t"),
        Vector(NodeId("t-row")),
        header = false,
        Vector.fill(2)(ColumnAlignment.Default)
      ),
      TableRowNode(NodeId("t-row"), cells.map(_.id))
    ) ++ cells ++ Vector("l2", "l3").flatMap(paragraph(_, "")) :+ region("a", "intro")
    val placed = placing(paragraph("l1", ""), table)
    val shown  = right(Regions.display(placed, Vector(intro)))
    Vector("l1", "l2", "l3").map(id => shown.contains(NodeId(id))) shouldBe
      Vector(false, false, true)
    words(shown, shown.rootId) shouldBe "FirstSecond"
    right(Regions.compose(placed, Vector(intro))).contains(NodeId("l1")) shouldBe true
  }

  it should "have a first region to write in where there is none" in {
    val page = right(Regions.compose(plain, Vector.empty))
    RegionNode.all(page).map(_.key) shouldBe Vector(keyed("text"))
    Regions.split(page) shouldBe Right((plain, Vector.empty))
    RegionNode.all(right(Regions.display(plain, Vector.empty))) shouldBe empty
  }

  it should "show a region twice with different ids" in {
    val twice = placing(Vector(region("a", "more")), Vector(region("b", "more")))
    val page  = right(Regions.compose(twice, Vector(more)))
    page.childrenOf(NodeId("a")) shouldBe Vector(NodeId("m"))
    page.childrenOf(NodeId("b")) shouldBe Vector(NodeId("m~1"))
    Regions.split(page) shouldBe Right((twice, Vector(more)))

    val edited = changed(page, Operation.SpliceText(NodeId("m-t~1"), 0, 0, "No "))
    Regions.split(edited) shouldBe Left(SdtError.DifferentContent(keyed("more")))
  }

  it should "have a head, one place for the rest, and no content" in {
    Regions.compose(body(paragraph("p", "x")), Vector.empty) shouldBe Left(SdtError.NoHead)
    Regions.compose(layout(Vector.empty), Vector.empty) shouldBe Left(SdtError.NoRest)
    val page = right(Regions.compose(plain, Vector(title)))
    Regions.compose(page, Vector(title)) shouldBe
      Left(SdtError.NotALayout(RegionRestNode.fixedId))
    val empty = placing(Vector(region("a", "more")))
    val shown = changed(
      right(Regions.compose(empty, Vector.empty)),
      Operation.Remove(NodeId("blank-more"))
    )
    Regions.compose(shown, Vector.empty) shouldBe Left(SdtError.NotALayout(ComposedNode.fixedId))
  }

  it should "place each region as what it is, and the content have each key once" in {
    Regions.compose(placing(Vector(region("a", "title"))), Vector(title)) shouldBe
      Left(SdtError.OtherKind(keyed("title"), RegionKind.Block, RegionKind.Inline))
    Regions.compose(plain, Vector(title, more, title)) shouldBe
      Left(SdtError.DuplicateRegion(keyed("title")))
  }

  it should "keep its own numbering and take that of the content" in {
    val steps = right(
      Region.of(
        keyed("steps"),
        RegionKind.Block,
        built(
          Vector(
            RootNode(NodeId("r"), Vector(NodeId("s"))),
            ParagraphNode(NodeId("s"), Vector.empty, numbered("steps")),
            HeadNode(NodeId("h"), Vector(NumberingSheetNode.fixedId)),
            NumberingSheetNode.of(Vector(definition("other"), definition("steps"))),
            definition("other"),
            definition("steps")
          ),
          NodeId("r"),
          Some(NodeId("h"))
        )
      )
    )
    NumberingCatalog.of(steps.content).definitions.keySet shouldBe Set(NumberingId("steps"))

    val own = layout(
      Vector(Vector(RegionRestNode.empty)),
      numberings = Some(Vector(definition("own")))
    )
    val page = right(Regions.compose(own, Vector(steps)))
    NumberingCatalog.of(page).definitions.keySet shouldBe
      Set(NumberingId("own"), NumberingId("steps"))
    Regions.split(page) shouldBe Right((own, Vector(steps)))
  }

  "Splitting an edited page" should "put a new region behind the one before it" in {
    val page = right(Regions.compose(plain, Vector(title, intro, more)))
    val news = RegionBlockNode(NodeId("new"), keyed("news"), Vector(NodeId("n")))
    val next = changed(
      page,
      Operation.Insert(RegionRestNode.fixedId, 2, news, paragraph("n", "News"))
    )
    val (own, content) = right(Regions.split(next))
    own shouldBe plain
    keys(content) shouldBe Vector("title", "intro", "news", "more")

    val first = changed(page, Operation.Insert(page.rootId, 0, news, paragraph("n", "News")))
    keys(right(Regions.split(first))._2) shouldBe Vector("news", "title", "intro", "more")
  }

  it should "leave out a new region without content, and one that is gone" in {
    val page = right(Regions.compose(plain, Vector(title, intro, more)))
    val next = changed(
      page,
      Operation.Insert(page.rootId, 0, region("new", "news"), Vector.empty),
      Operation.Remove(NodeId("region-intro"))
    )
    val (own, content) = right(Regions.split(next))
    own.childrenOf(own.rootId) shouldBe Vector(NodeId("new"), RegionRestNode.fixedId)
    keys(content) shouldBe Vector("title", "more")
  }

  it should "follow the order of the rest and keep the place of the others" in {
    val placed = placing(Vector(region("a", "intro")))
    val page   = right(Regions.compose(placed, Vector(title, intro, more)))
    val next   = changed(page, Operation.Move(NodeId("region-more"), RegionRestNode.fixedId, 0))
    keys(right(Regions.split(next))._2) shouldBe Vector("more", "intro", "title")
  }

  it should "let a region be shown again and hidden" in {
    val hiding = layout(Vector(Vector(RegionRestNode.empty)), hidden = Vector(region("h", "intro")))
    val page   = right(Regions.compose(hiding, Vector(title, intro)))
    val shown  = changed(page, Operation.Move(NodeId("h"), RegionRestNode.fixedId, 1))
    val (own, content) = right(Regions.split(shown))
    own.childrenOf(HiddenRegionsNode.fixedId) shouldBe empty
    content shouldBe Vector(title, intro)

    val hidden = changed(
      right(Regions.compose(own, content)),
      Operation.Move(NodeId("region-intro"), HiddenRegionsNode.fixedId, 0)
    )
    val (again, same) = right(Regions.split(hidden))
    same shouldBe content
    RegionNode.all(again).map(_.key) shouldBe Vector(keyed("intro"))
  }

  it should "refuse content that stands in no region" in {
    val page = right(Regions.compose(plain, Vector(title)))
    val free = paragraph("x", "Free")
    val next = changed(page, Operation.Insert(RegionRestNode.fixedId, 0, free.head, free.tail))
    Regions.split(next) shouldBe Left(SdtError.NotInARegion(Vector(NodeId("x"))))
    Regions.split(layout(Vector.empty)) shouldBe Left(SdtError.NoRest)
  }

  it should "read a page without a note in the order of the page" in {
    val page = right(
      Regions.display(placing(Vector(region("a", "more"))), Vector(title, intro, more))
    )
    keys(right(Regions.split(page))._2) shouldBe Vector("more", "title", "intro")
  }

  "A cross-reference" should "name the heading of its region in the page and in the content" in {
    def section(name: String) = block(
      name,
      Vector(HeadingNode(NodeId("h"), Vector(NodeId("h-t")), HeadingLevel.H2), text("h-t", name)),
      Vector(
        ParagraphNode(NodeId("p"), Vector(NodeId("f"))),
        FieldNode(NodeId("f"), FieldKind.CrossReference(NodeId("h"), ReferenceShow.Text))
      )
    )
    val content = Regions.normalized(Vector(section("one"), section("two")))
    content(1).content.node(NodeId("f~1")) shouldBe
      Some(FieldNode(NodeId("f~1"), FieldKind.CrossReference(NodeId("h~1"), ReferenceShow.Text)))

    val taken =
      placing(Vector(ThematicBreakNode(NodeId("h"))), Vector(ThematicBreakNode(NodeId("f"))))
    val page = right(Regions.compose(taken, content))
    page.nodes.collect { case FieldNode(id, FieldKind.CrossReference(target, _), _, _) =>
      id.value -> target.value
    }.toMap shouldBe Map("f~2" -> "h~2", "f~1" -> "h~1")
    Regions.split(page) shouldBe Right((taken, content))
  }

  it should "name a heading of another region" in {
    def content(target: String) = Vector(
      block("one", paragraph("h", "One")),
      block(
        "two",
        paragraph("h~1", "Two"),
        Vector(
          ParagraphNode(NodeId("p"), Vector(NodeId("f"))),
          FieldNode(NodeId("f"), FieldKind.CrossReference(NodeId(target), ReferenceShow.Text))
        )
      )
    )
    Vector("h", "h~1", "nobody").foreach { target =>
      val regions = content(target)
      Regions.compose(plain, regions).flatMap(Regions.split) shouldBe Right((plain, regions))
    }
  }

  "A region" should "have the same frame whatever document it comes from" in {
    val region = right(
      Region.of(
        keyed("intro"),
        RegionKind.Block,
        body(paragraph("root", "First"), paragraph("j~4", "Second"))
      )
    )
    region.content.rootId shouldBe Region.RootId
    // Its ids stay, but for those of the frame.
    region.content.childrenOf(Region.RootId) shouldBe Vector(NodeId("root~1"), NodeId("j~4"))
    Region.of(keyed("intro"), RegionKind.Block, region.content) shouldBe Right(region)
  }

  it should "hold one line where it is one of text, and no region" in {
    Region.of(
      keyed("title"),
      RegionKind.Inline,
      body(paragraph("a", "x"), paragraph("b", "y"))
    ) shouldBe Left(SdtError.NotOneLine(keyed("title")))
    Region.of(keyed("title"), RegionKind.Block, body(Vector(region("a", "intro")))) shouldBe
      Left(SdtError.RegionInRegion(keyed("title"), NodeId("a")))
    Region.empty(keyed("title"), RegionKind.Inline, schema).isEmpty shouldBe true
    title.isEmpty shouldBe false
  }

  "The nodes" should "stand where they belong" in {
    def refused(blocks: Vector[EditorNode]*): String =
      Document
        .build(schema, root, RootNode(root, blocks.map(_.head.id).toVector) +: blocks.flatten)
        .fold(_.map(_.message).mkString("; "), _ => "")
    val inner = region("b", "inner")
    refused(Vector(RegionBlockNode(NodeId("a"), keyed("outer"), Vector(inner.id)), inner)) should
      include("cannot stand in the region `outer`")
    refused(
      Vector(RegionBlockNode(NodeId("a"), keyed("x"), Vector(NodeId("t"))), text("t", "x"))
    ) should include("holds blocks, not text")
    refused(Vector(RegionInlineNode.empty(NodeId("a"), keyed("x")))) should
      include("stands in a line of text")
    refused(Vector(RegionRestNode(NodeId("other"), Vector.empty))) should include("one place")
    refused(
      Vector(ParagraphNode(NodeId("p"), Vector(RegionRestNode.fixedId)), RegionRestNode.empty)
    ) should include("between blocks")
  }

  "A key" should "be a word of up to 64 characters" in {
    RegionKey.parse("hero.title-2_b") should not be empty
    Vector("", "Hero", "-a", "a b", "\u00e4", "a" * 65).flatMap(RegionKey.parse) shouldBe empty
  }
