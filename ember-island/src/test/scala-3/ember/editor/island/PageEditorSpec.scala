package ember.editor.island

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.component.AbstractComponent
import ember.editor.addin.PartPayload
import ember.editor.browseraddin.*
import ember.editor.core.*
import ember.editor.ribbon.RibbonTheme
import ember.editor.sdt.RegionKey
import ember.editor.web.WebPiece
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.collection.mutable

/** The page's half of the editor, without a browser: on the JVM as a page on a server has it, and
  * in JavaScript as a page in the browser does. What the browser's half does with it is
  * `ember-integration`'s (`island.spec.mjs`).
  */
final class PageEditorSpec extends AnyFlatSpec with Matchers:
  import PageOnAServer.{Content, Stand, documents, tea}
  import Protocol.*

  private val coffee = PartPayload.of(CardParts.CardPart, Card("Coffee", 1))

  private def selected(page: PageOnAServer, node: String): Unit =
    page.says(Names.Placed, obj("part" -> node, "region" -> "offers"))

  private def fill(page: PageOnAServer, turn: Int, node: String, values: (String, String)*): Unit =
    page.says(
      Names.Settings,
      obj("turn" -> turn, "node" -> node, "values" -> obj(values*))
    )

  "A page" should "give the element its document, and what the editor is made with" in {
    val page = PageOnAServer(PageEditorOptions(label = "Seite", language = "de"))
    page.element.attribute("name") shouldBe Some("content")
    documents.read(page.holds) shouldBe Right(PageOnAServer.page(new Content))
    page.editor.document.get shouldBe documents.read(page.holds)
    val setup = Setup.read(page.gives(Names.Setup))
    (setup.label, setup.language) shouldBe ("Seite", "de")
    setup.parts.map(part => part.start.key.value -> part.form) shouldBe Vector(
      "cards.card"   -> Setup.FormKind.Fields,
      "cards.price"  -> Setup.FormKind.None,
      "cards.broken" -> Setup.FormKind.None,
      "cards.silent" -> Setup.FormKind.None,
      "fair.stand"   -> Setup.FormKind.Window
    )
    page.element.property[String](Names.Theme) shouldBe Some(RibbonTheme.Auto.key)
  }

  it should "show what the parts look like beside the element, for the editor alone" in {
    val page = PageOnAServer()
    page.previews.keySet shouldBe Set("card", "stand")
    page.previews("card") should include("Tea x2")
    page.previews("stand") should include("Stand B7")
    page.html should include("""data-ember-previews="" hidden="" inert=""""")
  }

  it should "show another preview for other settings, and leave the others as they are" in {
    val page   = PageOnAServer()
    val before = page.previewed
    page.writes(PageOnAServer.page(new Content(card = coffee, words = "Guten Tag")), Names.Parts)
    page.previews("card") should include("Coffee x1")
    page.previewed("card") should not be theSameInstanceAs(before("card"))
    page.previewed("stand") should be theSameInstanceAs before("stand")
    page.writes(PageOnAServer.page(new Content(stand = None)), Names.Parts)
    page.previews.keySet shouldBe Set("card")
  }

  it should "live with a part that cannot be shown" in {
    val page = PageOnAServer(content =
      _ => PageOnAServer.page(new Content(card = PartPayload.of(CardParts.Broken)))
    )
    page.previews("stand") should include("Stand B7")
    page.errors.map(_._2) should contain("broken on purpose")
  }

  it should "have the document with everything the editor says" in {
    val page  = PageOnAServer()
    val other = PageOnAServer.page(new Content(words = "Guten Tag"))
    page.holds = documents.write(other)
    page.editor.document.get should not be Right(other)
    selected(page, "card")
    page.editor.document.get shouldBe Right(other)
    page.editor.control.dirtyProperty.get shouldBe true
  }

  it should "say what is wrong with a value that is no document, and keep it" in {
    val page = PageOnAServer()
    page.holds = "{\"nodes\":7}"
    page.says("change")
    page.editor.document.get.isLeft shouldBe true
    page.editor.control.value.get shouldBe page.holds
    // The author may undo it: the parts stay.
    page.previews.keySet shouldBe Set("card", "stand")
    page.writes(PageOnAServer.page(new Content))
    page.editor.document.get.isRight shouldBe true
  }

  it should "take an empty value for a page in which nothing has been written" in {
    val page = PageOnAServer()
    page.editor.control.value.set("")
    page.settle()
    page.editor.document.get shouldBe Right(documents.empty)
    page.previews shouldBe empty
  }

  it should "leave a document alone that nobody may change" in {
    val page = PageOnAServer()
    page.editor.control.editable = false
    val before = page.editor.document.get
    page.writes(PageOnAServer.page(new Content(words = "Guten Tag")))
    selected(page, "card")
    page.editor.document.get shouldBe before
  }

  // -----------------------------------------------------------------------------------------------

  "The settings of a selected part" should "go to the editor as fields" in {
    val page = PageOnAServer()
    page.form shouldBe None
    selected(page, "card")
    page.editor.part.get.map(_.payload) shouldBe Some(tea)
    page.editor.region.get shouldBe Some(RegionKey("offers"))
    val form = page.form.get
    (form.node, form.payload) shouldBe (NodeId("card"), tea)
    form.sections.flatMap(_.fields).map(field => field.key -> field.value) shouldBe
      Vector("title" -> "Tea", "count" -> "2")
    // A part with a form of another kind has none there.
    selected(page, "stand")
    page.form shouldBe None
    page.editor.part.get.map(_.payload.key) shouldBe Some(Stand.key)
  }

  they should "be read and checked by the part" in {
    val page = PageOnAServer()
    selected(page, "card")
    fill(page, 1, "card", "title" -> "Coffee", "count" -> "1")
    page.answer shouldBe Some(Answered(1, Right(coffee)))
    fill(page, 2, "card", "title" -> "Coffee", "count" -> "many")
    page.answer shouldBe Some(Answered(2, Left("The count is a number.")))
    fill(page, 3, "card", "title" -> "", "count" -> "1")
    page.answer shouldBe Some(Answered(3, Left("Give the card a title.")))
    // The editor puts them into the document, not the page.
    page.editor.document.get shouldBe Right(PageOnAServer.page(new Content))
  }

  they should "not be answered for what is no part of the document, or has no fields" in {
    val page = PageOnAServer()
    Vector("p", "nowhere", "stand").foreach { node =>
      fill(page, 1, node, "title" -> "Coffee", "count" -> "1")
      page.answer shouldBe None
    }
    page.says(Names.Settings, "nonsense")
    page.says(Names.Settings, obj("turn" -> 1, "node" -> "card"))
    page.answer shouldBe None
    page.errors shouldBe empty
  }

  // -----------------------------------------------------------------------------------------------

  "A form of another kind" should "stand in a window of the page until its settings are right" in {
    val page = PageOnAServer(PageEditorOptions(language = "de"))
    page.says(Names.Window, obj("node" -> "stand"))
    val window = page.window.get
    window.attribute("aria-label") shouldBe Some("Stand")
    window.find("input") should have size 1

    PageOnAServer.number = ""
    page.press("apply")
    page.window.get.textContent should include("Der Stand hat keine Nummer.")
    page.orders shouldBe empty

    PageOnAServer.number = "C3"
    page.press("apply")
    page.window shouldBe None
    page.orders shouldBe Vector(
      Order.Change(NodeId("stand"), PartPayload.of(Stand, "C3")),
      Order.Closed(NodeId("stand"))
    )
  }

  it should "say that it is gone when nothing was changed or there is none" in {
    val page = PageOnAServer()
    page.says(Names.Window, obj("node" -> "stand"))
    page.press("cancel")
    page.window shouldBe None
    page.orders shouldBe Vector(Order.Closed(NodeId("stand")))
    // The editor waits for a word also where the part has no form.
    val other = PageOnAServer(content =
      _ => PageOnAServer.page(new Content(card = PartPayload.of(CardParts.Broken)))
    )
    other.says(Names.Window, obj("node" -> "card"))
    other.window shouldBe None
    other.orders shouldBe Vector(Order.Closed(NodeId("card")))
  }

  it should "stand in a window of the application's where that has some" in {
    val opened  = mutable.ArrayBuffer.empty[PartSettings[?]]
    var closed  = 0
    val windows = new PartWindows:
      def open(settings: PartSettings[?])(using AbstractComponent): Option[() => Unit] =
        opened += settings
        Some(() => closed += 1)
    val page = PageOnAServer(PageEditorOptions(windows = windows))
    page.says(Names.Window, obj("node" -> "stand"))
    page.window shouldBe None
    opened.map(_.part) shouldBe Seq(Stand)
    PageOnAServer.number = "D4"
    opened.head.apply() shouldBe Right(())
    opened.head.closed()
    page.settle()
    closed shouldBe 1
    page.orders shouldBe Vector(
      Order.Change(NodeId("stand"), PartPayload.of(Stand, "D4")),
      Order.Closed(NodeId("stand"))
    )
  }

  // -----------------------------------------------------------------------------------------------

  private final class Commands:
    val used    = mutable.ArrayBuffer.empty[String]
    val allowed = Property(true)
    val bold    = Property(false)
    val shown   = Property(true)
    val chosen  = Property("one")

    val save = PageCommand("shop.save", "Save", "save", enabled = allowed)(() => used += "save")
    val mark = PageCommand("shop.mark", "Mark", "star", on = Some(bold))(() => used += "mark")
    val size = PageChoice("shop.size", "Size", Vector("one" -> "One", "two" -> "Two"), chosen)(
      size => used += size
    )

    val options: PageEditorOptions = PageEditorOptions(
      tabs = Vector(
        PageTab("shop", "Shop", Vector(PageGroup("shop.page", "Page", "page", Vector(save))))
      ),
      sections =
        Vector(PageSection("shop.for", "For", Vector(save, mark, size, "region-up"), shown = shown))
    )

  "The page's own commands" should "be said once, wherever they stand, with how they are now" in {
    val commands = new Commands
    val page     = PageOnAServer(commands.options)
    val setup    = Setup.read(page.gives(Names.Setup))
    setup.tabs.flatMap(_.groups).flatMap(_.buttons).map(_.id) shouldBe Vector("shop.save")
    setup.sections.flatMap(_.buttons).map(_.id) shouldBe Vector("shop.mark")
    setup.sections.flatMap(_.lines) shouldBe Vector(
      "shop.save" -> false,
      "shop.mark" -> false,
      "shop.size" -> true,
      "region-up" -> false
    )

    def states         = page.gives(Names.States)
    def of(id: String) = states.inner("controls").flatMap(_.inner(id)).get
    of("shop.save") shouldBe obj("enabled" -> true)
    of("shop.mark") shouldBe obj("enabled" -> true, "on" -> false)
    of("shop.size") shouldBe obj("enabled" -> true, "value" -> "one")

    val before = page.element.property[String](Names.Setup)
    commands.allowed.set(false)
    commands.bold.set(true)
    commands.shown.set(false)
    page.settle()
    of("shop.save") shouldBe obj("enabled" -> false)
    of("shop.mark") shouldBe obj("enabled" -> true, "on" -> true)
    states.inner("sections") shouldBe Some(obj("shop.for" -> false))
    // It is the same editor: only what is made anew makes another one.
    page.element.property[String](Names.Setup) shouldBe before
  }

  they should "run with the document and the selection of the moment, and only as they may" in {
    val commands = new Commands
    val page     = PageOnAServer(commands.options)
    val caret    = RangeSelection.caret(Point.Text(NodeId("t"), 4, Affinity.After))
    page.holds = documents.write(PageOnAServer.page(new Content(words = "Guten Tag")))
    page.says(
      Names.Command,
      obj("id" -> "shop.save", "selection" -> Protocol.selection(Some(caret)))
    )
    page.editor.document.get shouldBe documents.read(page.holds)
    page.editor.selection.get shouldBe Some(caret)
    commands.used shouldBe Seq("save")

    page.says(Names.Command, obj("id" -> "shop.size", "value" -> "two"))
    commands.used shouldBe Seq("save", "two")

    // What the ribbon would not offer, nobody gets by asking for it.
    commands.allowed.set(false)
    page.says(Names.Command, obj("id" -> "shop.save"))
    page.says(Names.Command, obj("id" -> "shop.size", "value" -> "three"))
    page.says(Names.Command, obj("id" -> "shop.size"))
    page.says(Names.Command, obj("id" -> "region-up"))
    page.says(Names.Command, "nonsense")
    commands.used shouldBe Seq("save", "two")
  }

  // -----------------------------------------------------------------------------------------------

  "What the page wants done" should "wait until the editor has seen it, in its order" in {
    val page  = PageOnAServer()
    val piece =
      WebPiece(PageOnAServer.page(new Content(stand = None)), Map(RegionKey("a") -> RegionKey("b")))
    page.editor.insert(piece)
    page.editor.insertField("title")
    page.editor.change(NodeId("card"), coffee)
    page.editor.goTo(RegionKey("offers"))
    page.editor.toDevice(RegionKey("offers"))
    page.editor.toContent(NodeId("card"))
    page.editor.announce("Gespeichert.")
    page.settle()
    page.orders shouldBe Vector(
      Order.Piece(documents.write(piece.page), Vector("a" -> "b")),
      Order.Field("title"),
      Order.Change(NodeId("card"), coffee),
      Order.Go("offers"),
      Order.ToDevice("offers"),
      Order.ToContent(NodeId("card")),
      Order.Say("Gespeichert.")
    )

    val name = page.gives(Names.Waiting).text("page").get
    // Another page's, or one from before it was built again, says nothing about these.
    page.says(Names.Done, obj("page" -> "another", "number" -> 7))
    page.orders should have size 7
    page.says(Names.Done, obj("page" -> name, "number" -> 5))
    page.orders shouldBe Vector(Order.ToContent(NodeId("card")), Order.Say("Gespeichert."))
    page.says(Names.Done, obj("page" -> name, "number" -> 7))
    page.orders shouldBe empty
    page.editor.announce("Noch einmal.")
    page.settle()
    Orders.read(page.gives(Names.Waiting)).get.waiting.map(_._1) shouldBe Vector(8)
  }

  "A document that the browser cannot show" should "be a problem the page knows" in {
    val page = PageOnAServer()
    page.editor.problem.get shouldBe None
    page.says(Names.Failed, "Unbekannter Teil")
    page.editor.problem.get shouldBe Some("Unbekannter Teil")
    page.says(Names.Failed)
    page.editor.problem.get shouldBe None
  }

  "Other options" should "make another editor, another theme does not" in {
    val page   = PageOnAServer()
    val before = page.element.property[String](Names.Setup)
    page.editor.options.set(PageEditorOptions(theme = RibbonTheme.Dark))
    page.settle()
    page.element.property[String](Names.Theme) shouldBe Some("dark")
    page.element.property[String](Names.Setup) shouldBe before
    page.editor.options.set(PageEditorOptions(language = "de"))
    page.settle()
    Setup.read(page.gives(Names.Setup)).language shouldBe "de"
  }

  "A page that is gone" should "do nothing more" in {
    val commands = new Commands
    val page     = PageOnAServer(commands.options)
    selected(page, "card")
    page.leave()
    page.says(Names.Command, obj("id" -> "shop.save"))
    page.writes(PageOnAServer.page(new Content(card = coffee)), Names.Parts)
    commands.used shouldBe empty
    page.errors shouldBe empty
  }
