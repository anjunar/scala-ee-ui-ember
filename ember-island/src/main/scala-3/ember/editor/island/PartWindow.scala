package ember.editor.island

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.Keys
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{Button, ElementComponent, TextComponent}
import ember.editor.browseraddin.PartSettings

/** The settings of a part in a plain window of the page: its form, what is wrong with it, and two
  * buttons. An application with windows of its own shows them there
  * ([[PageEditorOptions.windows]]).
  */
private[island] final class PartWindow(settings: PartSettings[?], language: String)
    extends ElementComponent:

  val tagName = "div"

  private val problem = Property("")
  private val word    = IslandText.forLanguage(language)

  private def element(tag: String, parent: AbstractComponent)(
      content: ElementComponent => Unit
  ): Unit =
    val made = new ElementComponent:
      val tagName                  = tag
      override def compose(): Unit = content(this)
    Runtime.mount(made, parent): Unit

  private def button(parent: AbstractComponent, label: String, key: String)(act: => Unit): Unit =
    val made = new Button()
    Runtime.mount(made, parent)
    made.label(label)
    made.buttonType("button")
    made.setAttribute("data-dialog", key)
    made.onClickHandler(_ => act): Unit

  override def compose(): Unit =
    addClass("ember-part-window")
    setAttribute("role", "dialog")
    setAttribute("aria-modal", "true")
    setAttribute("tabindex", "-1")
    setAttribute("aria-label", settings.part.title)
    onHandler("keydown", Keys("Escape"))(_ =>
      settings.closed()
    )
    element("div", this) { box =>
      box.addClass("ember-part-window__box")
      element("h2", box)(heading =>
        Runtime.mount(TextComponent(settings.part.title), heading): Unit
      )
      element("div", box) { body =>
        body.addClass("ember-part-window__form")
        Runtime.mount(settings.form.component, body): Unit
      }
      element("p", box) { line =>
        line.addClass("ember-part-window__problem")
        line.setAttribute("role", "alert")
        Runtime.mount(TextComponent.bind(problem), line): Unit
      }
      element("div", box) { line =>
        line.addClass("ember-part-window__buttons")
        button(line, word("window-apply"), "apply")(
          settings.apply().fold(problem.set, _ => settings.closed())
        )
        button(line, word("window-cancel"), "cancel")(settings.closed())
      }
    }

  // The keys are the window's now; a form that knows its first field takes them from there.
  override def afterCompose(): Unit =
    host.focus()
    settings.form.shown()
