package ember.editor.integration

import ember.editor.actions.{ActionText, DocumentViewOption}
import ember.editor.addin.{PartNode, PartPayload}
import ember.editor.browseraddin.PartWindows
import ember.editor.browserhandles.BrowserHandles
import ember.editor.browserinspector.BrowserInspector
import ember.editor.core.*
import ember.editor.document.DocumentProfile
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.format.{CellShading, RowHeight, TableWidth}
import ember.editor.image.{ImageNode, MediaReference, MediaUrlPolicy, PositivePixels}
import ember.editor.input.WriteIntent
import ember.editor.json.{DocumentJson, JsonText}
import ember.editor.ribbon.EditorRibbon
import ember.editor.richtext.ParagraphNode
import ember.editor.table.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** The inspector (`ember-browser-inspector`) for `inspector.spec.mjs`: the document editor with the
  * ribbon, the handles and the shop's add-ins of [[AddInFixtures]], over a document of text, a
  * table of two rows and two columns, a picture and an add-in's part. Only for tests, never
  * published.
  */
@JSExportTopLevel("inspectorFixtures")
object InspectorFixtures:

  private var editor: DocumentEditor = null

  private def document(profile: DocumentProfile): Either[String, Document] =
    def paragraph(name: String, text: String) = Vector(
      ParagraphNode(NodeId(name), Vector(NodeId(s"$name-t"))),
      TextNode(NodeId(s"$name-t"), text)
    )
    def cell(name: String) =
      TableCellNode(NodeId(name), Vector(NodeId(s"$name-p"))) +:
        paragraph(s"$name-p", s"Zelle $name")
    val cells = Vector("c00", "c01", "c10", "c11")
    val nodes = Vector(
      RootNode(NodeId("root"), Vector("p0", "t", "p1", "offers", "p2").map(NodeId(_))),
      TableNode(NodeId("t"), Vector(NodeId("r0"), NodeId("r1")), header = false),
      TableRowNode(NodeId("r0"), cells.take(2).map(NodeId(_))),
      TableRowNode(NodeId("r1"), cells.drop(2).map(NodeId(_))),
      ParagraphNode(NodeId("p1"), Vector(NodeId("picture"))),
      ImageNode(
        NodeId("picture"),
        MediaReference(
          MediaUrlPolicy.default.parse("/media/assets/fixture.png").toOption.get,
          None
        ),
        "Ein Bild",
        None,
        PositivePixels.parse(120),
        PositivePixels.parse(80)
      ),
      AddInFixtures.offers(NodeId("offers"))
    ) ++ paragraph("p0", "Ein Absatz über der Tabelle.") ++
      paragraph("p2", "Und einer am Ende.") ++ cells.flatMap(cell)
    for
      resolved <- ExtensionResolver
        .resolve(profile.extensions(NodeIdGenerator.sequential("g")))
        .left
        .map(_.map(_.render).mkString("; "))
      built <- Document
        .build(resolved.schema, NodeId("root"), nodes)
        .left
        .map(_.map(_.render).mkString("; "))
    yield built

  /** Mounts the editor, with the inspector or, to compare, without. */
  @JSExport
  def mount(container: dom.Element, language: String = "de", inspector: Boolean = true): String =
    dispose()
    val set     = AddInFixtures.addIns("")
    val profile = AddInFixtures.profileOf(set)
    val opened  =
      for
        built <- document(profile)
        json  <- DocumentJson
          .encodeToString(built, profile.json)
          .left
          .map(_.map(_.message).mkString("; "))
        mounted <- DocumentEditor.mount(
          container,
          Some(json),
          DocumentEditorOptions(
            text = ActionText.forLanguage(language),
            view = DocumentViewOption.Flow,
            profile = profile,
            additions = Vector(
              set.editing(PartWindows.none),
              new BrowserHandles(),
              EditorRibbon.addition()
            ) ++ Option.when(inspector)(new BrowserInspector()),
            name = "Seite"
          )
        )
      yield mounted
    opened match
      case Right(mounted) =>
        editor = mounted
        ""
      case Left(error) => error

  @JSExport
  def dispose(): Unit =
    if editor != null then editor.dispose()
    editor = null

  /** Puts the caret into a text. */
  @JSExport
  def caret(id: String, offset: Int): Unit =
    editor.focus()
    editor.session.update(
      _.select(RangeSelection.caret(Point.textBefore(NodeId(id), offset))): Unit
    ): Unit
    editor.selection.write(editor.session.selection, WriteIntent.Explicit): Unit

  /** The selected nodes, or the kind of the selection. */
  @JSExport
  def selection(): String = editor.session.selection match
    case Some(NodeSelection(ids)) => ids.map(_.value).toVector.sorted.mkString(",")
    case Some(_: RangeSelection)  => "range"
    case _                        => ""

  /** The table as the model has it: the cells of its rows, a row's least height in points, a cell's
    * background, the table's width.
    */
  @JSExport
  def table(): js.Any =
    val document = editor.session.document
    Tables.grid(document, NodeId("t")).fold[js.Any](null) { grid =>
      js.Dynamic.literal(
        rows = js.Array(grid.rows.map(row => document.childrenOf(row.id).length)*),
        heights = js.Array(
          grid.rows.map(row =>
            row.format.get(RowHeight).fold(-1.0)(_.height.toEmu.toDouble / Length.PerPoint)
          )*
        ),
        shades = js.Array(
          Vector("c00", "c01", "c10", "c11").map(id =>
            document.node(NodeId(id)) match
              case Some(cell: TableCellNode) =>
                cell.format.get(CellShading).fold("")(_.toString)
              case _ => "gone"
          )*
        ),
        width = grid.table.format.get(TableWidth).fold("")(_.toString)
      )
    }

  /** The picture's alternative text and size. */
  @JSExport
  def picture(): js.Any = editor.session.document.node(NodeId("picture")) match
    case Some(image: ImageNode) =>
      js.Dynamic.literal(alt = image.alt, width = image.width.fold(-1)(_.value))
    case _ => null

  /** The settings of the add-in's part, or nothing once it is deleted. */
  @JSExport
  def part(): String =
    PartNode
      .all(editor.session.document)
      .headOption
      .fold("")(part => JsonText.render(part.payload.settings))

  @JSExport
  def undo(): Unit = editor.history.undo(): Unit

  @JSExport
  def editable(on: Boolean): Unit = editor.editable = on
