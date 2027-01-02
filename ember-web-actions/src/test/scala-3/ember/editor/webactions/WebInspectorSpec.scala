package ember.editor.webactions

import ember.editor.actions.*
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.table.TableCellNode
import ember.editor.web.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** The inspector's sections about a web page's layout, over the page of [[WebTestKit]]. */
final class WebInspectorSpec extends AnyFlatSpec with Matchers:

  // The module's sections alone: those of every document have tests of their own.
  private object NoBase extends InspectorAddition:
    def inspector(parts: EditorParts): InspectorFragment = new InspectorFragment()

  private object NoShell extends EditorShell:
    def clipboard: Option[ShellClipboard]                      = None
    def canShowPages: Boolean                                  = false
    def showsPages: Boolean                                    = false
    def showPages(on: Boolean): Boolean                        = false
    def zoom: Double                                           = 1
    def setZoom(value: Double): Unit                           = ()
    def zoomToFit(fit: ZoomFit): Unit                          = ()
    def rulerShown: Option[Boolean]                            = None
    def showRuler(on: Boolean): Unit                           = ()
    def print: Option[() => Unit]                              = None
    def choosePicture: Option[PictureChooser]                  = None
    def onPointerSelection(listener: () => Unit): Subscription = Subscription(() => ())
    def focusDocument(): Unit                                  = ()
    def report(error: EditorError): Unit                       = ()

  private final class Page(base: InspectorAddition = NoBase):
    val session: EditorSession = WebTestKit.session()
    private val text           = ActionText.forLanguage("de")
    private val web            = new WebAddition()
    private val actions        = new DocumentActions(session, profile.resolver, text)
    val model: InspectorModel  = InspectorSetup.model(
      new EditorParts(
        session,
        actions,
        text,
        () => true,
        NoShell
      ),
      actions.groups ++ web.groups(session, text, () => true),
      Vector(web),
      InspectorOptions().withBase(base)
    )

    def sections: Vector[String] =
      model.refresh()
      model.showing.map(_.id)

    private def fields(section: String): Vector[InspectorField] =
      model.refresh()
      model.showing.filter(_.id == section).flatMap(_.lines).flatMap {
        case fields: BoundLine.Fields => fields.fields
        case _                        => Vector.empty
      }

    def structure: DocumentStructure = model.structure.getOrElse(fail("no structure"))

    /** Chooses the level the chip of this name stands for. */
    def choose(chip: String): Unit =
      val (level, _) =
        structure.near
          .find(_._2 == chip)
          .getOrElse(fail(s"no $chip among ${structure.near.map(_._2)}"))
      structure.choose(level) shouldBe Right(()): Unit

    def buttons(section: String): Vector[String] =
      model.showing.filter(_.id == section).flatMap(_.lines).flatMap {
        case buttons: BoundLine.Buttons => buttons.buttons.map(_.label)
        case _                          => Vector.empty
      }

    def keys(section: String): Vector[String] = fields(section).map(_.key)

    def labels(section: String): Vector[String] = fields(section).map(_.label)

    def set(section: String, key: String, value: String): Either[EditorError, Unit] =
      fields(section).find(_.key == key).getOrElse(fail(s"no $key in $section")).set(value)

  "The inspector" should "show the looks of a heading, and the band around it once it is chosen" in {
    val page = new Page
    caret(page.session, "h-t")
    page.sections shouldBe Vector("looks")
    page.model.subject shouldBe None
    page.labels("looks") should contain allOf ("Ecken", "Schatten", "Schmucklinie")
    page.choose("Band")
    page.sections shouldBe Vector("band", "band-space", "band-behind")
    page.model.subject shouldBe Some("view_column" -> "Band „Kopf“ · 1 von 3")
    page.choose("Überschrift")
    page.sections shouldBe Vector("looks")
  }

  it should "show the fields of one level at a time, those of a table's dialog among them" in {
    val page = new Page(DocumentInspector.word)
    caret(page.session, "c1-p-t")
    page.sections shouldBe Vector("text", "paragraph", "looks")
    page.choose("Zelle")
    page.sections shouldBe Vector("grid-cell", "table-grid")
    page.keys("grid-cell") shouldBe Vector(
      "cell-vertical",
      "cell-fill",
      "cell-space",
      "looks-corners",
      "looks-shadow"
    )
    page.model.subject shouldBe Some("table_edit" -> "Zelle 2 · 2 von 3")
    page.choose("Raster")
    page.sections shouldBe Vector("grid", "grid-format", "grid-lines", "grid-cells")
    page.model.subject shouldBe Some("table" -> "Raster · 3 Spalten")
    page.labels("grid").take(2) shouldBe Vector("Als Raster zeigen", "Anteile der Spalten")
    page.buttons("grid-format") shouldBe Vector("Raster löschen")
    page.buttons("grid-lines") should have size 4
    page.choose("Band")
    page.sections shouldBe Vector("band", "band-space", "band-behind")
  }

  it should "call a table that is no grid one, with the fields of a table" in {
    val page = new Page(DocumentInspector.word)
    caret(page.session, "c1-p-t")
    page.choose("Raster")
    page.set("grid", "grid-on", "false") shouldBe Right(())
    page.structure.near.map(_._2) shouldBe Vector("Absatz", "Zelle", "Tabelle", "Band")
    page.sections shouldBe Vector("table", "grid", "grid-lines", "grid-cells")
    page.choose("Zelle")
    page.sections shouldBe Vector("table-grid", "table-cell", "table-row-column", "cell-looks")
  }

  it should "change every cell of a chosen grid, and the grid stays chosen" in {
    val page = new Page
    caret(page.session, "c1-p-t")
    page.choose("Raster")
    page.set("grid-cells", "cell-space", "12") shouldBe Right(())
    Vector("c0", "c1", "c2").map(id =>
      page.session.document.node(NodeId(id)).collect { case cell: TableCellNode =>
        cell.format.get(CellMargins).map(_.space.top)
      }
    ) shouldBe Vector.fill(3)(Some(Some(px(12))))
    page.structure.path.chosen.map(_.kind) shouldBe Some(LevelKind.Grid)
  }

  it should "show a detail only where there is something it is a detail of" in {
    val page = new Page
    caret(page.session, "foot-t")
    page.choose("Band")
    page.keys("band-behind") shouldBe Vector("band-fill", "band-picture")
    page.keys("band") should not contain "band-own-width"
    page.set("band-behind", "band-fill", "#0070c0") shouldBe Right(())
    page.keys("band-behind") shouldBe Vector("band-fill", "band-fill-to", "band-picture")
    page.set("band-behind", "band-picture", "/media/foot.png") shouldBe Right(())
    page.keys("band-behind") should contain allOf ("band-focus", "band-area", "band-dimmed")
    page.keys("band-behind") should not contain "band-area-size"
    page.set("band", "band-content", "own") shouldBe Right(())
    page.keys("band") should contain("band-own-width")
    page.set("band", "band-own-width", "640") shouldBe Right(())
    page.model.refresh()
    page.keys("band") should contain("band-own-width")
  }

  it should "change the grid and the cell at the caret, each field alone" in {
    val page = new Page
    caret(page.session, "c1-p-t")
    page.choose("Raster")
    page.set("grid", "grid-columns", "1 : 3 : 1") shouldBe Right(())
    page.choose("Zelle")
    page.set("grid-cell", "cell-space", "12") shouldBe Right(())
    val cell = page.session.document
      .node(NodeId("c1"))
      .collect { case cell: TableCellNode => cell.format }
      .getOrElse(fail("no cell"))
    cell.get(CellMargins).map(_.space.top) shouldBe Some(px(12))
    cell.get(Corners) shouldBe Some(Corners(px(8)))
    page.choose("Raster")
    page.keys("grid") should contain("grid-row-gap")
    page.set("grid", "grid-on", "false") shouldBe Right(())
    page.keys("grid") shouldBe Vector("grid-on", "grid-columns")
  }

  it should "show a picture's looks, and not a paragraph's" in {
    val page = new Page
    page.session.update(_.setSelection(Some(NodeSelection(Set(NodeId("pic"))))): Unit): Unit
    page.sections.take(1) shouldBe Vector("looks-picture")
    page.sections should not contain "looks"
    page.keys("looks-picture") should contain("looks-cut")
    page.keys("looks-picture") should not contain "looks-cut-focus"
    page.set("looks-picture", "looks-cut", "16 : 9") shouldBe Right(())
    page.keys("looks-picture") should contain("looks-cut-focus")
  }
