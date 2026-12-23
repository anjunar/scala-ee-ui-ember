package ember.editor.island

import com.anjunar.scalaee.property.Property
import ember.editor.browseraddin.{BrowserAddIns, CardAddIn, CardParts}
import ember.editor.addin.{AddIn, AddInFilter, PartType}
import ember.editor.core.Length
import ember.editor.ribbon.Place
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What an editor is made with arrives in the browser as the page has said it. */
final class SetupSpec extends AnyFlatSpec with Matchers:

  private def sent(setup: Setup): Setup =
    Setup.read(Protocol.read(Protocol.write(setup.json)).getOrElse(fail("no object")))

  private def command(name: String, large: Boolean = true) =
    PageCommand(s"shop.$name", name, "star", s"What $name does", large)(() => ())

  private val choice =
    PageChoice("shop.size", "Size", Vector("s" -> "Small", "l" -> "Large"), Property("s"))(_ => ())

  "A setup" should "arrive with everything there is to say" in {
    val setup = Setup.of(
      PageFormat(Some(PageWidths(Length.pixels(900), Length.pixels(12)))),
      BrowserAddIns.of(
        Vector(new CardAddIn),
        new AddInFilter:
          def offers(addIn: AddIn, part: PartType[?]): Boolean = part.key != CardParts.Price.key
      ),
      PageEditorOptions(
        label = "Seite \"Start\"",
        language = "de",
        contentLanguage = Some("de-CH"),
        surface = Vector("page", "page--blue"),
        writing = PageWriting.Content,
        pictures = Some("/pictures?x=1&y=2"),
        fields = Vector(PageField("title", "Titel", Some("Tee")), PageField("price", "Preis")),
        look = Some(SiteLook(Vector("text1" -> "--ink", "accent1" -> "--brand"))),
        tabs = Vector(
          PageTab(
            "shop",
            "Laden",
            Vector(PageGroup("g", "Gruppe", "page", Vector(command("save"))))
          )
        ),
        groups = Vector(
          PlacedGroup(
            "insert",
            PageGroup("h", "Mehr", "plus", Vector(command("more", large = false)))
          ),
          PlacedGroup("part", PageGroup("i", "Teil", "part", Vector.empty), Place.Before("a", "b"))
        ),
        sections = Vector(
          PageSection(
            "for",
            "Für",
            Vector(choice, command("save"), command("only"), "region-up"),
            above = true
          )
        )
      )
    )
    sent(setup) shouldBe setup
    setup.choices.map(_.id) shouldBe Vector("shop.size")
    setup.parts.map(part => part.title -> part.isOffered) shouldBe
      Vector("Card" -> true, "price" -> false, "broken" -> true, "silent" -> true)
    // One without a component has a placeholder, and one whose settings are not complete says so.
    setup.parts.map(_.isShown) shouldBe Vector(true, true, true, false)
    setup.parts.head.problems shouldBe Vector("Give the card a title.")
  }

  it should "arrive with as little as there may be" in {
    val setup = Setup.of(
      PageFormat(web = None, fields = false, regions = false),
      BrowserAddIns.of(Vector.empty),
      PageEditorOptions()
    )
    sent(setup) shouldBe setup
  }

  "What is no setup" should "be one of an editor without anything" in {
    val none = Setup.read(Protocol.obj("tabs" -> 7, "parts" -> Protocol.texts(Seq("a"))))
    none.format shouldBe PageFormat(web = None, fields = false, regions = false)
    (none.language, none.writing) shouldBe ("en", PageWriting.Everything)
    none.tabs shouldBe empty
    none.parts shouldBe empty
  }
