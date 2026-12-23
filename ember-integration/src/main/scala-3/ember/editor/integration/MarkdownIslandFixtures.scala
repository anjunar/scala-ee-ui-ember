package ember.editor.integration

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.UiBrowser
import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.dsl.DslLayer.{child, render}
import com.anjunar.scalaee.ui.forms.Editable.editable_=
import com.anjunar.scalaee.ui.forms.Form
import com.anjunar.scalaee.ui.forms.Input.input
import com.anjunar.scalaee.ui.forms.Placeholder.placeholder_=
import com.anjunar.scalaee.ui.html.Button.{button, buttonType}
import com.anjunar.scalaee.ui.html.ClassDsl.{classes, classes_=}
import com.anjunar.scalaee.ui.html.ElementComponent
import com.anjunar.scalaee.ui.html.EventDsl.on
import com.anjunar.scalaee.ui.i18n.{I18n, I18nLocale, I18nResolver, I18nRuntime, MessageCatalog}
import ember.editor.control.*
import ember.editor.control.Editor.*
import ember.editor.control.MarkdownText.markdownText
import ember.editor.control.plugins.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** A page with a form whose editors come from the program of `ember-control-client`. The page knows
  * nothing of that program but what it writes to the elements, as one that runs on a server.
  */
@JSExportTopLevel("markdownFixtures")
object MarkdownIslandFixtures:

  private val german = I18nLocale("de")

  // The page has one word of its own, the others are the program's.
  private val language = I18nRuntime(
    Property(german),
    I18nResolver(
      MessageCatalog(I18n.entry(EditorMessages.bold.key).translations(german -> "Kräftig"))
    )
  )

  private val log                    = js.Array[String]()
  private val description            = Property("")
  private var shown: Page            = null
  private var editor: Editor         = null
  private var container: dom.Element = null
  private var options: js.Dynamic    = null
  private val editable               = Property(true)
  private val hint                   = Property("")

  private def option[A](name: String, otherwise: A): A =
    val said = options.selectDynamic(name)
    if js.isUndefined(said) then otherwise else said.asInstanceOf[A]

  private final class Page extends ElementComponent:
    val tagName                  = "main"
    override def compose(): Unit = render(this) {
      // One without a model, because the harness describes none.
      child(new Form[Any](null, None)) {
        on("submit")(_ => log.push(s"submit ${description.get}"): Unit)
        input("title") {}
        editor = Editor.editor("description") {
          own(valueProperty.bindBidirectional(description))
          editorProgram = EditorProgram(
            Seq.empty,
            Option.when(option("pictures", true))("/pictures")
          )
          mediaUrlPolicy = MediaUrlPolicy.matching("/picture\\.svg|/media/.+")
          accessibleName = "Beschreibung"
          Editor.editable = MarkdownIslandFixtures.editable
          Editor.placeholder = hint
          showModeActions = option("views", true)
          if option("menu", false) then menuToolbar()
          onMediaStatus =
            status => log.push(s"${status.pending} ${status.error.getOrElse("")}".trim)
          if option("short", false) then
            basePlugin()
            listPlugin()
            linkPlugin()
        }
        button("Speichern")(buttonType("submit"))
      }
      markdownText(description, MediaUrlPolicy.matching("/picture\\.svg|/media/.+")) {
        classes = "shown"
      }
    }

  @JSExport
  def mount(container: dom.Element, text: String, options: js.Dynamic): Unit =
    dispose()
    this.container = container
    this.options = options
    log.length = 0
    language.setLocale(german)
    editable.set(option("editable", true))
    hint.set(option("placeholder", ""))
    description.set(text)
    show()

  private def show(): Unit =
    shown = new Page
    UiBrowser.render(container, UiBrowser.environment(language))(shown): Unit

  /** The same page once more, over the text as it is now. */
  @JSExport
  def again(): Unit =
    dispose()
    show()

  @JSExport
  def dispose(): Unit =
    if shown != null then Runtime.unmount(shown)
    shown = null

  @JSExport def value(): String            = description.get
  @JSExport def told(): js.Array[String]   = log
  @JSExport def set(text: String): Unit    = description.set(text)
  @JSExport def edit(on: Boolean): Unit    = editable.set(on)
  @JSExport def isEditable(): Boolean      = editor.editableProperty.get
  @JSExport def source(on: Boolean): Unit  = Editor.markdownModeProperty(using editor).set(on)
  @JSExport def isSource(): Boolean        = Editor.markdownModeProperty(using editor).get
  @JSExport def say(text: String): Unit    = hint.set(text)
  @JSExport def speak(code: String): Unit  = language.setLocale(I18nLocale(code))
  @JSExport def hasFocus(): Boolean        = editor.focusedProperty.get
  @JSExport def isDirty(): Boolean         = editor.dirtyProperty.get
  @JSExport def errors(): js.Array[String] = js.Array(editor.messages.get*)
