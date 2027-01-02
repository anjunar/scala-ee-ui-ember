package ember.editor.actions

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.image.*
import ember.editor.ribbon.{Ribbon, RibbonFragment}
import ember.editor.table.*
import ember.editor.toolbar.*
import org.scalatest.funsuite.AnyFunSuite

/** The inspector without a browser: which sections a selection shows, what their fields say, and
  * that a change of one of them is taken over at once, as one step of the history.
  */
final class InspectorSpec extends AnyFunSuite:

  private val done: Either[EditorError, Unit] = Right(())

  private def inspector(
      fixture: RibbonFixture,
      options: InspectorOptions = InspectorOptions(),
      additions: Vector[EditorAddition] = Vector.empty
  ): InspectorModel =
    InspectorSetup.model(fixture.parts, fixture.actions.groups, additions, options)

  private def ids(model: InspectorModel): Vector[String] = model.showing.map(_.id)

  private def labels(model: InspectorModel, section: String): Vector[String] =
    model.showing.filter(_.id == section).flatMap(_.lines).flatMap {
      case buttons: BoundLine.Buttons => buttons.buttons.map(_.label)
      case toggles: BoundLine.Toggles => Vector(toggles.label)
      case fields: BoundLine.Fields   => fields.fields.map(_.label)
    }

  private def field(model: InspectorModel, key: String): InspectorField =
    model.refresh()
    model.showing
      .flatMap(_.lines)
      .collect { case fields: BoundLine.Fields => fields.fields }
      .flatten
      .find(_.key == key)
      .getOrElse(fail(s"no field $key"))

  private def value(model: InspectorModel, key: String): String = field(model, key).value

  private def set(model: InspectorModel, key: String, value: String): Either[EditorError, Unit] =
    field(model, key).set(value)

  private def table(): RibbonFixture =
    val fixture = RibbonFixture("Vorher")
    fixture.caret("t0", 6)
    assert(fixture.press("insert-table") == done)
    fixture.caretIn(fixture.grid.cellAt(2, 1).get.id)
    fixture

  test("A caret in text shows the text and the paragraph, named by its style"):
    val fixture = RibbonFixture("Hallo Welt")
    fixture.caret("t0", 2)
    val model = inspector(fixture)
    assert(ids(model) == Vector("text", "paragraph"))
    assert(model.subject.map(_._2).contains("Standard"))
    assert(labels(model, "paragraph").take(3) == Vector("Formatvorlage", "Ausrichtung", "Liste"))
    fixture.select(("t0", 0), ("t0", 5))
    assert(model.subject.map(_._2).contains("Ausgewählter Text"))

  test("A caret in a table shows the table first, and where it is"):
    val fixture = table()
    val model   = inspector(fixture)
    assert(
      ids(model) == Vector(
        "table-grid",
        "table-cell",
        "table-row-column",
        "table",
        "text",
        "paragraph"
      )
    )
    assert(model.subject.contains("table" -> "Tabelle, Zeile 3, Spalte 2"))
    assert(
      labels(model, "table-grid") == Vector(
        "Zeile darüber",
        "Zeile darunter",
        "Spalte links",
        "Spalte rechts",
        "Zeile löschen",
        "Spalte löschen"
      )
    )
    assert(
      labels(model, "table-cell") == Vector(
        "Ausrichtung",
        "Hintergrund",
        "Zellen verbinden",
        "Zelle teilen"
      )
    )

  test("Selected cells are named by their rows and columns"):
    val fixture = table()
    val grid    = fixture.grid
    fixture.session.update(
      _.setSelection(
        Some(TableSelection(grid.table.id, grid.cellAt(0, 0).get.id, grid.cellAt(1, 2).get.id))
      ): Unit
    ): Unit
    assert(inspector(fixture).subject.map(_._2).contains("Tabelle, Zeilen 1–2, Spalten 1–3"))

  test("A field of a dialog is taken over at once, as one step of the history"):
    val fixture = table()
    val model   = inspector(fixture)
    assert(value(model, "cell-vertical") == "top")
    assert(set(model, "cell-vertical", "center") == done)
    assert(value(model, "cell-vertical") == "center")
    val cell = fixture.grid.cellAt(2, 1).get
    assert(cell.format.get(CellVerticalAlignment).map(_.align).contains(VerticalAlign.Center))
    fixture.undo()
    assert(value(model, "cell-vertical") == "top")

  test("The cell's colour goes in and out again"):
    val fixture = table()
    val model   = inspector(fixture)
    def shading = fixture.grid.cellAt(2, 1).get.format.get(CellShading).map(_.fill)
    assert(value(model, "cell-shading") == "none")
    assert(set(model, "cell-shading", "#ffc000") == done)
    assert(shading.collect { case rgb: Color.Rgb => rgb.value }.contains(0xffc000))
    assert(value(model, "cell-shading") == "#ffc000")
    assert(set(model, "cell-shading", "none") == done)
    assert(shading.isEmpty)

  test("What a dialog refuses stays in its field with the reason, and the document as it was"):
    val fixture = table()
    val model   = inspector(fixture)
    val before  = fixture.session.document
    assert(set(model, "row-height", "hoch").isLeft)
    assert(fixture.session.document eq before)
    assert(value(model, "row-height") == "hoch")
    assert(field(model, "row-height").problem.exists(_.contains("keine gültige Maßangabe")))
    assert(set(model, "row-height", "1,5") == done)
    assert(field(model, "row-height").problem.isEmpty)
    assert(value(model, "row-height") == "1,5 cm")

  test("A choice the document has no place for yet counts with the value that gives it one"):
    val fixture = table()
    val model   = inspector(fixture)
    assert(set(model, "row-rule", "exactly") == done)
    assert(value(model, "row-rule") == "exactly")
    assert(set(model, "row-height", "2") == done)
    val row = fixture.grid.rows(2)
    assert(row.format.get(RowHeight).map(_.rule).contains(HeightRule.Exactly))

  test("Another selection lets go of what was refused, the inspector's own change does not"):
    val fixture = table()
    val model   = inspector(fixture)
    fixture.session.onCommit(_ => model.changed()): Unit
    assert(set(model, "row-height", "hoch").isLeft)
    assert(set(model, "row-rule", "exactly") == done)
    assert(set(model, "cell-vertical", "bottom") == done)
    assert(value(model, "row-height") == "hoch")
    assert(value(model, "row-rule") == "exactly")
    fixture.caretIn(fixture.grid.cellAt(0, 0).get.id)
    assert(value(model, "row-height") == "")
    assert(value(model, "row-rule") == "at-least")
    assert(field(model, "row-height").problem.isEmpty)

  test("A refused value is tried again once another field made room for it"):
    var there = Map("first" -> "", "second" -> "")
    val live  = new LiveForm(() =>
      Right(
        DialogForm(
          "Form",
          Vector(
            FormSection(
              "",
              there.toVector.sorted.map((key, value) => FormField.Text(key, key, value))
            )
          ),
          values =>
            if values("second").nonEmpty && values("first").isEmpty then
              Left(ToolbarFailure("first is missing"))
            else
              there = values
              Right(())
        )
      )
    )
    assert(live.set("second", "2").isLeft)
    assert(there("second") == "")
    assert(live.set("first", "1") == done)
    assert(there == Map("first" -> "1", "second" -> "2"))
    assert(live.problem("second").isEmpty)

  test("A picture that is selected shows its sections and not the text's"):
    val fixture = RibbonFixture("Hallo")
    fixture.caret("t0", 5)
    assert(
      fixture.submit(
        "picture-url",
        "picture-address" -> "https://example.org/a.png",
        "picture-alt"     -> "Ein Bild"
      ) == done
    )
    val picture = fixture.nodes[ImageNode].head
    fixture.session.update(_.setSelection(Some(NodeSelection(Set(picture.id)))): Unit): Unit
    val model = inspector(fixture)
    assert(ids(model) == Vector("picture", "picture-size"))
    assert(model.subject.contains("image" -> "Bild"))
    assert(value(model, "picture-alt") == "Ein Bild")
    assert(set(model, "picture-alt", "Ein anderes") == done)
    assert(fixture.nodes[ImageNode].head.alt == "Ein anderes")

  test("A link is edited where the caret is in one"):
    val fixture = RibbonFixture("Hallo Welt")
    fixture.select(("t0", 0), ("t0", 5))
    assert(fixture.submit("link", "link-address" -> "www.example.org") == done)
    val run = fixture.runs("p0").find(_.text == "Hallo").get
    fixture.caret(run.id.value, 2)
    val model = inspector(fixture)
    assert(ids(model) == Vector("link", "text", "paragraph"))
    assert(value(model, "link-address") == "https://www.example.org")
    assert(set(model, "link-address", "/preise") == done)
    assert(value(model, "link-address") == "/preise")
    assert(set(model, "link-address", "").isLeft)
    assert(value(model, "link-address") == "")

  test("What an application hides is left out, and a section with nothing left"):
    val fixture = table()
    val model   = inspector(
      fixture,
      InspectorOptions().withHidden("table-grid", "row-rule", "row-break", "merge-cells", "text")
    )
    assert(ids(model) == Vector("table-cell", "table-row-column", "table", "paragraph"))
    assert(labels(model, "table-row-column") == Vector("Zeilenhöhe", "Spaltenbreite"))
    assert(!labels(model, "table-cell").contains("Zellen verbinden"))

  test("An addition brings its sections between the editor's, and its words"):
    object Notes extends EditorAddition with RibbonAddition with InspectorAddition:
      override def ribbonItems(parts: EditorParts): Vector[ToolbarItem] =
        Vector(
          ToolbarAction("note", parts.text("note"), () => CommandState(true), () => Right(()))
        )
      override def ribbonTexts(language: String): Map[String, String]    = Map("note" -> "Notiz…")
      override def inspectorTexts(language: String): Map[String, String] =
        Map("notes" -> "Notizen")
      def ribbon(parts: EditorParts): RibbonFragment       = new RibbonFragment()
      def inspector(parts: EditorParts): InspectorFragment =
        new InspectorFragment()
          .withSections(
            InspectorSection("notes", parts.text("notes"), InspectorOrder.Table + 10)(
              InspectorLine.buttons("note", "nothing")
            ),
            InspectorSection("empty", "Empty", 0)(InspectorLine.value("nothing"))
          )
          .withSubject(new InspectorSubject(0, "notes", () => Some("Alles")))
    val fixture = RibbonFixture("Hallo")
    fixture.caret("t0", 0)
    val model = inspector(fixture, additions = Vector(Notes))
    assert(ids(model) == Vector("notes", "text", "paragraph"))
    assert(labels(model, "notes") == Vector("Notiz"))
    assert(model.subject.contains("notes" -> "Alles"))

  test("In a document with levels the sections are those of the chosen one"):
    final class Level(val kind: String) extends StructureLevel:
      def key: String                    = kind
      def icon: String                   = "table"
      def title: String                  = kind
      def detail: Option[String]         = None
      def subject: String                = s"Chosen: $kind"
      def mark: Option[(String, String)] = None
    val levels = Vector(LevelKind.Table, LevelKind.Cell, LevelKind.Content).map(new Level(_))
    var at     = 2
    object Levels extends EditorAddition with StructureAddition:
      def structure(session: EditorSession, text: ActionText, available: () => Boolean) =
        new DocumentStructure:
          def path: StructurePath                                  = new StructurePath(levels, at)
          def all: Vector[StructureLevel]                          = levels.init
          def parts(level: StructureLevel): Vector[StructureLevel] = Vector.empty
          def near: Vector[(StructureLevel, String)]               = Vector.empty
          def choose(level: StructureLevel): Either[EditorError, Unit] = Right(())
          def outward(): Either[UpdateError, DispatchOutcome]          =
            session.dispatch(EditorCommand.unit("none"), ())
          def inward(): Either[UpdateError, DispatchOutcome]  = outward()
          def outlined: Boolean                               = false
          def outline(on: Boolean): Either[EditorError, Unit] = Right(())
          def pathLabel: String                               = ""
          def outlineLabel: String                            = ""
    val fixture = table()
    assert(ids(inspector(fixture)).contains("table-grid"))
    val model = inspector(fixture, additions = Vector(Levels))
    assert(ids(model) == Vector("text", "paragraph"))
    assert(model.subject.contains("format_paragraph" -> "Standard"))
    at = 1
    assert(ids(model) == Vector("table-grid", "table-cell", "table-row-column"))
    assert(model.subject.contains("table" -> "Chosen: cell"))
    at = 0
    assert(ids(model) == Vector("table"))

  test("Nothing it offers is enabled while the editor takes no command"):
    val fixture = table()
    val model   = inspector(fixture)
    fixture.on = false
    model.showing.flatMap(_.lines).foreach {
      case line: BoundLine.Buttons => line.buttons.foreach(b => assert(!b.state.enabled, b.id))
      case line: BoundLine.Toggles => line.toggles.foreach(b => assert(!b.state.enabled, b.id))
      case _: BoundLine.Fields     => ()
    }
    val before = fixture.session.document
    assert(set(model, "table-width", "50 %").isLeft)
    assert(fixture.session.document eq before)

  test("Every word is there in both languages"):
    assert(InspectorText.English.keySet == InspectorText.German.keySet)
    val english = new RibbonFixture(ActionText.English, Vector("Hello"))
    english.caret("t0", 0)
    assert(inspector(english).subject.map(_._2).contains("Normal"))

  test("The state survives a storage, and a later version's parts"):
    val state = new InspectorState()
      .withShown(Some(false))
      .withSection("table", open = false)
      .withSection("text", open = true)
    assert(InspectorState.decode(state.encode).contains(state))
    assert(InspectorState.decode(state.encode + " ?new").contains(state))
    assert(InspectorState.decode("").isEmpty)
    assert(InspectorState.decode(new InspectorState().encode).contains(new InspectorState()))
