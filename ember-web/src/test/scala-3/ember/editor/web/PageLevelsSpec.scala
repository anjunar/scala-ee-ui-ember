package ember.editor.web

import ember.editor.core.*
import ember.editor.history.HistoryCommands
import ember.editor.richtext.*
import ember.editor.section.Sections
import ember.editor.table.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** The levels of a page: which there are at a selection, how one is chosen, and what commands and
  * selections make of it.
  */
final class PageLevelsSpec extends AnyFlatSpec with Matchers:

  import PageLevel.*

  /** The kit's page with a grid in the second cell of its grid: two cells, the second one empty. */
  private val nested: Vector[EditorNode] =
    page.map {
      case cell: TableCellNode if cell.id == NodeId("c1") => cell.copy(children = ids("inner"))
      case other                                          => other
    } ++ Vector(
      TableNode(NodeId("inner"), ids("i0"), header = false, format = FormatSet.of(GridLayout())),
      TableRowNode(NodeId("i0"), ids("d0", "d1"))
    ) ++ cell("d0", "Innen") ++ cell("d1", "")

  private def nestedPage(): EditorSession =
    val made = session(nested.filterNot(node => Set("c1-p", "c1-p-t")(node.id.value)))
    caret(made, "d0-p-t", 3)
    made

  private val main   = Band(Some(NodeId("m1")))
  private val grid   = Grid(NodeId("grid"))
  private val inner  = Grid(NodeId("inner"))
  private val middle = Cell(NodeId("c1"))
  private val first  = Cell(NodeId("d0"))
  private val words  = Content(NodeId("d0-p"))

  private def path(of: EditorSession): PagePath            = PageLevels.path(of.state)
  private def chosen(of: EditorSession): Option[PageLevel] = path(of).chosen
  private def choose(of: EditorSession, level: PageLevel)  =
    exec(of, LevelCommands.Choose, level) shouldBe CommandResult.Handled
  private def outward(of: EditorSession) = exec(of, LevelCommands.Outward, ())
  private def inward(of: EditorSession)  = exec(of, LevelCommands.Inward, ())
  private val home = RangeSelection.caret(Point.textBefore(NodeId("d0-p-t"), 3))

  "The path" should "name every level from the band to the paragraph, the last one chosen" in {
    val of = nestedPage()
    path(of) shouldBe PagePath(Vector(main, grid, middle, inner, first, words), 5)
    caret(of, "h-t")
    path(of).levels shouldBe Vector(Band(None), Content(NodeId("h")))
    caret(of, "foot-t")
    path(of).levels shouldBe Vector(Band(Some(NodeId("m2"))), Content(NodeId("foot")))
  }

  it should "end with a selected picture, and with the paragraph in a text box" in {
    val of = nestedPage()
    of.update(_.select(NodeSelection(ids("pic").toSet)): Unit)
    path(of).levels shouldBe Vector(main, Content(NodeId("pic")))
    caret(of, "b-t")
    path(of).levels shouldBe Vector(main, Content(NodeId("b")))
  }

  it should "be empty without a selection" in {
    path(session()) shouldBe PagePath.empty
  }

  it should "end with the cells somebody drags across, and with their grid once they are all" in {
    val of = session()
    exec(of, TableCommands.SelectCells, (NodeId("c0"), NodeId("c1")))
    path(of).levels shouldBe
      Vector(main, grid, Cells(NodeId("grid"), NodeId("c0"), NodeId("c1")))
    exec(of, TableCommands.SelectCells, (NodeId("c0"), NodeId("c2")))
    path(of) shouldBe PagePath(Vector(main, grid), 1)
  }

  "All levels of a page" should "be its bands, and the grids with their cells before what is in them" in {
    PageLevels.all(nestedPage().document) shouldBe Vector(
      Band(None),
      main,
      grid,
      Cell(NodeId("c0")),
      middle,
      inner,
      first,
      Cell(NodeId("d1")),
      Cell(NodeId("c2")),
      Band(Some(NodeId("m2")))
    )
  }

  "Going outward" should "choose one level after the other up to the band, and then do nothing" in {
    val of = nestedPage()
    for level <- Vector(first, inner, middle, grid, main) do
      outward(of) shouldBe CommandResult.Handled
      chosen(of) shouldBe Some(level)
      path(of).levels.last shouldBe words
    outward(of) shouldBe CommandResult.Pass
    chosen(of) shouldBe Some(main)
    inward(of) shouldBe CommandResult.Handled
    of.selection shouldBe Some(home)
    chosen(of) shouldBe Some(words)
    inward(of) shouldBe CommandResult.Pass
  }

  it should "choose the grid of cells somebody dragged across" in {
    val of = session()
    exec(of, TableCommands.SelectCells, (NodeId("c1"), NodeId("c2")))
    outward(of)
    chosen(of) shouldBe Some(grid)
    of.selection shouldBe Some(TableSelection(NodeId("grid"), NodeId("c0"), NodeId("c2")))
  }

  "A chosen level" should "be selected as its cells are, an outer grid as an inner one" in {
    val of = nestedPage()
    choose(of, grid)
    of.selection shouldBe Some(TableSelection(NodeId("grid"), NodeId("c0"), NodeId("c2")))
    choose(of, middle)
    of.selection shouldBe Some(TableSelection(NodeId("grid"), NodeId("c1"), NodeId("c1")))
    choose(of, main)
    of.selection shouldBe Some(home)
  }

  it should "get a caret of its own where the one there was is not in it" in {
    val of = nestedPage()
    choose(of, Cell(NodeId("c2")))
    path(of).levels shouldBe Vector(main, grid, Cell(NodeId("c2")), Content(NodeId("c2-p")))
    choose(of, Band(Some(NodeId("m2"))))
    path(of).levels shouldBe Vector(Band(Some(NodeId("m2"))), Content(NodeId("foot")))
  }

  it should "be no step of the history" in {
    val of = nestedPage()
    exec(of, RichText.InsertText, "!")
    outward(of)
    outward(of)
    exec(of, HistoryCommands.Undo, ())
    textOf(of.document, NodeId("d0")) shouldBe "Innen"
  }

  it should "end with the next selection" in {
    for level <- Vector(first, grid, main) do
      val of = nestedPage()
      choose(of, level)
      caret(of, "p-t", 2)
      chosen(of) shouldBe Some(Content(NodeId("p")))
      of.state.fields(PageLevels).level shouldBe None
  }

  it should "stay over a change of what it says, and follow a caret the change moves" in {
    val of = nestedPage()
    choose(of, grid)
    of.update(tx =>
      tx.spliceText(NodeId("d0-p-t"), 0, 0, "Ganz "): Unit
      tx.replace(
        NodeId("grid"),
        of.document
          .node(NodeId("grid"))
          .collect { case table: TableNode => table.withFormat(FormatSet.of(GridLayout())) }
          .get
      ): Unit
    )
    chosen(of) shouldBe Some(grid)
    inward(of)
    of.selection shouldBe Some(RangeSelection.caret(Point.textBefore(NodeId("d0-p-t"), 8)))
  }

  "A command for tables" should "be about the chosen grid, and leave all of it chosen" in {
    val of = nestedPage()
    choose(of, grid)
    exec(of, TableCommands.InsertColumn, ColumnPosition.After) shouldBe CommandResult.Handled
    Tables.grid(of.document, NodeId("grid")).map(_.columns) shouldBe Some(4)
    Tables.grid(of.document, NodeId("inner")).map(_.columns) shouldBe Some(2)
    chosen(of) shouldBe Some(grid)
    val cells = of.selection.collect { case cells: TableSelection => cells.cells(of.document) }
    cells.map(_.length) shouldBe Some(4)
    exec(of, HistoryCommands.Undo, ())
    chosen(of) shouldBe Some(grid)
    Tables.grid(of.document, NodeId("grid")).map(_.columns) shouldBe Some(3)
  }

  it should "leave the cell chosen it was about" in {
    val of = nestedPage()
    choose(of, middle)
    exec(of, TableCommands.InsertColumn, ColumnPosition.After)
    chosen(of) shouldBe Some(middle)
    exec(of, TableCommands.DeleteColumn, ())
    chosen(of) should not be Some(middle)
    of.document.contains(NodeId("c1")) shouldBe false
  }

  "A command for bands" should "be about the chosen grid's band, not the first one" in {
    val of = nestedPage()
    choose(of, grid)
    Sections.touchedBy(of.document, of.selection).map(_.index) shouldBe Vector(1)
    exec(of, WebCommands.MoveBand, BandMove.Up)
    bands(of.document).head should startWith("Eins")
    path(of).levels.head shouldBe Band(None)
    chosen(of) shouldBe Some(grid)
  }

  it should "keep the band chosen it moves or adds" in {
    val of = nestedPage()
    choose(of, main)
    exec(of, WebCommands.MoveBand, BandMove.Up)
    chosen(of) shouldBe Some(Band(None))
    exec(of, WebCommands.InsertBand, FormatSet.empty)
    chosen(of).collect { case Band(marker) => marker.isDefined } shouldBe Some(true)
    bands(of.document)(1) shouldBe ""
  }

  "What puts something at the caret" should "put it at the one there was before a level was chosen" in {
    for level <- Vector(first, inner, grid, main) do
      val of = nestedPage()
      choose(of, level)
      exec(of, RichText.InsertText, "XY") shouldBe CommandResult.Handled
      textOf(of.document, NodeId("d0")) shouldBe "InnXYen"
      textOf(of.document, NodeId("c0")) shouldBe "Eins"
      chosen(of) shouldBe Some(words)
  }

  it should "put a new grid there" in {
    val of = nestedPage()
    choose(of, grid)
    exec(of, TableCommands.InsertFormattedTable, WebCommands.grid(2))
    PageLevels.all(of.document).count(_.isInstanceOf[Grid]) shouldBe 3
    of.document
      .childrenOf(NodeId("d0"))
      .flatMap(of.document.node)
      .count(WebCommands.isGrid) shouldBe 1
  }

  "Delete" should "take a chosen grid away, as one step" in {
    val of = nestedPage()
    choose(of, inner)
    exec(of, RichText.DeleteForward, ()) shouldBe CommandResult.Handled
    of.document.contains(NodeId("inner")) shouldBe false
    of.document.contains(NodeId("grid")) shouldBe true
    of.state.fields(PageLevels).level shouldBe None
    exec(of, HistoryCommands.Undo, ())
    textOf(of.document, NodeId("d0")) shouldBe "Innen"
  }

  it should "take a chosen band away, and leave none chosen that it could take next" in {
    val of = nestedPage()
    choose(of, main)
    exec(of, RichText.DeleteBackward, ())
    bands(of.document) shouldBe Vector("Willkommen | Gleich schreiben", "Impressum")
    of.state.fields(PageLevels).level shouldBe None
  }

  it should "leave the only band of a page, and every letter of it" in {
    val of = session(Vector(RootNode(root, ids("h"))) ++ heading("h", "Hallo", HeadingLevel.H1))
    caret(of, "h-t", 3)
    outward(of)
    chosen(of) shouldBe Some(Band(None))
    exec(of, RichText.DeleteBackward, ())
    textOf(of.document, NodeId("h")) shouldBe "Hallo"
  }

  it should "empty a chosen cell, and leave it chosen" in {
    val of = nestedPage()
    choose(of, first)
    exec(of, RichText.DeleteForward, ())
    textOf(of.document, NodeId("d0")) shouldBe ""
    chosen(of) shouldBe Some(first)
  }

  "Tab" should "go from a chosen cell to the next one" in {
    val of = session()
    caret(of, "c0-p-t")
    outward(of)
    exec(of, TableCommands.MoveToCell, CellDirection.Next)
    chosen(of) shouldBe Some(Cell(NodeId("c1")))
  }

  it should "go on from the caret at a chosen grid, and add no row to it" in {
    val of = session()
    caret(of, "c0-p-t")
    choose(of, grid)
    exec(of, TableCommands.MoveToCell, CellDirection.Next)
    chosen(of) shouldBe Some(Content(NodeId("c1-p")))
    Tables.grid(of.document, NodeId("grid")).map(_.rowCount) shouldBe Some(1)
  }

  "The outline of a page" should "be on until it is switched off" in {
    val of = nestedPage()
    exec(of, LevelCommands.Outline, true)
    choose(of, grid)
    caret(of, "h-t")
    of.state.fields(PageLevels).outlined shouldBe true
    exec(of, LevelCommands.Outline, false)
    of.state.fields(PageLevels).outlined shouldBe false
  }
