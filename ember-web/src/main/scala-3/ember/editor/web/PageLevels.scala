package ember.editor.web

import ember.editor.core.*
import ember.editor.format.TextBlocks
import ember.editor.image.ImageCommands
import ember.editor.richtext.RichText
import ember.editor.sdt.RegionCommands
import ember.editor.section.{Section, SectionCommands, SectionNode, Sections}
import ember.editor.table.*

/** One level of what a page is made of: bands under each other, grids in them, whose cells may hold
  * grids again, and in the end the words. A grid is its table, and a table that is no grid is a
  * level as well.
  */
enum PageLevel:

  /** A band, by the marker it begins with; the first has none. */
  case Band(marker: Option[NodeId])

  /** A grid, or a table that is none. */
  case Grid(table: NodeId)

  case Cell(cell: NodeId)

  /** Several cells somebody dragged across: the rectangle between two of them. */
  case Cells(table: NodeId, anchor: NodeId, focus: NodeId)

  /** The paragraph the caret is in, or what is selected as a whole, such as a picture. */
  case Content(node: NodeId)

/** Where in a page a selection is: its levels from the band inwards, one of them the chosen one. */
final case class PagePath(levels: Vector[PageLevel], at: Int):

  /** The level commands and an inspector are about now. */
  def chosen: Option[PageLevel] = levels.lift(at)

  /** The level around the chosen one. */
  def outward: Option[PageLevel] = levels.lift(at - 1)

object PagePath:
  val empty: PagePath = PagePath(Vector.empty, -1)

/** What a session remembers of a page's levels.
  *
  * @param level
  *   the level somebody chose; none while the selection itself says what is selected
  * @param home
  *   the selection to go back to from a chosen level: where the caret was
  * @param outlined
  *   whether a view shows what the page is made of all over it
  */
final case class ChosenLevel(
    level: Option[PageLevel] = None,
    home: Option[Selection] = None,
    outlined: Boolean = false
):

  private[web] def released: ChosenLevel = copy(level = None, home = None)

/** Choosing a level of a page, and leaving it. */
object LevelCommands:

  /** Chooses a level. A grid and a cell are selected as their cells are, so that every command for
    * tables is about the chosen one, an outer grid too; a band keeps the caret that says which one
    * it is. The caret there was is remembered, and a level it is not in gets a new one.
    */
  val Choose: EditorCommand[PageLevel] = EditorCommand.of[PageLevel]("web.choose-level")

  /** Chooses the level around the one chosen now; the band is the last. */
  val Outward: EditorCommand[Unit] = EditorCommand.unit("web.level-outward")

  /** Leaves a chosen level for the caret there was before. */
  val Inward: EditorCommand[Unit] = EditorCommand.unit("web.level-inward")

  /** Whether a view shows what the whole page is made of. */
  val Outline: EditorCommand[Boolean] = EditorCommand.of[Boolean]("web.outline")

/** The levels of a page at a selection, and the one chosen of them.
  *
  * The choice is the session's: it ends with the next selection somebody makes, stays over every
  * change a command makes to the level, and is no step of the history.
  */
object PageLevels extends StateField[ChosenLevel]:

  val name: String = "ember.web.levels"

  val initial: ChosenLevel = ChosenLevel()

  /** The levels at a state's selection. */
  def path(state: EditorState): PagePath =
    path(state.document, state.selection, state.fields(PageLevels))

  /** The levels at a selection: all down to the caret that is remembered while one is chosen. */
  def path(document: DocumentRead, selection: Option[Selection], chosen: ChosenLevel): PagePath =
    chosen.level.flatMap(_ => chosen.home).orElse(selection) match
      case None                        => PagePath.empty
      case Some(cells: TableSelection) =>
        val own =
          if cells.anchor == cells.focus then
            Vector(PageLevel.Grid(cells.table), PageLevel.Cell(cells.anchor))
          else if isWhole(document, cells) then Vector(PageLevel.Grid(cells.table))
          else
            Vector(
              PageLevel.Grid(cells.table),
              PageLevel.Cells(cells.table, cells.anchor, cells.focus)
            )
        val levels = around(document, cells.table) ++ own
        PagePath(levels, levels.length - 1)
      case Some(other) =>
        nodeOf(document, other).fold(PagePath.empty) { node =>
          val levels = around(document, node) ++ contentOf(document, node).map(PageLevel.Content(_))
          val known  = chosen.level.map(levels.indexOf(_)).filter(_ >= 0)
          PagePath(levels, known.getOrElse(levels.length - 1))
        }

  /** Every band, grid and cell of a page, each before what is in it. */
  def all(document: DocumentRead): Vector[PageLevel] =
    answers.of(document) {
      Sections.of(document).flatMap { section =>
        PageLevel.Band(markerOf(section)) +: section.blocks.iterator
          .flatMap(document.subtreeOf)
          .flatMap(document.node)
          .flatMap {
            case table: TableNode                                  => Some(PageLevel.Grid(table.id))
            case cell: TableCellNode if isShown(document, cell.id) => Some(PageLevel.Cell(cell.id))
            case _                                                 => None
          }
          .toVector
      }
    }

  private val answers = DocumentAnswers[Vector[PageLevel]]()

  /** The cells of a grid that are shown, row by row: none that a merged one covers. */
  def cellsOf(document: DocumentRead, table: NodeId): Vector[TableCellNode] =
    Tables.grid(document, table).fold(Vector.empty) { grid =>
      for
        row    <- grid.cells.indices.toVector
        column <- grid.cells(row).indices
        if grid.originOf(row, column) == (row, column)
        cell <- grid.cellAt(row, column)
      yield cell
    }

  /** The band a level's marker begins. */
  def sectionOf(document: DocumentRead, band: PageLevel.Band): Option[Section] =
    Sections.of(document).find(markerOf(_) == band.marker)

  // The first band's setup is in the head, where no band begins.
  private def markerOf(section: Section): Option[NodeId] =
    if section.index == 0 then None else section.node

  private def isShown(document: DocumentRead, cell: NodeId): Boolean =
    Tables
      .contextOfCell(document, cell)
      .exists(at => at.grid.originOf(at.row, at.column) == (at.row, at.column))

  // ---------------------------------------------------------------------------------------
  // The levels around a node
  // ---------------------------------------------------------------------------------------

  private def nodeOf(document: DocumentRead, selection: Selection): Option[NodeId] =
    selection match
      case nodes: NodeSelection =>
        nodes.nodes.toVector
          .filter(document.contains)
          .sortWith((a, b) =>
            document.comparePoints(Point.childrenBefore(a, 0), Point.childrenBefore(b, 0)) < 0
          )
          .headOption
      case other => other.ends.lastOption.filter(document.contains)

  // The band, and every grid and cell a node stands in, the node itself among them.
  private def around(document: DocumentRead, node: NodeId): Vector[PageLevel] =
    val band = Sections
      .containing(document, node)
      .map(section => PageLevel.Band(markerOf(section)))
    val cells = (node +: document.ancestorsOf(node).toVector).reverse.flatMap { id =>
      document.node(id) match
        case Some(_: TableCellNode) =>
          Tables
            .tableOfCell(document, id)
            .toVector
            .flatMap(table => Vector(PageLevel.Grid(table), PageLevel.Cell(id)))
        case _ => Vector.empty
    }
    band.toVector ++ cells

  // The paragraph of a node, or what else holds it: nothing that is a level of its own.
  private def contentOf(document: DocumentRead, node: NodeId): Option[NodeId] =
    def isLevel(id: NodeId) = id == document.rootId || (document.node(id) match
      case Some(_: TableNode | _: TableRowNode | _: TableCellNode | _: SectionNode) => true
      case _                                                                        => false)
    val inner = (node +: document.ancestorsOf(node).toVector).takeWhile(!isLevel(_))
    document.node(node) match
      case Some(_: AtomNode) => inner.headOption
      case _                 =>
        inner
          .find(id => document.node(id).exists(TextBlocks.isTextBlock))
          .orElse(inner.find(id => document.node(id).exists(_.isInstanceOf[ElementNode])))

  // ---------------------------------------------------------------------------------------
  // What is selected at a level
  // ---------------------------------------------------------------------------------------

  /** Whether cells are all there are in their table. */
  private def isWhole(document: DocumentRead, cells: TableSelection): Boolean =
    Tables
      .grid(document, cells.table)
      .exists(grid =>
        grid
          .span(cells.anchor, cells.focus)
          .contains((0 to grid.rowCount - 1, 0 to grid.columns - 1))
      )

  private[web] def selectionOf(document: DocumentRead, level: PageLevel): Option[Selection] =
    level match
      case PageLevel.Cell(cell) =>
        Tables.tableOfCell(document, cell).map(TableSelection(_, cell, cell))
      case PageLevel.Grid(table) =>
        for
          grid  <- Tables.grid(document, table)
          first <- grid.shownAt(0, 0)
          last  <- grid
            .shownAt(grid.rowCount - 1, grid.columns - 1)
            .orElse(grid.ordered.lastOption)
        yield TableSelection(table, first.id, last.id)
      case _ => None

  private def fits(document: DocumentRead, level: PageLevel, selection: Selection): Boolean =
    (level, selection) match
      case (PageLevel.Cell(cell), cells: TableSelection) =>
        cells.anchor == cell && cells.focus == cell
      case (PageLevel.Grid(table), cells: TableSelection) =>
        cells.table == table && isWhole(document, cells)
      case _ => false

  private[web] def holderOf(level: PageLevel): Option[NodeId] = level match
    case PageLevel.Grid(table)        => Some(table)
    case PageLevel.Cell(cell)         => Some(cell)
    case PageLevel.Cells(table, _, _) => Some(table)
    case PageLevel.Content(node)      => Some(node)
    case PageLevel.Band(_)            => None

  private[web] def isIn(document: DocumentRead, selection: Selection, node: NodeId): Boolean =
    selection.ends.nonEmpty && selection.ends.forall(end =>
      end == node || document.ancestorsOf(end).contains(node)
    )

  /** The caret a level gets that had none. */
  private[web] def caretIn(document: DocumentRead, node: NodeId): Selection =
    document.node(node) match
      case Some(_: AtomNode) => NodeSelection(Set(node))
      case _                 => RangeSelection.caret(Tables.startOf(document, node))

  // ---------------------------------------------------------------------------------------
  // After a transaction
  // ---------------------------------------------------------------------------------------

  /** A level stays chosen while what is selected is still that level: over a change of the
    * document, and not over a selection somebody makes.
    */
  override def reduce(
      current: ChosenLevel,
      candidate: CommitCandidate
  ): Either[EditorError, ChosenLevel] =
    Right(current.level match
      case None        => current
      case Some(level) =>
        val document = candidate.document
        val home     = current.home.flatMap(mapped(_, candidate))
        level match
          case PageLevel.Band(_) =>
            val stays = candidate.documentChanged || candidate.selection == home
            candidate.selection
              .filter(_ => stays)
              .flatMap(nodeOf(document, _))
              .flatMap(around(document, _).headOption)
              .collect { case band: PageLevel.Band => band } match
              case None => current.released
              case band => current.copy(level = band, home = candidate.selection)
          case _ if candidate.selection.exists(fits(document, level, _)) =>
            val inside = holderOf(level).map(node =>
              home.filter(isIn(document, _, node)).getOrElse(caretIn(document, node))
            )
            current.copy(home = inside)
          case _ => current.released)

  private def mapped(home: Selection, candidate: CommitCandidate): Option[Selection] =
    if !candidate.documentChanged then Some(home)
    else
      home match
        case range: RangeSelection =>
          RangeSelectionMapper.map(range, candidate.mapping, candidate.document)
        case nodes: NodeSelection =>
          NodeSelectionMapper.map(nodes, candidate.mapping, candidate.document)
        case _ => None

/** The handlers of [[LevelCommands]], and what a chosen level does to other commands. */
private[web] object LevelEditing:

  def choose(scope: TransformScope, level: PageLevel): CommandResult =
    val document = scope.document
    val before   = scope.field(PageLevels)
    val home     = before.level
      .flatMap(_ => before.home)
      .orElse(scope.selection.map {
        case cells: TableSelection => PageLevels.caretIn(document, cells.anchor)
        case other                 => other
      })
    def homeIn(node: NodeId) =
      home.filter(PageLevels.isIn(document, _, node)).getOrElse(PageLevels.caretIn(document, node))
    def chosen(selection: Option[Selection], at: Option[PageLevel], home: Option[Selection]) =
      selection.fold(CommandResult.Pass) { value =>
        scope.select(value): Unit
        scope.setField(PageLevels, before.copy(level = at, home = home))
        CommandResult.Handled
      }
    level match
      case PageLevel.Content(node) =>
        chosen(Option.when(document.contains(node))(homeIn(node)), None, None)
      case PageLevel.Cells(table, anchor, focus) =>
        val cells = TableSelection(table, anchor, focus)
        chosen(Option.when(cells.cells(document).nonEmpty)(cells), None, None)
      case PageLevel.Grid(node) =>
        chosen(PageLevels.selectionOf(document, level), Some(level), Some(homeIn(node)))
      case PageLevel.Cell(node) =>
        chosen(PageLevels.selectionOf(document, level), Some(level), Some(homeIn(node)))
      case band: PageLevel.Band =>
        val caret = PageLevels.sectionOf(document, band).flatMap { section =>
          home
            .filter(at =>
              at.ends.lastOption
                .flatMap(Sections.topOf(document, _))
                .exists(section.blocks.contains)
            )
            .orElse(section.blocks.headOption.map(PageLevels.caretIn(document, _)))
        }
        chosen(caret, Some(band), caret)

  def outward(scope: TransformScope): CommandResult =
    PageLevels
      .path(scope.document, scope.selection, scope.field(PageLevels))
      .outward
      .fold(CommandResult.Pass)(choose(scope, _))

  def inward(scope: TransformScope): CommandResult =
    val chosen = scope.field(PageLevels)
    chosen.level match
      case None    => CommandResult.Pass
      case Some(_) =>
        chosen.home.foreach(home => scope.select(home): Unit)
        scope.setField(PageLevels, chosen.released)
        CommandResult.Handled

  def outline(scope: TransformScope, on: Boolean): CommandResult =
    scope.setField(PageLevels, scope.field(PageLevels).copy(outlined = on))
    CommandResult.Handled

  /** Backspace and Delete at a chosen grid or band take it away. A cell is emptied, as the cells of
    * a selection are; the only band of a page stays.
    */
  def remove(scope: TransformScope, generator: NodeIdGenerator): CommandResult =
    scope.field(PageLevels).level match
      case Some(_: PageLevel.Grid) => TableEditing.deleteTable(scope, generator)
      case Some(_: PageLevel.Band) =>
        WebEditing.deleteBand(scope): Unit
        CommandResult.Handled
      case _ => CommandResult.Pass

  /** Keeps what a command does and a chosen level together. What puts something where the caret is
    * goes to the remembered caret: typing over a chosen grid would empty its cells. Any other
    * command finds the level selected, and the level is selected again where the command left it
    * with a caret, as a new column does.
    */
  object Keeping extends CommandInterceptor:

    val name: String = "ember.web.levels"

    def intercept[A](
        scope: TransformScope,
        command: EditorCommand[A],
        payload: A,
        proceed: () => CommandResult
    ): CommandResult =
      val before = scope.field(PageLevels)
      before.level match
        case None        => proceed()
        case Some(level) =>
          val inCells = level.isInstanceOf[PageLevel.Cell]
          if AtCaret(command.name) || (command.name == CellAfterCell && !inCells) then
            val selection = scope.selection
            inward(scope): Unit
            val result = proceed()
            if result == CommandResult.Pass then
              selection.foreach(value => scope.select(value): Unit)
              scope.setField(PageLevels, before)
            result
          else
            val document = scope.document
            val result   = proceed()
            if result == CommandResult.Handled then settle(scope, command.name, level, document)
            result

    private def settle(
        scope: TransformScope,
        command: String,
        level: PageLevel,
        before: DocumentRead
    ): Unit =
      def release() = scope.setField(PageLevels, scope.field(PageLevels).released)
      level match
        case _: PageLevel.Band => if Removing(command) then release()
        // Tab goes on to the next cell, and that is the chosen one then.
        case _ if command == CellAfterCell =>
          release()
          Tables
            .contextAt(scope.document, scope.selection)
            .foreach(at => choose(scope, PageLevel.Cell(at.cell)): Unit)
        case _ if scope.document ne before =>
          PageLevels.selectionOf(scope.document, level) match
            case Some(selection) => scope.select(selection): Unit
            case None            => release()
        case _ => ()

    private val CellAfterCell: String = TableCommands.MoveToCell.name

    private val Removing: Set[String] =
      Set(WebCommands.DeleteBand, RichText.DeleteBackward, RichText.DeleteForward).map(_.name)

    // By their names: the clipboard, the notes and the parts of add-ins are modules this one does not know.
    private val AtCaret: Set[String] = Set(
      RichText.InsertText.name,
      RichText.InsertParagraph.name,
      RichText.InsertBreak.name,
      RichText.InsertThematicBreak.name,
      TableCommands.InsertTable.name,
      TableCommands.InsertFormattedTable.name,
      ImageCommands.InsertImage.name,
      SectionCommands.InsertSectionBreak.name,
      SectionCommands.InsertTextBox.name,
      RegionCommands.Insert.name,
      RegionCommands.Place.name,
      WebCommands.InsertPiece.name,
      "clipboard.paste",
      "addin.insert-part",
      "note.insert"
    )
