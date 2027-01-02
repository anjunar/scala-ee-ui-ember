package ember.editor.webactions

import ember.editor.actions.*
import ember.editor.core.*
import ember.editor.format.{TextBlocks, ThemeNode}
import ember.editor.image.{ImageNode, MediaUrlPolicy}
import ember.editor.ribbon.*
import ember.editor.section.*
import ember.editor.table.{CellContext, TableCellNode, TableCommands, Tables}
import ember.editor.toolbar.*
import ember.editor.web.*

/** What an author does to a web page's layout, in the toolbar or on the ribbon's Layout tab (W2.2
  * of the add-ins' plan, 12.2): bands, grids, and the looks of blocks and pictures. The document's
  * profile needs `WebProfile.addition`.
  *
  * {{{
  * DocumentEditorOptions(
  *   view = DocumentViewOption.FlowOnly,
  *   profile = new DocumentProfile(additions = Vector(WebProfile.addition(options))),
  *   additions = Vector(new WebAddition(), EditorRibbon.addition())
  * )
  * }}}
  *
  * @param media
  *   which addresses of pictures a band takes
  */
final class WebAddition(media: MediaUrlPolicy = MediaUrlPolicy.default)
    extends EditorAddition
    with RibbonAddition
    with InspectorAddition
    with StructureAddition:

  override def groups(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): Vector[ToolbarGroup] =
    new WebActions(session, text, available, media).groups

  override def ribbonTexts(language: String): Map[String, String] = WebText.forLanguage(language)

  /** The Layout tab, after Insert. */
  def ribbon(parts: EditorParts): RibbonFragment =
    val word                   = WebText.over(parts.text)
    def large(item: String)    = Column.Tall(new Control.Button(item, ControlSize.Large))
    def medium(items: String*) =
      Column.Stack(items.toVector.map(item => new Control.Button(item, ControlSize.Medium)))
    def group(id: String, icon: String, essentials: String*)(columns: Column*) =
      new RibbonGroup(
        id,
        word(id),
        Vector(new GroupLayout(columns.toVector)),
        icon = Some(icon),
        essentials = essentials.toVector
      )
    new RibbonFragment(
      tabs = Vector(
        new RibbonTab(
          "layout",
          word("web-layout"),
          Vector(
            group("bands", "view_column", "band-insert", "band-setup")(
              large("band-insert"),
              large("band-setup"),
              medium("band-up", "band-down", "band-delete")
            ),
            group("grid", "table", "grid-insert", "grid-setup")(
              Column.Tall(new Control.Grid("grid-insert", ControlSize.Large)),
              large("grid-setup")
            ),
            group("web-looks", "palette", "looks-setup")(large("looks-setup")),
            group("structure", "select_all", "structure-outline")(large("structure-outline"))
          )
        ) -> Place.After("insert", "home")
      )
    )

  /** The chosen band, grid or cell, and the looks of what is selected. */
  def inspector(parts: EditorParts): InspectorFragment =
    val word = WebText.over(parts.text)
    val here = new WebActions(parts.session, parts.text, parts.available, media)
    new InspectorFragment().withSections(WebInspector.sections(word, here)*)

  /** The bands, the grids in them and their cells. */
  def structure(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): DocumentStructure =
    new WebStructure(session, WebText.over(text), available)

/** The items over one session. */
final class WebActions(
    session: EditorSession,
    base: ActionText,
    available: () => Boolean = () => true,
    media: MediaUrlPolicy = MediaUrlPolicy.default
):

  private val text  = WebText.over(base)
  private val forms = new WebForms(text, media, () => ThemeNode.in(session.document))

  private def here: Boolean = available() && !session.isDisposed

  private def document: Document = session.document

  private def bands: Vector[Section] = if here then Sections.of(document) else Vector.empty

  private def band: Option[Section] =
    if here then Sections.touchedBy(document, session.selection).headOption else None

  // What the band says itself: a band takes nothing from the one before it.
  private def setupOf(band: Section): FormatSet =
    band.node
      .flatMap(document.node)
      .collect { case node: SectionSetupNode => node.setup }
      .getOrElse(FormatSet.empty)

  private[webactions] def inBand: Boolean = band.isDefined

  private[webactions] def inTable: Boolean = cell.isDefined

  /** Whether a picture is selected, which has other looks than text. */
  private[webactions] def onPicture: Boolean = looked.exists(_.isInstanceOf[ImageNode])

  private[webactions] def onText: Boolean = looked.nonEmpty && !onPicture

  private def cell: Option[CellContext] =
    if here then Tables.contextAt(document, session.selection) else None

  private def cells: Vector[TableCellNode] =
    (for
      (at, rows, columns) <- Tables.coveredAt(document, session.selection).toVector
      row                 <- rows.toVector
      column              <- columns.toVector
      found               <- at.grid.cellAt(row, column)
      if !found.covered
    yield found).distinctBy(_.id)

  // The selected picture, or the paragraphs and headings the selection touches.
  private def looked: Vector[FormattedNode] =
    if !here then Vector.empty
    else
      session.selection match
        case Some(nodes: NodeSelection) =>
          nodes.nodes.toVector.flatMap(document.node).collect { case image: ImageNode => image }
        case selection =>
          TextBlocks.blocksIn(document, selection).flatMap(document.node).collect {
            case node: FormattedNode => node
          }

  private def meta(name: String): TransactionMeta =
    TransactionMeta.labelled(name).withHistory(HistoryPolicy.Push)

  private def run[A](command: EditorCommand[A], payload: A): Either[EditorError, Unit] =
    session
      .dispatch(meta(command.name))(command, payload)
      .flatMap(outcome =>
        if outcome.wasHandled then Right(()) else Left(ToolbarFailure(text("web-not-here")))
      )

  private def replace(name: String)(nodes: Vector[FormattedNode]): Either[EditorError, Unit] =
    val changed = nodes.filterNot(node => document.node(node.id).contains(node))
    if changed.isEmpty then Right(())
    else
      session
        .update(meta(name))(tx => changed.foreach(node => tx.replace(node.id, node): Unit))
        .map(_ => ())

  private def item(id: String, icon: String, enabled: => Boolean)(
      act: => Either[EditorError, Unit]
  ): ToolbarAction =
    ToolbarAction(id, text(id), () => CommandState(enabled), () => act, icon = Some(icon))

  private def dialog[A](id: String, icon: String, about: => Option[A])(
      form: A => DialogForm
  ): ToolbarDialog =
    ToolbarDialog(
      id,
      text(id),
      () => CommandState(about.isDefined),
      () => about.map(form).toRight(ToolbarFailure(text("web-not-here"))),
      icon = Some(icon)
    )

  private def changeBand(setup: FormatSet): Either[EditorError, Unit] =
    val said = setup.properties.map(_.propertyId).toSet
    run(
      SectionCommands.ChangePageSetup,
      PageSetupChange(set = setup, clear = WebProperties.bands.map(_.propertyId).toSet -- said)
    )

  private def bandItems: Vector[ToolbarItem] = Vector(
    item("band-insert", "add_row_below", here)(run(WebCommands.InsertBand, FormatSet.empty)),
    dialog("band-setup", "tune", band)(found => forms.band(setupOf(found), changeBand)),
    item("band-up", "arrow_upward", band.exists(_.index > 0))(
      run(WebCommands.MoveBand, BandMove.Up)
    ),
    item("band-down", "arrow_downward", band.exists(_.index < bands.length - 1))(
      run(WebCommands.MoveBand, BandMove.Down)
    ),
    item("band-delete", "delete", band.isDefined && bands.length > 1)(
      run(WebCommands.DeleteBand, ())
    )
  )

  private def gridItems: Vector[ToolbarItem] = Vector(
    new ToolbarGrid(
      "grid-insert",
      text("grid-insert"),
      () => CommandState(here),
      (rows, columns) => run(TableCommands.InsertFormattedTable, WebCommands.grid(columns, rows)),
      rows = 4,
      columns = 6,
      icon = Some("view_column")
    ),
    dialog("grid-setup", "table_edit", cell)(at => forms.grid(at, cells, replace("web.grid")))
  )

  private def looksItems: Vector[ToolbarItem] = Vector(
    dialog("looks-setup", "palette", Some(looked).filter(_.nonEmpty))(nodes =>
      forms.looks(nodes, replace("web.looks"))
    )
  )

  // Shows what the whole page is made of, or only what is chosen.
  private def outline: ToolbarAction =
    def shown = here && session.state.fields(PageLevels).outlined
    ToolbarAction(
      "structure-outline",
      text("structure-outline"),
      () => CommandState(here, Some(shown.toString)),
      () => session.dispatch(LevelCommands.Outline, !shown).map(_ => ()),
      icon = Some("select_all")
    )

  /** The bands, the grid, the looks and the structure, as a toolbar's groups. */
  def groups: Vector[ToolbarGroup] = Vector(
    ToolbarGroup(text("bands"), bandItems),
    ToolbarGroup(text("grid"), gridItems),
    ToolbarGroup(text("web-looks"), looksItems),
    ToolbarGroup(text("structure"), Vector(outline))
  )
