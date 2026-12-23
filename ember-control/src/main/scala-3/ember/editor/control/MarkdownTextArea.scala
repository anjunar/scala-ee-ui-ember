package ember.editor.control

import com.anjunar.scalaee.property.{Property, ReadOnlyProperty}
import com.anjunar.scalaee.ui.component.AbstractCustomComponent
import com.anjunar.scalaee.ui.dsl.DslLayer.{child, render}
import com.anjunar.scalaee.ui.forms.TextAreaInput
import com.anjunar.scalaee.ui.html.AttributeDsl.{ariaLabel, ariaLabel_=, setAttribute as setDslAttribute}
import com.anjunar.scalaee.ui.html.ClassDsl.classes

/** The editable presentation without the surface, owned by [[Editor]]: Markdown as it is, in a text
  * area. It is one of the framework's, which knows its text in a browser, while a page hydrates and
  * in a page that runs on a server.
  */
private final class MarkdownTextArea(
    name: String,
    markdown: ReadOnlyProperty[String],
    placeholderProperty: Property[String],
    onMarkdownChanged: String => Unit,
    onFocusChanged: Boolean => Unit,
    accessibleName: ReadOnlyProperty[String]
) extends AbstractCustomComponent {

  override def compose(): Unit =
    render(this) {
      val area = new TextAreaInput(name, standalone = true)
      // Before it is mounted: a page that hydrates finds what the server has written.
      area.value.set(markdown.get)
      child(area) {
        classes = Seq("scalajs-ui-editor__markdown-textarea")
        ariaLabel = accessibleName
        setDslAttribute("aria-multiline", "true")
        setDslAttribute("spellcheck", "true")
        area.placeholder(placeholderProperty)

        // What the user has written while the page was not there yet.
        if (area.value.get != markdown.get) onMarkdownChanged(area.value.get)
        area.own(markdown.observe(area.value.set))
        area.own(
          area.value.onChange((_, text) => if (text != markdown.get) onMarkdownChanged(text))
        )
        area.own(area.focusedProperty.onChange((_, focused) => onFocusChanged(focused)))
      }
    }
}
