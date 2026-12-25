package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{FormatCommands, ResolvedRunFormat}
import ember.editor.history.HistoryCommands
import ember.editor.richtext.*
import ember.editor.section.*
import ember.editor.table.{TableCommands, TableNode, Tables}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** The commands of bands and grids, and the index that says which nodes look different (W2.2 of the
  * add-ins' plan).
  */
final class WebEditingSpec extends AnyFlatSpec with Matchers:

  private def roles(of: DocumentRead): Vector[Option[BandPart]] =
    val first = FirstSectionNode.of(of).flatMap(_.setup.get(BandRole)).map(_.part)
    first +: Sections
      .of(of)
      .drop(1)
      .map(
        _.node
          .flatMap(of.node)
          .collect { case marker: SectionNode => marker }
          .flatMap(_.setup.get(BandRole))
          .map(_.part)
      )

  private val before = Vector(
    "Willkommen | Gleich schreiben",
    "EinsZweiDrei | Daneben steht ein Kasten.Im Kasten",
    "Impressum"
  )
  private val Parts = Vector(Some(BandPart.Header), Some(BandPart.Main), Some(BandPart.Footer))

  "The page of the tests" should "have three bands" in {
    bands(document()) shouldBe before
    roles(document()) shouldBe Parts
  }

  "Insert band" should "put an empty one after the caret's, with the caret in it, as one step" in {
    val page = session()
    caret(page, "h-t")
    exec(
      page,
      WebCommands.InsertBand,
      FormatSet.of(BandRole(BandPart.Navigation))
    ) shouldBe CommandResult.Handled
    bands(page.document) shouldBe Vector(before(0), "", before(1), before(2))
    roles(page.document)(1) shouldBe Some(BandPart.Navigation)
    exec(page, RichText.InsertText, "Neu")
    bands(page.document)(1) shouldBe "Neu"
    exec(page, HistoryCommands.Undo, ())
    exec(page, HistoryCommands.Undo, ())
    bands(page.document) shouldBe before
  }

  it should "put one at the end after the last" in {
    val page = session()
    caret(page, "foot-t")
    exec(page, WebCommands.InsertBand, FormatSet.empty)
    bands(page.document) shouldBe before :+ ""
  }

  "Delete band" should "take a band with everything in it" in {
    val page = session()
    caret(page, "c1-p-t")
    exec(page, WebCommands.DeleteBand, ()) shouldBe CommandResult.Handled
    bands(page.document) shouldBe Vector(before(0), before(2))
    roles(page.document) shouldBe Vector(Parts(0), Parts(2))
  }

  it should "make the second band the first one, with its own looks" in {
    val page = session()
    caret(page, "h-t")
    exec(page, WebCommands.DeleteBand, ())
    bands(page.document) shouldBe before.drop(1)
    roles(page.document) shouldBe Parts.drop(1)
    exec(page, HistoryCommands.Undo, ())
    bands(page.document) shouldBe before
    roles(page.document) shouldBe Parts
  }

  it should "leave the only band alone" in {
    val page = session(RootNode(root, ids("a")) +: paragraph("a", "Text"), FormatSet.empty)
    caret(page, "a-t")
    exec(page, WebCommands.DeleteBand, ()) shouldBe CommandResult.Pass
  }

  "Move band" should "exchange two bands with what they say" in {
    val page = session()
    caret(page, "foot-t", 3)
    exec(page, WebCommands.MoveBand, BandMove.Up) shouldBe CommandResult.Handled
    bands(page.document) shouldBe Vector(before(0), before(2), before(1))
    roles(page.document) shouldBe Vector(Parts(0), Parts(2), Parts(1))
    // The caret stays in its text, so the band moves on.
    exec(page, WebCommands.MoveBand, BandMove.Up) shouldBe CommandResult.Handled
    bands(page.document) shouldBe Vector(before(2), before(0), before(1))
    roles(page.document) shouldBe Vector(Parts(2), Parts(0), Parts(1))
    exec(page, WebCommands.MoveBand, BandMove.Up) shouldBe CommandResult.Pass
    exec(page, WebCommands.MoveBand, BandMove.Down)
    bands(page.document) shouldBe Vector(before(0), before(2), before(1))
    roles(page.document) shouldBe Vector(Parts(0), Parts(2), Parts(1))
  }

  "A new grid" should "be a table with the grid's layout" in {
    val page = session()
    caret(page, "foot-t")
    exec(
      page,
      TableCommands.InsertFormattedTable,
      WebCommands.grid(3)
    ) shouldBe CommandResult.Handled
    val made = page.document.nodes.collect {
      case table: TableNode if table.id != NodeId("grid") => table
    }.toVector
    made.map(_.format.get(GridLayout)) shouldBe Vector(Some(GridLayout()))
    Tables
      .grid(page.document, made.head.id)
      .map(grid => (grid.rowCount, grid.columns)) shouldBe Some((1, 3))
  }

  private def invalidated(page: EditorSession)(change: => Unit): Set[NodeId] =
    var found  = Set.empty[NodeId]
    val follow = page.onCommit(commit => found ++= commit.invalidatedBy(WebIndex))
    change
    follow.dispose()
    // However it came there, the index is that of the document.
    page.state.fields(WebIndex) shouldBe WebIndex.compute(page.document)
    found

  "The index" should "name the root when the first band looks different" in {
    val page = session()
    caret(page, "h-t")
    invalidated(page)(
      exec(
        page,
        SectionCommands.ChangePageSetup,
        PageSetupChange(set = FormatSet.of(BandRole(BandPart.Main)))
      ): Unit
    ) shouldBe Set(root)
    invalidated(page)(exec(page, RichText.InsertText, "x"): Unit) shouldBe empty
  }

  it should "name a block whose links become buttons, and one that gets a text box" in {
    val page = session()
    caret(page, "foot-t", 2)
    invalidated(page)(
      page.update(scope =>
        scope.replace(
          NodeId("foot"),
          ParagraphNode(NodeId("foot"), ids("foot-t"), FormatSet.of(button))
        ): Unit
      ): Unit
    ) shouldBe Set(NodeId("foot"))
    invalidated(page)(
      exec(page, SectionCommands.InsertTextBox, TextBoxInsert()): Unit
    ) shouldBe Set(NodeId("foot"))
  }

  "Bold" should "be on in a paragraph whose words are bold, and be switched off there" in {
    val page                                   = session()
    def shown(node: String): ResolvedRunFormat =
      val id    = NodeId(node)
      val marks = page.document.node(id).collect { case text: TextNode => text.marks }
      profile.resolver.contextOf(page.document).shownWith(page.document, id, marks.get)
    val off    = MarkSet.of(MarkOff.of(StandardMarks.Strong))
    val weight = (value: Int) => exec(page, FormatCommands.SetBlockFormat, TextWeight(value))
    page.update(
      _.select(
        RangeSelection(Point.textBefore(NodeId("p-t"), 0), Point.textBefore(NodeId("p-t"), 7))
      ): Unit
    )
    weight(500)
    shown("p-t").bold shouldBe false
    weight(600)
    shown("p-t").bold shouldBe true
    exec(page, RichText.ToggleMark, StandardMarks.Strong) shouldBe CommandResult.Handled
    val changed = page.document
      .childrenOf(NodeId("p"))
      .flatMap(page.document.node)
      .collect { case text: TextNode if text.marks == off => text }
    changed.map(_.text) shouldBe Vector("Daneben")
    shown(changed.head.id.value).bold shouldBe false
    exec(page, RichText.ToggleMark, StandardMarks.Strong) shouldBe CommandResult.Handled
    page.document
      .childrenOf(NodeId("p"))
      .flatMap(page.document.node)
      .collect { case text: TextNode => text.marks }
      .distinct shouldBe Vector(MarkSet.empty)
  }
