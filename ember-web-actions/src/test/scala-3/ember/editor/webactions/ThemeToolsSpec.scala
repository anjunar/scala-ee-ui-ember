package ember.editor.webactions

import ember.editor.actions.{ActionText, DocumentActions, ThemeColours}
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.toolbar.*
import ember.editor.web.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** The tools over a page with the theme of a site's design (3.6): they offer its colours and fonts,
  * and what one chooses follows the theme.
  */
final class ThemeToolsSpec extends AnyFlatSpec with Matchers:

  private val text = ActionText.German

  private final class Page(theme: Option[ThemeNode] = Some(ThemeToolsSpec.theme)):
    val session: EditorSession = WebTestKit.session()
    theme.foreach(exec(session, ThemeExtension.SetTheme, _))
    val actions: DocumentActions = new DocumentActions(session, profile.resolver, text)
    selectAll("h-t")

    def selectAll(run: String): Unit =
      val size = textOf(session.document, NodeId(run)).length
      session
        .update(
          _.select(
            RangeSelection(Point.textBefore(NodeId(run), 0), Point.textBefore(NodeId(run), size))
          ): Unit
        )
        .fold(error => fail(error.render), _ => ())

    private def items = actions.groups.flatMap(_.items)

    def colour: ToolbarValue[Option[Int]] = items.collectFirst {
      case value: ToolbarValue[?] if value.id == "text-color" =>
        value.asInstanceOf[ToolbarValue[Option[Int]]]
    }.get

    def fonts: ToolbarValue[String] = items.collectFirst {
      case value: ToolbarValue[?] if value.id == "font-family" =>
        value.asInstanceOf[ToolbarValue[String]]
    }.get

    def dialog: DialogForm = items
      .collectFirst { case dialog: ToolbarDialog if dialog.id == "font-dialog" => dialog }
      .get
      .form()
      .fold(error => fail(error.render), identity)

    def colourOfText: Option[Color] = session.document
      .subtreeOf(NodeId("h"))
      .flatMap(session.document.node)
      .collect { case run: TextNode => run.marks.get(TextColor.markId) }
      .flatten
      .collectFirst { case TextColor(color) => color }

  "The text colour" should "offer the theme's first, and follow the theme when one of them is chosen" in {
    val page = new Page
    page.colour.suggestions().take(2) shouldBe Vector(Some(0x20201e), Some(0xaf491f))
    page.colour.set(Some(0xaf491f)) shouldBe Right(())
    page.colourOfText shouldBe Some(Color.Rgb(0xaf491f, Some(ThemeColor("accent1"))))
    val other = ThemeToolsSpec.theme.copy(colors = Vector(ThemeSlot("accent1", 0x2f5f9e)))
    exec(page.session, ThemeExtension.SetTheme, other)
    page.colour.state().current shouldBe Some(Some(0x2f5f9e))
    page.dialog.initial("color") shouldBe "#2f5f9e"
  }

  it should "be a colour of its own where no slot has it" in {
    val page = new Page
    page.colour.set(Some(0x123456)) shouldBe Right(())
    page.colourOfText shouldBe Some(Color.rgb(0x123456))
  }

  "The fonts" should "be the theme's, or the usual ones without a theme" in {
    (new Page).fonts.suggestions() should contain allOf ("Inter", "Libre Baskerville")
    (new Page).fonts.suggestions() should not contain "Arial"
    new Page(None).fonts.suggestions() should contain("Arial")
  }

  "The font dialog" should "give a chosen colour of the theme its slot" in {
    val page = new Page
    page.dialog.submit(page.dialog.initial + ("color" -> "#af491f")) shouldBe Right(())
    page.colourOfText.collect { case rgb: Color.Rgb => rgb.theme } shouldBe
      Some(Some(ThemeColor("accent1")))
  }

  "The band's dialog" should "name the theme's colours, and keep the slot of the one that is chosen" in {
    val page = new Page
    val form = () =>
      new WebActions(page.session, text).groups
        .flatMap(_.items)
        .collectFirst { case dialog: ToolbarDialog if dialog.id == "band-setup" => dialog }
        .get
        .form()
        .fold(error => fail(error.render), identity)
    val options = form().sections
      .flatMap(_.fields)
      .collectFirst { case field: FormField.Choice if field.key == "band-fill" => field.options }
      .get
    options.slice(1, 3).map(_.label) shouldBe Vector("Text", "Akzent 1")
    form().submit(
      form().initial ++ Map("band-fill" -> "#af491f", "band-fill-to" -> "none")
    ) shouldBe Right(())
    val fill = ember.editor.section.FirstSectionNode
      .of(page.session.document)
      .flatMap(_.setup.get(BandBackground))
      .flatMap(_.fill)
    fill.flatMap(_.theme) shouldBe Some(ThemeColor("accent1"))
  }

  "The colours of a theme" should "have names in the language of the tools" in {
    ThemeColours.of((new Page).session.document, text) shouldBe
      Vector(0x20201e -> "Text", 0xaf491f -> "Akzent 1")
    ThemeColours.name("accent3", ActionText.English) shouldBe "Accent 3"
    ThemeColours.name("brand", text) shouldBe "brand"
    ThemeNode.slots.map(ThemeColours.name(_, text)).distinct.size shouldBe ThemeNode.slots.size
  }

object ThemeToolsSpec:

  val theme: ThemeNode = ThemeNode(
    colors = Vector(ThemeSlot("text1", 0x20201e), ThemeSlot("accent1", 0xaf491f)),
    fonts = Vector(FontName("Inter"), FontName("Libre Baskerville"))
  )
