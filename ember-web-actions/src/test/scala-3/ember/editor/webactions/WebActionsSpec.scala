package ember.editor.webactions

import ember.editor.actions.ActionText
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.history.HistoryCommands
import ember.editor.image.MediaReference
import ember.editor.richtext.*
import ember.editor.section.*
import ember.editor.table.{TableCellNode, TableNode}
import ember.editor.toolbar.*
import ember.editor.web.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** The Layout tab's items and dialogs over a page of three bands, the one of [[WebTestKit]]. */
final class WebActionsSpec extends AnyFlatSpec with Matchers:

  private final class Page:
    val session: EditorSession     = WebTestKit.session()
    val items: Vector[ToolbarItem] =
      new WebActions(session, ActionText.forLanguage("de")).groups.flatMap(_.items)

    def form(id: String): DialogForm =
      items
        .collectFirst { case item: ToolbarDialog if item.id == id => item }
        .getOrElse(fail(id))
        .form()
        .fold(error => fail(error.render), identity)

    def submit(id: String, values: (String, String)*): Either[EditorError, Unit] =
      val shown = form(id)
      values.foreach((key, _) => shown.initial.keySet should contain(key))
      shown.submit(shown.initial ++ values)

    def refused(id: String, values: (String, String)*): String =
      submit(id, values*).fold(_.message, _ => fail("taken"))

    def setup(index: Int): FormatSet =
      Sections
        .of(session.document)(index)
        .node
        .flatMap(session.document.node)
        .collect { case node: SectionSetupNode => node.setup }
        .getOrElse(FormatSet.empty)

    def format(node: String): FormatSet = session.document.node(NodeId(node)) match
      case Some(found: FormattedNode) => found.format
      case _                          => fail(node)

    def enabled(id: String): Boolean = items
      .collectFirst {
        case item: ToolbarAction if item.id == id => item.state().enabled
        case item: ToolbarDialog if item.id == id => item.state().enabled
        case item: ToolbarGrid if item.id == id   => item.state().enabled
      }
      .getOrElse(fail(id))

    def run(id: String): Either[EditorError, Unit] =
      items
        .collectFirst { case item: ToolbarAction if item.id == id => item.activate() }
        .getOrElse(fail(id))

  private def starts(page: Page): Vector[String] = bands(page.session.document).map(_.take(5))

  "The band's dialog" should "show what the band says, and change nothing when it is left as it is" in {
    val page = new Page
    caret(page.session, "h-t")
    page.form("band-setup").initial should contain allOf (
      "band-role"        -> "header",
      "band-content"     -> "site",
      "band-height"      -> "60 %",
      "band-align"       -> "center",
      "band-sticky"      -> "none",
      "band-space-top"   -> "32 px",
      "band-space-start" -> "",
      "band-fill"        -> "#102030",
      "band-fill-to"     -> "#ffffff",
      "band-angle"       -> "90",
      "band-picture"     -> "/media/hero.jpg",
      "band-focus"       -> "top",
      "band-dimmed"      -> "40 %"
    )
    page.submit("band-setup") shouldBe Right(())
    page.setup(0) shouldBe hero
  }

  it should "change the band at the caret, and take away what is emptied" in {
    val page = new Page
    caret(page.session, "foot-t")
    page.submit(
      "band-setup",
      "band-role"      -> "none",
      "band-anchor"    -> " #fuss ",
      "band-content"   -> "own",
      "band-own-width" -> "640",
      "band-height"    -> "",
      "band-sticky"    -> "none",
      "band-space-top" -> "1,5 px",
      "band-fill"      -> "#0070c0",
      "band-picture"   -> "/media/foot.png"
    ) shouldBe Right(())
    page.setup(2) shouldBe FormatSet.of(
      SectionBreak(SectionStart.Continuous),
      BandAnchor("fuss"),
      BandWidth.limited(px(640)),
      BandPadding(top = Length.ofUnits(1.5, Length.PerPixel).get),
      BandBackground(
        Some(Color.rgb(0x0070c0)),
        None,
        Some(BandPicture(MediaReference(media("/media/foot.png"), None)))
      )
    )
    // The bands beside it say what they said.
    page.setup(0) shouldBe hero
    page.setup(1) shouldBe mainBand
    page.session.dispatch(HistoryCommands.Undo)
    page.setup(2) shouldBe footer
  }

  it should "say what cannot be read" in {
    val page = new Page
    caret(page.session, "foot-t")
    page.refused("band-setup", "band-height" -> "hoch") should include("Mindesthöhe")
    page.refused("band-setup", "band-anchor" -> "unser Fuß") should include("unser Fuß")
    page.refused("band-setup", "band-dimmed" -> "200") should include("Abgedunkelt")
    page.refused("band-setup", "band-picture" -> "javascript:alert(1)") should include(
      "javascript:alert(1)"
    )
    page.refused(
      "band-setup",
      "band-fill-to" -> "#ffffff"
    ) shouldBe "Ein Verlauf braucht eine erste Farbe."
    page.refused("band-setup", "band-own-width" -> "-3") should include("Eigene Breite")
    page.setup(2) shouldBe footer
  }

  "The bands' items" should "be there where they do something" in {
    val page = new Page
    caret(page.session, "h-t")
    Vector("band-up", "band-down", "band-delete")
      .map(page.enabled) shouldBe Vector(false, true, true)
    page.run("band-down") shouldBe Right(())
    Vector("band-up", "band-down").map(page.enabled) shouldBe Vector(true, true)
    starts(page) shouldBe Vector("EinsZ", "Willk", "Impre")
    page.run("band-insert") shouldBe Right(())
    starts(page) shouldBe Vector("EinsZ", "Willk", "", "Impre")
    page.run("band-delete") shouldBe Right(())
    starts(page) shouldBe Vector("EinsZ", "Willk", "Impre")
  }

  "The grid's dialog" should "share the width out and look after the cells" in {
    val page = new Page
    caret(page.session, "c1-p-t")
    page.form("grid-setup").initial should contain allOf (
      "grid-on"         -> "true",
      "grid-columns"    -> "1 : 2 : 1",
      "grid-column-gap" -> "30 px",
      "grid-row-gap"    -> "20 px",
      "cell-fill"       -> "#eeeeee",
      "looks-corners"   -> "8 px",
      "looks-shadow"    -> "low"
    )
    page.submit(
      "grid-setup",
      "grid-columns"    -> "2 1 1",
      "grid-column-gap" -> "0",
      "cell-space"      -> "12",
      "looks-shadow"    -> "none"
    ) shouldBe Right(())
    page.format("grid").get(GridLayout) shouldBe Some(GridLayout(Length.zero, px(20)))
    page.form("grid-setup").initial("grid-columns") shouldBe "2 : 1 : 1"
    page.format("c1") shouldBe FormatSet.of(
      CellShading(Color.rgb(0xeeeeee)),
      Corners(px(8)),
      CellMargins(CellSpace(px(12), px(12), px(12), px(12)))
    )
    page.refused("grid-setup", "grid-columns" -> "1 : 2") shouldBe
      "Die Spalten brauchen 3 Zahlen, zum Beispiel 1 : 2 : 1."
    page.submit("grid-setup", "grid-on" -> "false") shouldBe Right(())
    page.format("grid").contains(GridLayout.propertyId) shouldBe false
  }

  "A grid" should "be inserted with as many columns as chosen" in {
    val page = new Page
    caret(page.session, "foot-t")
    page.enabled("grid-setup") shouldBe false
    page.items.collectFirst { case item: ToolbarGrid => item.choose(2, 4) } shouldBe Some(Right(()))
    page.enabled("grid-setup") shouldBe true
    val nodes = page.session.document.nodes.toVector
    nodes.collect {
      case table: TableNode if table.id != NodeId("grid") => table.format.get(GridLayout)
    } shouldBe
      Vector(Some(GridLayout()))
    nodes.count(_.isInstanceOf[TableCellNode]) shouldBe 3 + 8
  }

  "The looks" should "change what was changed in the dialog, on each paragraph" in {
    val page = new Page
    page.session.update(
      _.select(
        RangeSelection(Point.textBefore(NodeId("h-t"), 0), Point.textBefore(NodeId("cta-t"), 2))
      ): Unit
    )
    page.submit(
      "looks-setup",
      "looks-corners" -> "4",
      "looks-shadow"  -> "high",
      "looks-fold"    -> "closed"
    ) shouldBe
      Right(())
    page.format("h") shouldBe FormatSet.of(Corners(px(4)), Shadow(ShadowDepth.High), Collapsible())
    page.format("cta") shouldBe
      FormatSet.of(Alignment(Align.Center), button, Corners(px(4)), Shadow(ShadowDepth.High))
    page.session.dispatch(HistoryCommands.Undo)
    page.format("h") shouldBe FormatSet.empty
  }

  it should "make links buttons whose text can be read" in {
    val page = new Page
    caret(page.session, "foot-t")
    page.submit(
      "looks-setup",
      "looks-button"      -> "true",
      "looks-button-fill" -> "#002060"
    ) shouldBe Right(())
    page.format("foot").get(ButtonLinks) shouldBe Some(
      ButtonLinks(Some(Color.rgb(0x002060)), Color.rgb(0xffffff))
    )
    page.submit("looks-setup", "looks-button-fill" -> "none") shouldBe Right(())
    page.format("foot").get(ButtonLinks).map(_.fill) shouldBe Some(None)
    page.submit("looks-setup", "looks-button" -> "false", "looks-width" -> "20 cm") shouldBe Right(
      ()
    )
    page.format("foot").properties.map(_.propertyId) shouldBe Vector(MaxWidth.propertyId)
  }

  it should "be a picture's, without links" in {
    val page = new Page
    page.session.update(_.select(NodeSelection(Set(NodeId("pic")))): Unit)
    page.form("looks-setup").initial.keySet should contain noneOf ("looks-button", "looks-fold")
    page.submit("looks-setup", "looks-corners" -> "", "looks-width" -> "300") shouldBe Right(())
    page.format("pic") shouldBe FormatSet.of(MaxWidth(px(300)))
  }

  "Every word" should "be there in both languages" in {
    WebText.forLanguage("de-DE").keySet shouldBe WebText.forLanguage("en").keySet
    val page = new Page
    caret(page.session, "h-t")
    val bandsAndLooks = Vector("band-setup", "looks-setup").map(page.form)
    caret(page.session, "c1-p-t")
    val labels =
      page.items.map(_.label) ++ (bandsAndLooks :+ page.form("grid-setup")).flatMap(form =>
        form.title +: form.sections.flatMap(section =>
          section.label +: section.fields.flatMap {
            case FormField.Choice(_, label, options, _) => label +: options.map(_.label)
            case field                                  => Vector(field.label)
          }
        )
      )
    // A label without a word is its key.
    labels.filter(_.matches("[a-z]+(-[a-z0-9]+)+")) shouldBe empty
  }
