package ember.editor.sdt

import ember.editor.core.*
import ember.editor.json.DocumentJson
import ember.editor.richtext.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Blocks that belong to one device, as the parts of add-ins with settings for each are. A thematic
  * break is such a block here.
  */
final class DeviceBlockSpec extends AnyFlatSpec with Matchers:

  import Pages.*

  private val intro = block("intro", paragraph("i", "First"))
  private val part  = block("part", Vector(ThematicBreakNode(NodeId("b"))))
  private val more  = block("more", paragraph("m", "More"))
  private val all   = Vector(intro, part, more)

  private val rest: Vector[EditorNode] = Vector(RegionRestNode.empty)

  private def placed(name: String): Vector[EditorNode] =
    Vector(RegionBlockNode.empty(NodeId(s"l-$name"), keyed(name)))

  private def editor(content: Vector[Region], blocks: Vector[EditorNode]*): PageEditor =
    new PageEditor(
      layout(blocks.toVector),
      content,
      blocks = new PageBlocks(alone = _.isInstanceOf[ThematicBreakNode])
    )

  private def owned(document: Document): Vector[NodeId] = DeviceBlock.of(document).map(_.id)

  private def changed(result: Either[OperationError, Document]): Document =
    result.fold(error => fail(error.render), identity)

  "The block of a region" should "become one of the layout, in the place the region has" in {
    val page = editor(all, placed("part"), rest)
    page.run(RegionCommands.ToDevice, keyed("part")) shouldBe CommandResult.Handled
    page.outline shouldBe "thematicbreak rest(intro[First] more[More])"
    owned(page.page) shouldBe Vector(NodeId("b"))
    val (layout, content) = page.split
    owned(layout) shouldBe Vector(NodeId("b"))
    content.map(_.key.value) shouldBe Vector("intro", "more")
    // The other languages and devices have the region no more.
    Regions.changes(page.page).deleted shouldBe Vector(keyed("part"))
    // It is there again with an undo, and gone again with a redo.
    page.undo()
    page.outline shouldBe "part[thematicbreak] rest(intro[First] more[More])"
    owned(page.page) shouldBe empty
    Regions.changes(page.page).isEmpty shouldBe true
    page.redo()
    owned(page.layoutNow) shouldBe Vector(NodeId("b"))
  }

  it should "arrange what stands before it where the region was in the rest" in {
    val page = editor(all, rest)
    page.run(RegionCommands.ToDevice, keyed("part"))
    page.outline shouldBe "intro[First] thematicbreak rest(more[More])"
    page.split._2 shouldBe Regions.normalized(Vector(intro, more))
  }

  it should "stay content where the region has text, or more than the block" in {
    val page = editor(all, rest)
    page.run(RegionCommands.ToDevice, keyed("intro")) shouldBe CommandResult.Pass
    val mixed = block("part", Vector(ThematicBreakNode(NodeId("b"))), paragraph("p", "And text"))
    editor(Vector(mixed), rest)
      .run(RegionCommands.ToDevice, keyed("part")) shouldBe CommandResult.Pass
    editor(all, rest).run(RegionCommands.ToDevice, keyed("none")) shouldBe CommandResult.Pass
  }

  it should "be one of every place the region has" in {
    val page = editor(
      all,
      placed("part"),
      Vector(placed("part").head.asInstanceOf[RegionBlockNode].copy(id = NodeId("again"))),
      rest
    )
    page.run(RegionCommands.ToDevice, keyed("part"))
    page.outline shouldBe "thematicbreak thematicbreak rest(intro[First] more[More])"
    owned(page.page).distinct.length shouldBe 2
  }

  "A device's block" should "divide the text it is moved or pasted into" in {
    val page = editor(
      Vector(block("intro", paragraph("i", "First"), paragraph("j", "Second")), part),
      placed("part"),
      rest
    )
    page.run(RegionCommands.ToDevice, keyed("part"))
    page.select(NodeId("b"))
    val copy = page.copied()
    page.caret("First", 5)
    page.paste(copy)
    page.outline should fullyMatch regex
      """thematicbreak intro\[First\] thematicbreak (r-\w+\[_\] )?rest\(r-\w+\[Second\]\)"""
    owned(page.layoutNow).length shouldBe 2
  }

  it should "go without a word when it is deleted" in {
    val page = editor(all, placed("part"), rest)
    page.run(RegionCommands.ToDevice, keyed("part"))
    page.select(NodeId("b"))
    page.remove()
    page.outline should endWith("rest(intro[First] more[More])")
    ReturnedRegions.in(page.session) shouldBe empty
  }

  it should "be content again, in its place and for every device" in {
    val page = editor(all, placed("part"), rest)
    page.run(RegionCommands.ToDevice, keyed("part"))
    page.run(RegionCommands.ToContent, NodeId("b")) shouldBe CommandResult.Handled
    page.outline should fullyMatch regex
      """r-\w+\[thematicbreak\] rest\(intro\[First\] more\[More\]\)"""
    owned(page.page) shouldBe empty
    page.contentNow.length shouldBe 3
    page.run(RegionCommands.ToContent, NodeId("b")) shouldBe CommandResult.Pass
    page.undo()
    owned(page.page) shouldBe Vector(NodeId("b"))
  }

  it should "keep its mark in a file" in {
    val page = editor(all, placed("part"), rest)
    page.run(RegionCommands.ToDevice, keyed("part"))
    val json = DocumentJson.encodeToString(page.layoutNow, page.json).toOption.get
    json should include("ember.sdt.device-block/1")
    val read = DocumentJson.decodeString(json, page.page.schema, page.json).toOption.get.document
    owned(read) shouldBe Vector(NodeId("b"))
  }

  it should "not be a mark for text" in {
    val marked = ParagraphNode(NodeId("p"), Vector(NodeId("p-t")), FormatSet.of(DeviceBlock()))
    Document
      .build(
        schema,
        root,
        Vector(RootNode(root, Vector(NodeId("p"))), marked, text("p-t", "Text"))
      )
      .isLeft shouldBe true
  }

  "The other device" should "have a block of its own where the region stood" in {
    val phone = layout(Vector(placed("more"), placed("part"), rest))
    val page  = changed(
      DeviceBlock.toDevice(right(Regions.compose(phone, all)), keyed("part"), NodeId("mine"))
    )
    val (own, content) = right(Regions.split(page))
    owned(own) shouldBe Vector(NodeId("mine"))
    own.childrenOf(root) shouldBe Vector(NodeId("l-more"), NodeId("mine"), RegionRestNode.fixedId)
    content.map(_.key.value) shouldBe Vector("intro", "more")
  }

  it should "have it behind what stands before it in the text, and none where it hides the region" in {
    val page = changed(
      DeviceBlock.toDevice(right(Regions.compose(plain, all)), keyed("part"), NodeId("mine"))
    )
    val own = right(Regions.split(page))._1
    own.childrenOf(root).length shouldBe 3
    own.childrenOf(root)(1) shouldBe NodeId("mine")

    val hiding = layout(
      Vector(rest),
      hidden = Vector(RegionBlockNode.empty(NodeId("h-part"), keyed("part")))
    )
    val without = changed(
      DeviceBlock.toDevice(right(Regions.compose(hiding, all)), keyed("part"), NodeId("mine"))
    )
    owned(without) shouldBe empty
    RegionNode.all(without).map(_.key.value) should not contain "part"
  }

  it should "show the region in the place of its block once that is content again" in {
    val phone = layout(
      Vector(
        Vector(ThematicBreakNode(NodeId("mine"), FormatSet.of(DeviceBlock()))),
        rest
      )
    )
    val own = changed(DeviceBlock.toContent(phone, NodeId("mine"), keyed("part")))
    val now = right(Regions.compose(own, all))
    now.childrenOf(root).flatMap(now.node).head match
      case region: RegionBlockNode => region.key shouldBe keyed("part")
      case other                   => fail(other.toString)
    changed(DeviceBlock.toContent(phone, NodeId("other"), keyed("part"))) shouldBe phone
  }
