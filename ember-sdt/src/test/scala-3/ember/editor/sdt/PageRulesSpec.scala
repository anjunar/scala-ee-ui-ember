package ember.editor.sdt

import ember.editor.clipboard.{ClipboardCommands, FragmentMove}
import ember.editor.core.*
import ember.editor.image.{ImageNode, MediaReference, MediaUrlPolicy}
import ember.editor.review.*
import ember.editor.richtext.*
import ember.editor.table.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The rules of a page layout as an author meets them, one section for each. */
final class PageRulesSpec extends AnyFlatSpec with Matchers:

  import Pages.*

  private val title = line("title", "Title")
  private val intro = block("intro", paragraph("i", "First"), paragraph("j", "Second"))
  private val more  = block("more", paragraph("m", "More"))
  private val all   = Vector(title, intro, more)

  private val rest: Vector[EditorNode] = Vector(RegionRestNode.empty)

  private def placed(name: String, id: String = ""): Vector[EditorNode] =
    Vector(RegionBlockNode.empty(NodeId(if id.isEmpty then s"l-$name" else id), keyed(name)))

  private def headline(name: String, id: String = "h1"): Vector[EditorNode] = Vector(
    HeadingNode(NodeId(id), Vector(NodeId(s"$id-r")), HeadingLevel.H1),
    RegionInlineNode.empty(NodeId(s"$id-r"), keyed(name))
  )

  private def empty(id: String): Vector[EditorNode] =
    Vector(ParagraphNode(NodeId(id), Vector(NodeId(s"$id-t"))), text(s"$id-t", ""))

  private def columns(id: String, cells: Vector[EditorNode]*): Vector[EditorNode] =
    val made =
      cells.zipWithIndex.map((nodes, i) => TableCellNode(NodeId(s"$id-$i"), Vector(nodes.head.id)))
    val sides = Vector.fill(cells.length)(ColumnAlignment.Default)
    val row   = TableRowNode(NodeId(s"$id-row"), made.map(_.id).toVector)
    Vector(
      TableNode(NodeId(id), Vector(row.id), header = false, sides),
      row
    ) ++ made ++ cells.flatten

  private def editor(content: Vector[Region], blocks: Vector[EditorNode]*): PageEditor =
    new PageEditor(layout(blocks.toVector), content)

  private def before(text: String): Point = Point.textBefore(NodeId(text), 0)

  // ---------------------------------------------------------------------------------------------
  // 1. Text is always content
  // ---------------------------------------------------------------------------------------------

  "Text typed into the layout" should "be a region of its own" in {
    val page = editor(all, empty("gap"), rest)
    page.caretAt(before("gap-t"))
    page.write("New")
    page.outline should fullyMatch regex
      """r-\w+\[New\] rest\(title\[Title\] intro\[First Second\] more\[More\]\)"""
    page.contentNow.head._2 shouldBe "New"
    // The layout says where it stands, and nothing of what it says.
    Regions.freeText(page.layoutNow) shouldBe empty
    page.write(" words")
    page.outline should include("[New words] rest(")
    page.contentNow.length shouldBe 4
  }

  it should "be one in a cell, and leave the other cells alone" in {
    val page = editor(all, columns("t", empty("a"), empty("b")), rest)
    page.caretAt(before("b-t"))
    page.write("Right")
    page.outline should fullyMatch regex
      """table<tablerow<tablecell<_> tablecell<r-\w+\[Right\]>>> rest\(.*"""
  }

  it should "join the region that stands in its line" in {
    val page = editor(all, headline("title"), rest)
    page.edit { scope =>
      scope.insert(NodeId("h1"), 1, text("x", " here")): Unit
      scope.insert(NodeId("h1"), 0, text("y", "The ")): Unit
    }
    page.outline should startWith("heading<title[The ")
    page.contentNow.head shouldBe "title" -> "The Title here"
  }

  it should "take the heading it is typed into with it" in {
    val page = editor(
      all,
      Vector(HeadingNode(NodeId("h"), Vector(NodeId("h-t")), HeadingLevel.H2), text("h-t", "")),
      rest
    )
    page.caretAt(before("h-t"))
    page.write("Heading")
    page.outline should fullyMatch regex """r-\w+\[heading<Heading>\] rest\(.*"""
    page.contentNow.head._2 shouldBe "Heading"
  }

  "Pasted paragraphs" should "be one region where the layout had none" in {
    val page = editor(all, empty("gap"), rest)
    page.select(page.point("First", 0), page.point("More", 4))
    val several = page.copied()
    page.caretAt(before("gap-t"))
    page.paste(several)
    page.outline should fullyMatch regex
      """r-\w+\[First Second More\] rest\(title\[Title\] intro\[First Second\] more\[More\]\)"""
  }

  it should "stay in the region they are pasted into" in {
    val page = editor(all, placed("more"), rest)
    page.select(page.point("First", 2), page.point("Second", 3))
    val several = page.copied()
    page.caret("More", 2)
    page.paste(several)
    page.outline shouldBe "more[Morst Secre] rest(title[Title] intro[First Second])"
  }

  it should "stay in the cell they are pasted into" in {
    val grid = columns("t", paragraph("left", "Left"), paragraph("right", "Right"))
    val page = editor(Vector(intro, block("table", grid)), rest)
    page.select(page.point("First", 0), page.point("Second", 6))
    val several = page.copied()
    page.caret("Left", 4)
    page.paste(several)
    page.outline shouldBe
      "rest(intro[First Second] table[table<tablerow<tablecell<LeftFirst Second> tablecell<Right>>>])"
    // And what is copied in a cell is its text, not a table around it.
    page.select(page.point("LeftFirst", 4), page.point("Second", 3))
    page.copied().roots.length shouldBe 2
  }

  "Writing on a page whose layout says nothing" should "feel like a document" in {
    val page = editor(Vector.empty, rest)
    page.outline shouldBe "rest(text[_])"
    page.contentNow shouldBe empty
    page.caretIn("text")
    page.write("One")
    page.enter()
    page.write("Two")
    page.outline shouldBe "rest(text[One Two])"
    page.contentNow shouldBe Vector("text" -> "One|Two")
    page.layoutNow.childrenOf(root) shouldBe Vector(RegionRestNode.fixedId)
    page.run(RegionCommands.Insert)
    page.write("Three")
    page.contentNow.map(_._2) shouldBe Vector("One|Two", "Three")
  }

  "Enter in a region of text" should "begin a new region below it" in {
    val page = editor(all, headline("title"), rest)
    page.caret("Title", 2)
    page.enter()
    page.outline should startWith("heading<title[Ti]> heading<r-")
    page.contentNow.map(_._2).take(2) shouldBe Vector("Ti", "tle")
  }

  it should "give what is typed behind its end a name" in {
    val page = editor(all, headline("title"), rest)
    page.caret("Title", 5)
    page.enter()
    page.write("Below")
    page.contentNow.map(_._2).take(2) shouldBe Vector("Title", "Below")
    Regions.freeText(page.layoutNow) shouldBe empty
  }

  "Text of an input method" should "stay where it is until it is finished" in {
    val page      = editor(all, empty("gap"), rest)
    val composing = TransactionMeta.user.taggedWith(TransactionMeta.CompositionTag)
    page.caretAt(before("gap-t"))
    page.session.update(composing)(_.spliceText(NodeId("gap-t"), 0, 0, "か"): Unit).isRight shouldBe
      true
    page.page.childrenOf(root).head shouldBe NodeId("gap")
    Regions.split(page.page) shouldBe Left(SdtError.FreeText(Vector(NodeId("gap-t"))))
    page.run(RegionCommands.Settle)
    page.outline should fullyMatch regex """r-\w+\[か\] rest\(.*"""
    Regions.split(page.page).isRight shouldBe true
  }

  // ---------------------------------------------------------------------------------------------
  // 2. Arranging changes this device only
  // ---------------------------------------------------------------------------------------------

  "Arranging" should "leave the content as it is" in {
    val page    = editor(all, headline("title"), columns("t", empty("a"), empty("b")), rest)
    val content = page.split._2
    page.run(RegionCommands.Place, RegionTarget(keyed("intro"), NodeId("t-0"), 0))
    page.run(RegionCommands.Place, RegionTarget(keyed("more"), NodeId("t-1"), 0))
    page.outline shouldBe "heading<title[Title]> " +
      "table<tablerow<tablecell<intro[First Second] _> tablecell<more[More] _>>> rest()"
    page.split._2 shouldBe content
    page.edit(_.move(NodeId("t"), root, 0): Unit)
    page.split._2 shouldBe content
    page.run(RegionCommands.Release, keyed("intro"))
    page.state("intro") shouldBe RegionState.InRest
    page.split._2 shouldBe content
    page.run(RegionCommands.Hide, keyed("more"))
    page.split._2 shouldBe content
  }

  it should "leave the other device its layout, which shows what is written here" in {
    val desktop = editor(all, headline("title"), placed("more"), rest)
    desktop.caret("More", 4)
    desktop.write(" text")
    desktop.run(RegionCommands.Insert)
    desktop.write("Added")
    val phone = new PageEditor(layout(Vector(rest)), desktop.split._2)
    phone.contentNow shouldBe desktop.contentNow
    phone.layoutNow shouldBe layout(Vector(rest))
    phone.words(RegionRestNode.fixedId) shouldBe "Title|First|Second|More text|Added"
  }

  "Moving a region" should "change places with its neighbours, up to the first and the rest" in {
    val page    = editor(all, headline("title"), placed("intro"), placed("more"), rest)
    val content = page.split._2
    page.caret("More", 2)
    def possible(move: RegionMove) = RegionMove.isPossible(page.page, page.session.selection, move)
    possible(RegionMove.Down) shouldBe false
    page.run(RegionCommands.Move, RegionMove.Down) shouldBe CommandResult.Pass
    page.run(RegionCommands.Move, RegionMove.Up) shouldBe CommandResult.Handled
    page.outline shouldBe "heading<title[Title]> more[More] intro[First Second] rest()"
    // The caret stays in it, and with it goes the line it stands in.
    page.run(RegionCommands.Move, RegionMove.Up) shouldBe CommandResult.Handled
    possible(RegionMove.Up) shouldBe false
    page.caret("Title", 1)
    page.run(RegionCommands.Move, RegionMove.Down) shouldBe CommandResult.Handled
    page.outline shouldBe "more[More] intro[First Second] heading<title[Title]> rest()"
    page.split._2 shouldBe content
  }

  it should "stay in its cell, and leave the rest in the order of the content" in {
    val page = editor(all, headline("title"), columns("t", placed("intro"), empty("b")), rest)
    page.caret("First", 1)
    page.run(RegionCommands.Move, RegionMove.Up) shouldBe CommandResult.Pass
    page.caret("More", 1)
    page.run(RegionCommands.Move, RegionMove.Up) shouldBe CommandResult.Pass
  }

  "Placing a region of text between blocks" should "give it a line" in {
    val page = editor(all, rest)
    page.run(RegionCommands.Place, RegionTarget(keyed("title"), root, 0))
    page.outline shouldBe "title[Title] rest(intro[First Second] more[More])"
    page.page.parentOf(page.place("title")).flatMap(page.page.node).get shouldBe a[ParagraphNode]
  }

  "Placing a region of blocks in a line" should "be refused" in {
    val page = editor(all, headline("title"), rest)
    page.run(RegionCommands.Place, RegionTarget(keyed("more"), NodeId("h1"), 0)) shouldBe
      CommandResult.Pass
  }

  // ---------------------------------------------------------------------------------------------
  // 3. Every layout has the rest
  // ---------------------------------------------------------------------------------------------

  "The rest" should "come back when it is deleted, with what it showed" in {
    val page = editor(all, headline("title"), rest)
    page.select(RegionRestNode.fixedId)
    page.remove()
    page.outline shouldBe "heading<title[Title]> rest(intro[First Second] more[More])"
    page.contentNow.map(_._1) shouldBe Vector("title", "intro", "more")
  }

  it should "show the regions in the order of the content" in {
    val page = editor(all, placed("intro"), rest)
    page.outline shouldBe "intro[First Second] rest(title[Title] more[More])"
    page.run(RegionCommands.Release, keyed("intro"))
    page.outline shouldBe "rest(title[Title] intro[First Second] more[More])"
  }

  it should "stay the only one when a page is pasted into a page" in {
    val page = editor(all, rest)
    page.select(RegionRestNode.fixedId)
    val whole = page.copied()
    page.caret("More", 4)
    page.paste(whole)
    page.page.nodes.count(_.isInstanceOf[RegionRestNode]) shouldBe 1
    RegionNode
      .all(page.page)
      .foreach(region => RegionNode.around(page.page, region.id) shouldBe None)
    Regions.split(page.page).isRight shouldBe true
  }

  // ---------------------------------------------------------------------------------------------
  // 4. Hiding is a decision
  // ---------------------------------------------------------------------------------------------

  "A region" should "be missing on a device only if its layout hides it" in {
    val page = editor(all, placed("intro"), rest)
    page.run(RegionCommands.Hide, keyed("intro"))
    page.state("intro") shouldBe RegionState.Hidden
    page.outline shouldBe "rest(title[Title] more[More])"
    page.hidden shouldBe Vector("intro")
    page.contentNow.map(_._1) shouldBe Vector("title", "intro", "more")
    page.layoutNow.childrenOf(HiddenRegionsNode.fixedId).length shouldBe 1

    page.run(RegionCommands.Release, keyed("intro"))
    page.outline shouldBe "rest(title[Title] intro[First Second] more[More])"
    page.page.contains(HiddenRegionsNode.fixedId) shouldBe false
  }

  it should "not be hidden and shown at once" in {
    val page = editor(all, rest)
    page.run(RegionCommands.Hide, keyed("more"))
    page.run(RegionCommands.Place, RegionTarget(keyed("more"), root, 0))
    page.state("more") shouldBe RegionState.Placed
    page.places("more").length shouldBe 1
  }

  it should "go to the rest when what is around it is deleted" in {
    val page = editor(all, columns("t", placed("intro"), placed("more")), rest)
    page.select(NodeId("t"))
    page.remove()
    page.outline shouldBe "rest(title[Title] intro[First Second] more[More])"
    ReturnedRegions.in(page.session) shouldBe Vector(keyed("intro"), keyed("more"))
    page.caret("More", 0)
    ReturnedRegions.in(page.session) should not be empty
    page.write("x")
    ReturnedRegions.in(page.session) shouldBe empty
  }

  it should "come back with undo where it was" in {
    val page  = editor(all, columns("t", placed("intro"), placed("more")), rest)
    val first = page.outline
    page.select(NodeId("t"))
    page.remove()
    val second = page.outline
    page.undo()
    page.outline shouldBe first
    page.redo()
    page.outline shouldBe second
  }

  it should "move when it is cut and pasted" in {
    val page = editor(all, placed("intro"), empty("gap"), rest)
    page.select(NodeId("l-intro"))
    val cut = page.copied()
    page.remove()
    page.state("intro") shouldBe RegionState.InRest
    page.caretAt(Point.childrenBefore(root, 1))
    page.paste(cut)
    page.outline shouldBe "_ intro[First Second] rest(title[Title] more[More])"
  }

  // ---------------------------------------------------------------------------------------------
  // 5. Deleting is for all
  // ---------------------------------------------------------------------------------------------

  "Deleting a region" should "take it off the page and tell the other layouts and languages" in {
    val page = editor(all, placed("intro"), rest)
    page.run(RegionCommands.Delete, keyed("intro"))
    page.outline shouldBe "rest(title[Title] more[More])"
    page.contentNow.map(_._1) shouldBe Vector("title", "more")
    val changes = Regions.changes(page.page)
    changes shouldBe RegionChanges(Vector.empty, Vector(keyed("intro")))

    val german = Vector(line("title", "Titel"), block("intro", paragraph("e", "Erstes")))
    changes.inContent(german).map(_.key.value) shouldBe Vector("title")
    val phone = layout(Vector(columns("t", placed("intro"), placed("more")), rest))
    RegionNode.all(changes.inLayout(phone)).map(_.key.value) shouldBe Vector("more")
  }

  it should "be undone" in {
    val page = editor(all, placed("intro"), rest)
    page.run(RegionCommands.Delete, keyed("intro"))
    page.undo()
    page.outline should startWith("intro[First Second]")
    Regions.changes(page.page).isEmpty shouldBe true
  }

  it should "take every place of it" in {
    val page = editor(all, placed("intro", "a"), placed("intro", "b"), rest)
    page.run(RegionCommands.Delete, keyed("intro"))
    page.outline shouldBe "rest(title[Title] more[More])"
  }

  "Emptying a region" should "keep its place and its turn in the content" in {
    val page = editor(all, placed("more"), rest)
    page.select(page.point("More", 0), page.point("More", 4))
    page.remove()
    page.outline should startWith("more[_]")
    page.contentNow.map(_._1) shouldBe Vector("title", "intro", "more")
    page.write("Again")
    page.contentNow.last shouldBe "more" -> "Again"
  }

  // ---------------------------------------------------------------------------------------------
  // 6. One region may stand several times
  // ---------------------------------------------------------------------------------------------

  "A region with two places" should "show and change the same in both" in {
    val page = editor(all, placed("intro", "a"), placed("intro", "b"), rest)
    page.words(NodeId("a")) shouldBe "First|Second"
    page.words(NodeId("b")) shouldBe "First|Second"

    page.caretIn("intro", place = 1)
    page.write("My ")
    page.words(NodeId("a")) shouldBe "My First|Second"
    page.words(NodeId("b")) shouldBe "My First|Second"

    page.caretIn("intro")
    page.enter()
    page.write("x")
    page.words(NodeId("a")) should include("x")
    page.words(NodeId("b")) shouldBe page.words(NodeId("a"))
    page.contentNow.count(_._1 == "intro") shouldBe 1
  }

  it should "keep the paragraphs of the other place that have not changed" in {
    val page       = editor(all, placed("intro", "a"), placed("intro", "b"), rest)
    val paragraphs = page.page.childrenOf(NodeId("b"))
    page.caretIn("intro")
    page.write("My ")
    page.page.childrenOf(NodeId("b")) shouldBe paragraphs
  }

  it should "come of placing it again" in {
    val page = editor(all, placed("intro"), rest)
    page.run(RegionCommands.Place, RegionTarget(keyed("intro"), root, 0))
    page.places("intro").map(page.words) shouldBe Vector("First|Second", "First|Second")
  }

  it should "come of copying it" in {
    val page = editor(all, placed("intro"), empty("gap"), rest)
    page.select(NodeId("l-intro"))
    val copy = page.copied()
    page.caretAt(Point.childrenBefore(root, 1))
    page.paste(copy)
    page.places("intro").length shouldBe 2
    page.contentNow.map(_._1) shouldBe Vector("title", "intro", "more")
  }

  "A copy that is not the region any more" should "be a region of its own" in {
    val page = editor(all, placed("intro"), empty("gap"), rest)
    page.select(NodeId("l-intro"))
    val copy = page.copied()
    page.caretIn("intro")
    page.write("My ")
    page.caretAt(Point.childrenBefore(root, 1))
    page.paste(copy)
    page.places("intro").length shouldBe 1
    page.contentNow.map(_._2) shouldBe Vector("Title", "My First|Second", "First|Second", "More")
  }

  // ---------------------------------------------------------------------------------------------
  // Dividing and joining
  // ---------------------------------------------------------------------------------------------

  "Dividing a region" should "make a new one of what is behind the caret" in {
    val page = editor(all, placed("intro"), rest)
    page.caret("Second", 3)
    page.run(RegionCommands.Split) shouldBe CommandResult.Handled
    page.outline should startWith("intro[First Sec] r-")
    page.contentNow.map(_._2) shouldBe Vector("Title", "First|Sec", "ond", "More")
    Regions.changes(page.page).isEmpty shouldBe true
  }

  it should "divide between paragraphs where the caret is at an end" in {
    val page = editor(all, placed("intro"), rest)
    page.caret("Second", 0)
    page.run(RegionCommands.Split)
    page.contentNow.map(_._2) shouldBe Vector("Title", "First", "Second", "More")
  }

  it should "leave something behind" in {
    val page = editor(all, placed("intro"), rest)
    page.caret("First", 0)
    page.run(RegionCommands.Split) shouldBe CommandResult.Pass
  }

  it should "show the new one in the rest of the other device, in its place" in {
    val page = editor(all, placed("intro"), rest)
    page.caret("Second", 0)
    page.run(RegionCommands.Split)
    val phone = new PageEditor(layout(Vector(rest)), page.split._2)
    phone.words(RegionRestNode.fixedId) shouldBe "Title|First|Second|More"
  }

  "Joining two regions" should "make one of them, on every device and in every language" in {
    val page = editor(all, placed("intro"), placed("more"), rest)
    page.caret("Second", 6)
    page.run(RegionCommands.Join) shouldBe CommandResult.Handled
    page.outline shouldBe "intro[First Second More] rest(title[Title])"
    page.contentNow shouldBe Vector("title" -> "Title", "intro" -> "First|Second|More")

    val changes = Regions.changes(page.page)
    changes shouldBe RegionChanges(Vector(RegionJoin(keyed("more"), keyed("intro"))), Vector.empty)
    val german = Vector(
      line("title", "Titel"),
      block("more", paragraph("p", "Mehr")),
      block("intro", paragraph("p", "Erstes"))
    )
    val joined = changes.inContent(german)
    joined.map(_.key.value) shouldBe Vector("title", "intro")
    joined.last.nodes.collect { case text: TextNode => text.text } shouldBe Vector("Erstes", "Mehr")
    // A language that only has the second part has it under the first one's name.
    changes.inContent(german.filterNot(_.key == keyed("intro"))).map(_.key.value) shouldBe
      Vector("title", "intro")
  }

  it should "need a region behind it" in {
    val page = editor(all, placed("intro"), rest)
    page.caret("Second", 6)
    page.run(RegionCommands.Join) shouldBe CommandResult.Pass
  }

  "Moving a region into another one" should "join them" in {
    val page = editor(all, placed("intro"), placed("more"), rest)
    page.edit(_.move(NodeId("l-more"), NodeId("l-intro"), 1): Unit)
    page.outline shouldBe "intro[First More Second] rest(title[Title])"
    Regions.changes(page.page).joined shouldBe Vector(RegionJoin(keyed("more"), keyed("intro")))
  }

  "Backspace in an empty region" should "take it away, with the caret at the end of the text before" in {
    val page = editor(all, rest)
    page.caret("Second", 6)
    page.run(RegionCommands.Insert)
    page.outline should fullyMatch regex
      """rest\(title\[Title\] intro\[First Second\] r-\w+\[_\] more\[More\]\)"""
    page.run(RichText.DeleteBackward) shouldBe CommandResult.Handled
    page.outline shouldBe "rest(title[Title] intro[First Second] more[More])"
    page.write("!")
    page.outline shouldBe "rest(title[Title] intro[First Second!] more[More])"
  }

  it should "ask about one the page had before" in {
    val page = editor(all, rest)
    page.select(page.point("First", 0), page.point("Second", 6))
    page.remove()
    page.outline shouldBe "rest(title[Title] intro[_] more[More])"
    page.run(RichText.DeleteForward) shouldBe CommandResult.Handled
    page.outline shouldBe "rest(title[Title] intro[_] more[More])"
    ReturnedRegions.in(page.session) shouldBe Vector(keyed("intro"))
    page.write("So ")
    page.outline shouldBe "rest(title[Title] intro[_] more[So More])"
    page.caretIn("intro")
    page.run(RichText.DeleteBackward)
    page.run(RegionCommands.Delete, keyed("intro"))
    page.outline shouldBe "rest(title[Title] more[So More])"
  }

  it should "take away an empty line of the layout, and leave the only one of a cell" in {
    val page = editor(all, placed("intro"), empty("gap"), columns("t", empty("a")), rest)
    page.caretAt(before("gap-t"))
    page.run(RichText.DeleteBackward) shouldBe CommandResult.Handled
    page.outline should startWith("intro[First Second] table<tablerow<tablecell<_>>>")
    val was = page.outline
    page.caretAt(before("a-t"))
    page.run(RichText.DeleteBackward)
    page.outline shouldBe was
  }

  // ---------------------------------------------------------------------------------------------
  // Blocks that stand alone
  // ---------------------------------------------------------------------------------------------

  /** A table with a header is a block of its own here, as a part of an add-in is on a page. */
  private def apart(content: Vector[Region], blocks: Vector[EditorNode]*): PageEditor =
    new PageEditor(
      layout(blocks.toVector),
      content,
      blocks = new PageBlocks(alone = {
        case table: TableNode => table.header
        case _                => false
      })
    )

  private val piece: Vector[EditorNode] =
    val table = columns("x", paragraph("cell", "Piece"))
    table.updated(0, table.head.asInstanceOf[TableNode].copy(header = true))

  private def bring(page: PageEditor, parent: String, index: Int): Unit =
    page.edit(scope => scope.insert(NodeId(parent), index, piece.head, piece.tail): Unit)

  private val told = "table<tablerow<tablecell<Piece>>>"

  "A block that stands alone" should "divide the text it comes between" in {
    val page = apart(all, placed("intro"), rest)
    bring(page, page.place("intro").value, 1)
    page.outline should fullyMatch regex
      s"""intro\\[First\\] r-\\w+\\[$told\\] r-\\w+\\[Second\\] rest\\(.*\\)"""
    page.contentNow.map(_._2) shouldBe Vector("Title", "First", "Piece", "Second", "More")
    page.undo()
    page.outline shouldBe "intro[First Second] rest(title[Title] more[More])"
    page.redo()
    page.contentNow.map(_._2) shouldBe Vector("Title", "First", "Piece", "Second", "More")
  }

  it should "leave the text its name, whether it comes before or after it" in {
    val page = apart(all, placed("intro"), rest)
    bring(page, page.place("intro").value, 0)
    page.outline should fullyMatch regex
      s"""r-\\w+\\[$told\\] intro\\[First Second\\] rest\\(.*\\)"""
    val behind = apart(all, placed("intro"), rest)
    bring(behind, behind.place("intro").value, 2)
    behind.outline should fullyMatch regex
      s"""intro\\[First Second\\] r-\\w+\\[$told\\] rest\\(.*\\)"""
  }

  it should "take the place of an empty region" in {
    val page = apart(Vector(block("intro"), more), placed("intro"), placed("more"), rest)
    bring(page, page.place("intro").value, 0)
    page.outline shouldBe s"intro[$told] more[More] rest()"
  }

  it should "keep the empty line behind it where there is no other" in {
    val page = apart(Vector(block("intro"), more), placed("more"), placed("intro"), rest)
    bring(page, page.place("intro").value, 0)
    page.outline should fullyMatch regex
      s"""more\\[More\\] intro\\[$told\\] r-\\w+\\[_\\] rest\\(\\)"""
    // It is there to write in, and it is no content before somebody does.
    page.contentNow.map(_._2) shouldBe Vector("Piece", "More")
    page.caretIn(RegionNode.all(page.page).last.key.value)
    page.write("After")
    page.contentNow.map(_._2) shouldBe Vector("Piece", "After", "More")
  }

  it should "be a region where the layout has it, and one in the rest" in {
    val page = apart(all, columns("t", empty("a"), empty("b")), rest)
    bring(page, "t-1", 0)
    page.outline should include regex s"""tablecell<r-\\w+\\[$told\\] _>"""
    val last = apart(all, rest)
    bring(last, RegionRestNode.fixedId.value, 1)
    last.contentNow.map(_._2) shouldBe Vector("Title", "Piece", "First|Second", "More")
  }

  it should "stay in a region where nobody brought it" in {
    val mixed = block("intro", paragraph("i", "First"), piece, paragraph("j", "Second"))
    val page  = apart(Vector(mixed), rest)
    page.outline shouldBe s"rest(intro[First $told Second])"
  }

  // ---------------------------------------------------------------------------------------------
  // What an author sees of it
  // ---------------------------------------------------------------------------------------------

  "A region's name for its author" should "be its first words" in {
    val long = block("long", paragraph("a", "One and"), paragraph("b", "two and three and four"))
    val page = editor(Vector(long, block("none", paragraph("c", ""))), rest)
    val Vector(first, second) = RegionPlaces.of(page.page): @unchecked
    first.words(page.page) shouldBe "One and two and three and four"
    first.words(page.page, 12) shouldBe "One and two…"
    first.words(page.page, 2) shouldBe "On…"
    second.words(page.page) shouldBe ""
  }

  it should "be its heading, if it begins with one" in {
    val heading = Vector(
      HeadingNode(NodeId("h"), Vector(NodeId("h-t")), HeadingLevel.H2),
      text("h-t", "The studio")
    )
    val page = editor(
      Vector(
        block("first", paragraph("a", ""), heading, paragraph("b", "What we do")),
        block("later", paragraph("c", "Before"), heading)
      ),
      rest
    )
    RegionPlaces.of(page.page).map(_.words(page.page)) shouldBe
      Vector("The studio", "Before The studio")
  }

  it should "be what its picture shows where it has no text" in {
    val cat = ImageNode(
      NodeId("cat"),
      MediaReference(MediaUrlPolicy.default.unsafe("/media/cat.png")),
      "A cat on a wall"
    )
    val picture = block("look", Vector(ParagraphNode(NodeId("p"), Vector(cat.id)), cat))
    val page    = editor(Vector(picture), rest)
    RegionPlaces.of(page.page).map(_.words(page.page)) shouldBe Vector("A cat on a wall")
  }

  "A place for a region" should "be behind what the caret is in, and never in the rest" in {
    val page = editor(all, headline("title"), placed("intro"), rest)
    def here = RegionTarget.behind(page.page, page.session.selection, keyed("more"))
    page.caret("Title", 2)
    here shouldBe RegionTarget(keyed("more"), root, 1)
    page.caret("Second", 2)
    here shouldBe RegionTarget(keyed("more"), root, 2)
    RegionNode.atCaret(page.page, page.session.selection).map(_.key) shouldBe Some(keyed("intro"))
    page.caret("More", 1)
    here shouldBe RegionTarget(keyed("more"), root, 2)
    page.run(RegionCommands.Place, here) shouldBe CommandResult.Handled
    page.outline shouldBe "heading<title[Title]> intro[First Second] more[More] rest()"
  }

  // ---------------------------------------------------------------------------------------------
  // A page whose layout is not the editor's to change
  // ---------------------------------------------------------------------------------------------

  "A page protected but for its regions" should "let their content be changed and nothing else" in {
    val page = new PageEditor(
      layout(Vector(headline("title"), placed("intro"), rest)),
      all,
      Vector(Review.addition())
    )
    page.run(ProtectionCommands.Protect, ProtectionRequest(EditingRestriction.Forms))
    def refused[A](command: EditorCommand[A], payload: A): Unit =
      val before = page.page
      page.session.dispatch(command, payload).isLeft shouldBe true
      page.page shouldBe before

    page.caret("First", 5)
    page.write(" words")
    page.enter()
    page.write("Between")
    page.caret("Title", 5)
    page.write("s")
    page.caret("More", 4)
    page.write(" of it")
    page.outline shouldBe
      "heading<title[Titles]> intro[First words Between Second] rest(more[More of it])"
    val place = RegionTarget(keyed("more"), page.page.rootId, 0)
    refused(RegionCommands.Place, place)
    refused(RegionCommands.Hide, keyed("more"))
    refused(RegionCommands.Delete, keyed("more"))
    refused(RegionCommands.Split, ())
    refused(RegionCommands.Insert, ())
    // Behind a heading's text a new region would begin.
    page.caret("Titles", 6)
    refused(RichText.InsertParagraph, ())
    page.undo()
    page.outline should include("rest(more[More])")
  }

  // ---------------------------------------------------------------------------------------------
  // Whatever an author does
  // ---------------------------------------------------------------------------------------------

  "A page" should "come apart after every edit, into a layout without text and all the content" in
    anyAuthor(PageBlocks.none)

  it should "do so with blocks that stand alone" in
    anyAuthor(new PageBlocks(alone = _.isInstanceOf[TableNode]))

  it should "do so with blocks of the layout" in
    anyAuthor(new PageBlocks(layout = _.isInstanceOf[TableNode]))

  it should "do so with blocks that become one device's, and content again" in
    anyAuthor(new PageBlocks(alone = _.isInstanceOf[ThematicBreakNode]))

  private def anyAuthor(blocks: PageBlocks): Unit =
    (1 to 300).foreach { seed =>
      val made   = new PageGenerator(seed)
      val page   = new PageEditor(made.layout, made.content, blocks = blocks)
      val author = new scala.util.Random(seed)
      val done   = Vector.newBuilder[String]
      (1 to 12).foreach { _ =>
        val was = page.outline
        withClue(s"seed $seed, ${done.result().mkString(", ")}, then on\n$was\n") {
          done += step(page, author)
        }
        withClue(s"seed $seed, ${done.result().mkString(", ")}:\n$was\n${page.outline}\n") {
          val (layout, content) = page.split
          Regions.freeText(layout) shouldBe empty
          // What the author sees is what comes back.
          val again = right(Regions.compose(layout, content))
          Regions.split(again) shouldBe Right((layout, content))
          words(again) shouldBe words(page.page)
        }
      }
    }

  // What every region with content says, once for all its places: they say the same.
  private def words(document: Document): Map[String, String] =
    RegionNode
      .all(document)
      .filter(Blank.content(document, _).nonEmpty)
      .groupMapReduce(_.key.value)(region =>
        document
          .subtreeOf(region.id)
          .flatMap(document.node)
          .collect { case text: TextNode => text.text }
          .mkString
      )((left, right) => if left == right then left else s"$left / $right")

  private def step(page: PageEditor, author: scala.util.Random): String =
    val document                = page.page
    val keys                    = RegionPlaces.of(document).map(_.key)
    def one[A](from: Vector[A]) = from(author.nextInt(from.length))
    def point(): Option[Point]  =
      val runs = document
        .subtreeOf(document.rootId)
        .flatMap(document.node)
        .collect { case text: TextNode => text }
        .toVector
      Option.when(runs.nonEmpty) {
        val run = one(runs)
        Point.textBefore(run.id, author.nextInt(run.text.length + 1))
      }
    def range(): Unit = point().zip(point()).foreach((from, to) => page.select(from, to))
    def holder()      = one(
      document.subtreeOf(document.rootId).filter(RegionPlaces.isHolder(document, _)).toVector
    )
    point().foreach(page.caretAt)
    def part() = one(document.subtreeOf(document.rootId).drop(1).toVector)
    author.nextInt(20) match
      case 0 | 1 =>
        page.write("new")
        "write"
      case 2 | 3 =>
        page.enter()
        "enter"
      case 4 =>
        page.run(RichText.DeleteBackward)
        "backspace"
      case 5 =>
        range()
        page.run(RichText.DeleteForward)
        "delete range"
      case 6 =>
        page.run(RegionCommands.Split)
        "split"
      case 7 =>
        page.run(RegionCommands.Join)
        "join"
      case 8 =>
        page.run(RegionCommands.Insert)
        "insert"
      case 9 =>
        val key = one(keys)
        page.run(RegionCommands.Hide, key)
        s"hide ${key.value}"
      case 10 =>
        val key = one(keys)
        page.run(RegionCommands.Release, key)
        s"release ${key.value}"
      case 11 =>
        val key    = one(keys)
        val parent = holder()
        val index  = author.nextInt(document.childrenOf(parent).length + 1)
        page.run(RegionCommands.Place, RegionTarget(key, parent, index))
        s"place ${key.value} in ${parent.value} at $index"
      case 12 =>
        if point().isDefined then
          range()
          val copy = page.copied()
          point().foreach(page.caretAt)
          page.paste(copy)
        "copy and paste"
      case 13 =>
        val top = part()
        page.select(top)
        val copy = page.copied()
        point().foreach(page.caretAt)
        page.paste(copy)
        s"copy ${top.value} and paste"
      case 14 =>
        val top    = part()
        val parent = holder()
        if !document.subtreeOf(top).contains(parent) then
          val at =
            Point.childrenBefore(parent, author.nextInt(document.childrenOf(parent).length + 1))
          // Some moves are refused, a run between blocks for one.
          page.session.dispatch(
            ClipboardCommands.Move,
            FragmentMove(NodeSelection(Set(top)), at)
          ): Unit
        s"move ${top.value} to ${parent.value}"
      case 15 =>
        page.undo()
        "undo"
      case 16 =>
        page.redo()
        "redo"
      case 17 =>
        val key = one(keys)
        page.run(RegionCommands.ToDevice, key)
        s"to device: ${key.value}"
      case 18 if DeviceBlock.of(document).nonEmpty =>
        val top = one(DeviceBlock.of(document)).id
        page.run(RegionCommands.ToContent, top)
        s"to content: ${top.value}"
      case _ =>
        val top = part()
        page.select(top)
        page.remove()
        s"remove ${top.value}"
