package ember.editor.control

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.testkit.{TestElement, TestRoot}
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime, UiEnvironment}
import com.anjunar.scalaee.ui.forms.Form.form
import com.anjunar.scalaee.ui.html.HeadEntry
import com.anjunar.scalaee.ui.i18n.*
import com.anjunar.scalaee.ui.ssr.UiServer
import ember.editor.control.Editor.*
import ember.editor.control.plugins.*
import ember.editor.ui.UiTurns
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.collection.mutable

/** The page's half of the control as an island, and the suite in the place of the browser. */
final class EditorIslandSpec extends AnyFlatSpec with UiTurns with Matchers {
  import EditorIsland as Names

  private val program =
    EditorProgram(Seq(HeadEntry.module("/markdown-editor.js")), pictures = Some("/pictures"))

  private final class Page(
      article: ArticleBody = new ArticleBody(Property("Ein **Kaffee**.")),
      language: I18nRuntime =
        I18nRuntime(Property(I18nLocale("de")), I18nResolver(MessageCatalog.empty))
  )(body: Editor ?=> Unit = {}) {
    var control: Editor = null
    private val root    = new TestRoot()
    private val page    = Runtime.mountRoot(
      new EditorRoot {
        override protected def content(using AbstractComponent): Unit =
          form(article) {
            control = editor(_.body) {
              editorProgram = program
              body
            }
          }
      },
      root,
      UiServer.environment(language)
    )
    val island: TestElement = root.element.find(Names.TagName).head

    def value: String                    = article.body.get
    def area: Option[TestElement]        = root.element.find("textarea").headOption
    def gives(name: String): Option[Any] = island.property[Any](name)
    // It says `input` as well, which the page hears of when the author pauses.
    def writes(text: String): Unit = IslandEvent.fire(island, "change", text)
    def says(event: String, detail: String, holds: String = value): Unit =
      IslandEvent.fire(island, event, holds, detail)
    def html: String  = root.html
    def leave(): Unit = Runtime.unmount(page)
  }

  "A page with a program for its editor" should "tell it what the control is like" in {
    val page = new Page()({
      basePlugin(); listPlugin(); linkPlugin()
      placeholder = "Was gibt es Neues?"
      accessibleName = "Beschreibung"
      mediaUrlPolicy = MediaUrlPolicy.matching("/media/.+")
      menuToolbar()
    })
    page.gives("value") shouldBe Some("Ein **Kaffee**.")
    page.gives("readOnly") should (be(None) or be(Some(false)))
    page.gives(Names.Label) shouldBe Some("Beschreibung")
    page.gives(Names.Hint) shouldBe Some("Was gibt es Neues?")
    page.gives(Names.Source) shouldBe Some(false)
    page.gives(Names.ViewSelector) shouldBe Some(true)
    page.gives(Names.Toolbar) shouldBe Some("Menu")
    page.gives(Names.Pictures) shouldBe Some("/pictures")
    page.gives(Names.PictureAddresses) shouldBe Some("/media/.+")
    page.gives(Names.Language) shouldBe Some("de")
    page.gives(Names.Words) shouldBe Some("")
    page.gives(Names.Plugins).get.toString.split(' ').toSet shouldBe Set("base", "list", "link")
    page.leave()
  }

  it should "take over what the author writes" in {
    val page = new Page()()
    page.writes("Ein *Tee*.")
    page.value shouldBe "Ein *Tee*."
    page.control.dirtyProperty.get shouldBe true
    page.leave()
  }

  it should "give it another text of its own" in {
    val page = new Page()()
    page.control.valueProperty.set("Neu")
    page.gives("value") shouldBe Some("Neu")
    page.control.dirtyProperty.get shouldBe false
    page.leave()
  }

  it should "check the text itself" in {
    val page = new Page()({ mediaUrlPolicy = MediaUrlPolicy.matching("/media/.+") })
    page.writes("![x](/elsewhere/a.png)")
    page.control.messages.get should have size 1
    page.writes("![x](/media/a.png)")
    page.control.messages.get shouldBe empty
    page.leave()
  }

  it should "let the author choose the view where it offers that" in {
    val page = new Page()()
    page.says(Names.LooksAt, "source")
    page.control.markdownModeProperty.get shouldBe true
    page.gives(Names.Source) shouldBe Some(true)
    page.says(Names.LooksAt, "reading")
    page.control.editable shouldBe false
    page.gives("readOnly") shouldBe Some(true)
    page.says(Names.LooksAt, "text")
    page.control.editable shouldBe true
    page.control.markdownModeProperty.get shouldBe false
    page.says(Names.LooksAt, "anything")
    page.control.editable shouldBe true
    page.leave()
  }

  it should "keep to itself who may write where it offers no choice" in {
    val page = new Page()({ showModeActions = false; editable = false })
    page.gives("readOnly") shouldBe Some(true)
    page.says(Names.LooksAt, "text")
    page.control.editable shouldBe false
    page.writes("Fremd")
    page.value shouldBe "Ein **Kaffee**."
    page.says(Names.Uploads, "0", holds = "Fremd")
    page.value shouldBe "Ein **Kaffee**."
    page.leave()
  }

  it should "hear of the pictures, with the text that has them" in {
    val heard = mutable.ArrayBuffer.empty[(MediaUploadStatus, String)]
    val page  = new Page()({
      val control = summon[Editor]
      onMediaStatus = status => heard += (status -> control.valueProperty.get)
    })
    page.says(Names.Uploads, "1")
    page.says(Names.Uploads, "0", holds = "![x](/media/a.png)")
    page.says(Names.Uploads, "0 Zu groß: a.png", holds = "![x](/media/a.png)")
    page.says(Names.Uploads, "-1")
    page.says(Names.Uploads, "viele")
    heard.toVector shouldBe Vector(
      MediaUploadStatus(1)                         -> "Ein **Kaffee**.",
      MediaUploadStatus(0)                         -> "![x](/media/a.png)",
      MediaUploadStatus(0, Some("Zu groß: a.png")) -> "![x](/media/a.png)"
    )
    page.value shouldBe "![x](/media/a.png)"
    page.control.mediaStatusProperty.get shouldBe MediaUploadStatus(0, Some("Zu groß: a.png"))
    page.leave()
  }

  it should "call the views as the page does" in {
    val page = new Page()({
      editLabel = "Schreiben"
      readonlyLabel = "Schreibgeschützt"
    })
    // The program calls the other one that already.
    page.gives(Names.Words) shouldBe Some("Edit\tSchreiben")
    page.leave()
  }

  it should "say its own words, in the language it speaks now" in {
    val language = I18nRuntime(
      Property(I18nLocale("de")),
      I18nResolver(
        MessageCatalog(
          I18n
            .entry(EditorMessages.bold.key)
            .translations(
              I18nLocale("de") -> "Kräftig",
              I18nLocale("fr") -> "Gras"
            )
        )
      )
    )
    val page = new Page(language = language)()
    page.gives(Names.Words) shouldBe Some("Bold\tKräftig")
    language.setLocale(I18nLocale("fr"))
    page.gives(Names.Language) shouldBe Some("fr")
    page.gives(Names.Words) shouldBe Some("Bold\tGras")
    language.setLocale(I18nLocale("en"))
    page.gives(Names.Words) shouldBe Some("")
    page.leave()
  }

  it should "have the text area as long as there is no editor" in {
    val page = new Page()()
    val area = page.area.get
    area.attribute("name") shouldBe Some("body")
    area.attribute("aria-label") shouldBe Some("body")
    IslandEvent.fire(area, "focus", "")
    page.control.focusedProperty.get shouldBe true
    IslandEvent.fire(area, "blur", "")
    page.control.focusedProperty.get shouldBe false
    page.html should include("scalajs-ui-editor-host--island")
    page.html.indexOf(Names.TagName) should be < page.html.indexOf("<textarea")
    page.leave()
  }

  "A page without one" should "write no element for it" in {
    val html = UiServer.renderToString() {
      new EditorRoot {
        override protected def content(using AbstractComponent): Unit =
          editor("article", standalone = true) { Editor.value = "Text" }
      }
    }
    html should not include Names.TagName
    html should not include "scalajs-ui-editor-host--island"
  }

  "What the block says of writing" should "hold in a form, too" in {
    val may = Property(false)
    for (say <- Seq[Editor ?=> Unit]({ editable = false }, { editable = may })) {
      var control: Editor = null
      UiServer.renderToString() {
        new EditorRoot {
          override protected def content(using AbstractComponent): Unit =
            form(new ArticleBody(Property("Text"))) { control = editor(_.body)(say) }
        }
      } should not include "<textarea"
      control.editable shouldBe false
    }
  }
}
