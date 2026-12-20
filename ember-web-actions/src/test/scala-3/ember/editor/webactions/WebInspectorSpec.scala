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

  private final class Page:
    val session: EditorSession = WebTestKit.session()
    private val text           = ActionText.forLanguage("de")
    private val web            = new WebAddition()
    val model: InspectorModel  = InspectorSetup.model(
      new EditorParts(
        session,
        new DocumentActions(session, profile.resolver, text),
        text,
        () => true,
        NoShell
      ),
      web.groups(session, text, () => true),
      Vector(web),
      InspectorOptions().withBase(NoBase)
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

    def keys(section: String): Vector[String] = fields(section).map(_.key)

    def labels(section: String): Vector[String] = fields(section).map(_.label)

    def set(section: String, key: String, value: String): Either[EditorError, Unit] =
      fields(section).find(_.key == key).getOrElse(fail(s"no $key in $section")).set(value)

  "The inspector" should "show the looks of a heading and the band it stands in" in {
    val page = new Page
    caret(page.session, "h-t")
    page.sections shouldBe Vector("looks", "band", "band-space", "band-behind")
    page.model.subject shouldBe Some("view_column" -> "Band")
    page.labels("looks") should contain allOf ("Ecken", "Schatten", "Schmucklinie")
  }

  it should "show a detail only where there is something it is a detail of" in {
    val page = new Page
    caret(page.session, "foot-t")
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
    page.sections should contain inOrder ("grid-cell", "grid", "looks", "band")
    page.set("grid", "grid-columns", "1 : 3 : 1") shouldBe Right(())
    page.set("grid-cell", "cell-space", "12") shouldBe Right(())
    val cell = page.session.document
      .node(NodeId("c1"))
      .collect { case cell: TableCellNode => cell.format }
      .getOrElse(fail("no cell"))
    cell.get(CellMargins).map(_.space.top) shouldBe Some(px(12))
    cell.get(Corners) shouldBe Some(Corners(px(8)))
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
