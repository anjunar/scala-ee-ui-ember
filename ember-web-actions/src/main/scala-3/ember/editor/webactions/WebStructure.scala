package ember.editor.webactions

import ember.editor.actions.*
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.image.ImageNode
import ember.editor.richtext.HeadingNode
import ember.editor.section.{Section, SectionSetupNode, Sections}
import ember.editor.table.{TableNode, Tables}
import ember.editor.web.*

/** A web page's levels with their names: the style of a band or a grid is what somebody called it,
  * so it is what the page's structure calls it too.
  */
private[webactions] final class WebStructure(
    session: EditorSession,
    text: ActionText,
    available: () => Boolean
) extends DocumentStructure:

  import WebStructure.*

  private def chosen: ChosenLevel = session.state.fields(PageLevels)

  // ---------------------------------------------------------------------------------------
  // The levels
  // ---------------------------------------------------------------------------------------

  def path: StructurePath =
    if session.isDisposed then StructurePath.empty
    else
      val state = session.state
      if state ne read._1 then
        val document                  = state.document
        val found                     = PageLevels.path(state)
        def number(cell: NodeId): Int =
          Tables
            .tableOfCell(document, cell)
            .fold(0)(table => PageLevels.cellsOf(document, table).indexWhere(_.id == cell) + 1)
        read = (
          state,
          new StructurePath(
            found.levels.flatMap(of(document, _, number)),
            found.at,
            chosen.level.isDefined
          )
        )
      read._2

  // What the views ask several times after each change.
  private var read: (EditorState | Null, StructurePath) = (null, StructurePath.empty)

  def all: Vector[StructureLevel] =
    if session.isDisposed then Vector.empty
    else
      val document = session.document
      answers.of(document) {
        val levels  = PageLevels.all(document)
        val numbers = levels
          .collect { case PageLevel.Grid(table) => table }
          .flatMap(PageLevels.cellsOf(document, _).map(_.id).zipWithIndex)
          .toMap
        levels.flatMap(of(document, _, cell => numbers.getOrElse(cell, -1) + 1))
      }

  private val answers = DocumentAnswers[Vector[StructureLevel]](1)

  def parts(level: StructureLevel): Vector[StructureLevel] = level match
    case web: WebLevel =>
      web.level match
        case PageLevel.Grid(table) =>
          val document = session.document
          PageLevels
            .cellsOf(document, table)
            .zipWithIndex
            .flatMap((cell, at) => of(document, PageLevel.Cell(cell.id), _ => at + 1))
        case _ => Vector.empty
    case _ => Vector.empty

  def near: Vector[(StructureLevel, String)] =
    val now                   = path
    val levels                = now.levels.reverse
    def first(kinds: String*) =
      levels.find(level => kinds.contains(level.kind))
    val cell  = first(LevelKind.GridCell, LevelKind.Cell)
    val table = first(LevelKind.Grid, LevelKind.Table)
    // Of the cells around the innermost one only the chosen: they are all called the same.
    val shown = levels.filter(level =>
      level.kind match
        case LevelKind.GridCell | LevelKind.Cell =>
          cell.exists(_ eq level) || now.current.exists(_ eq level)
        case _ => true
    )
    val outer = shown.filter(level => isTable(level) && !table.exists(_ eq level))
    shown.map { level =>
      val word = level.kind match
        case LevelKind.Content                => level.title
        case LevelKind.Band                   => text("level-band")
        case LevelKind.Grid | LevelKind.Table =>
          if table.exists(_ eq level) then text(s"level-${level.kind}")
          else
            val place = outer.indexWhere(_ eq level)
            text(s"level-${level.kind}-outer") + (if place > 0 then s" ${place + 1}" else "")
        case _ if cell.exists(_ eq level) && level.mark.isDefined => text("level-cell")
        case _                                                    => level.title
      level -> word
    }

  private def isTable(level: StructureLevel): Boolean =
    level.kind == LevelKind.Grid || level.kind == LevelKind.Table

  // ---------------------------------------------------------------------------------------
  // What they are called
  // ---------------------------------------------------------------------------------------

  private def of(
      document: DocumentRead,
      level: PageLevel,
      number: NodeId => Int
  ): Option[WebLevel] =
    level match
      case band: PageLevel.Band =>
        PageLevels.sectionOf(document, band).map { section =>
          new WebLevel(
            band,
            LevelKind.Band,
            "view_column",
            text("level-band"),
            bandName(document, section),
            None,
            Vector(counted(section.index + 1, Sections.of(document).length)),
            Some(WebLayout.BandAttribute -> band.marker.fold(WebLayout.FirstBand)(_.value)),
            text
          )
        }
      case PageLevel.Grid(id) =>
        document.node(id).collect { case table: TableNode => table }.map { table =>
          val isGrid  = WebCommands.isGrid(table)
          val columns = Tables.grid(document, id).fold(0)(_.columns)
          new WebLevel(
            level,
            if isGrid then LevelKind.Grid else LevelKind.Table,
            "table",
            text(if isGrid then "level-grid" else "level-table"),
            styleName(document, table),
            if isGrid then sharesOf(table, columns) else None,
            Vector(
              text(if columns == 1 then "level-column" else "level-columns", columns.toString)
            ),
            node(id),
            text
          )
        }
      case PageLevel.Cell(id) =>
        Tables.contextOfCell(document, id).map { at =>
          val several = at.grid.rowCount > 1
          val place   = number(id)
          new WebLevel(
            level,
            cellKind(at.grid.table),
            "table_edit",
            s"${text("level-cell")} $place",
            None,
            None,
            Vector(
              if several then
                text("level-place")
                  .replace("%1", (at.row + 1).toString)
                  .replace("%2", (at.column + 1).toString)
              else counted(place, at.grid.columns)
            ),
            node(id),
            text
          )
        }
      case cells: PageLevel.Cells =>
        val covered = ember.editor.table
          .TableSelection(cells.table, cells.anchor, cells.focus)
          .cells(document)
        document.node(cells.table).collect { case table: TableNode => table }.map { table =>
          new WebLevel(
            cells,
            cellKind(table),
            "table_edit",
            text("level-cells", covered.size.toString),
            None,
            None,
            Vector.empty,
            None,
            text
          )
        }
      case PageLevel.Content(id) =>
        document.node(id).map { found =>
          val (word, icon) = found match
            case _: ImageNode                       => ("level-picture", "image")
            case _: HeadingNode                     => ("level-heading", "format_paragraph")
            case _ if TextBlocks.isTextBlock(found) => ("level-paragraph", "format_paragraph")
            case _                                  => ("level-other", "subject")
          new WebLevel(
            level,
            LevelKind.Content,
            icon,
            text(word),
            None,
            None,
            Vector.empty,
            node(id),
            text
          )
        }

  private def node(id: NodeId): Option[(String, String)] = Some("data-ember-node" -> id.value)

  private def cellKind(table: TableNode): String =
    if WebCommands.isGrid(table) then LevelKind.GridCell else LevelKind.Cell

  private def counted(place: Int, of: Int): String =
    text("level-count").replace("%1", place.toString).replace("%2", of.toString)

  // By its style, by what it is of the page, or by the name links find it by.
  private def bandName(document: DocumentRead, section: Section): Option[String] =
    section.node
      .flatMap(document.node)
      .collect { case node: SectionSetupNode => node.setup }
      .flatMap { setup =>
        def styled = setup
          .get(StyledBand)
          .flatMap(band => BandStyles.in(ThemeNode.in(document)).find(_.id == band.style))
          .map(_.name)
        def role = setup
          .get(BandRole)
          .map(found => text(s"band-role-${found.part.toString.toLowerCase}"))
        styled.orElse(role).orElse(setup.get(BandAnchor).map(_.name))
      }
      .filter(_.trim.nonEmpty)

  // The style every table has tells none from another.
  private def styleName(document: DocumentRead, table: TableNode): Option[String] =
    table.format
      .get(TableStyle)
      .flatMap(found => StyleSheet.of(document).style(found.style))
      .filterNot(_.isDefault)
      .map(_.displayName)

  private def sharesOf(table: TableNode, columns: Int): Option[String] =
    table.format
      .get(ColumnWidths)
      .map(_.widths)
      .filter(widths => widths.length == columns && widths.distinct.length > 1)
      .map(widths => WebForms.sharesOf(Some(widths), columns))

  // ---------------------------------------------------------------------------------------
  // Choosing one
  // ---------------------------------------------------------------------------------------

  def choose(level: StructureLevel): Either[EditorError, Unit] = level match
    case web: WebLevel if available() && !session.isDisposed =>
      session.dispatch(LevelCommands.Choose, web.level).map(_ => ())
    case _ => Right(())

  def outward(): Either[UpdateError, DispatchOutcome] = session.dispatch(LevelCommands.Outward, ())

  def inward(): Either[UpdateError, DispatchOutcome] = session.dispatch(LevelCommands.Inward, ())

  def outlined: Boolean = !session.isDisposed && chosen.outlined

  def outline(on: Boolean): Either[EditorError, Unit] =
    session.dispatch(LevelCommands.Outline, on).map(_ => ())

  def pathLabel: String = text("structure-path")

  def outlineLabel: String = text("structure-outline")

private object WebStructure:

  // Not of one structure: the editor and its inspector each have their own over one session, and take each other's levels.
  final class WebLevel(
      val level: PageLevel,
      val kind: String,
      val icon: String,
      label: String,
      name: Option[String],
      val detail: Option[String],
      about: Vector[String],
      val mark: Option[(String, String)],
      text: ActionText
  ) extends StructureLevel:
    val key: String     = s"$kind:${mark.fold("")(_._2)}"
    val title: String   = (label +: name.toVector).mkString(" · ")
    val subject: String =
      ((label +: name.map(text("level-named", _)).toVector).mkString(" ") +: about).mkString(" · ")
