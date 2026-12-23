package ember.editor.control

import com.anjunar.scalaee.property.{Property, ReadOnlyProperty}
import com.anjunar.scalaee.ui.component.{AbstractComponent, AbstractCustomComponent}
import com.anjunar.scalaee.ui.dsl.DslLayer
import com.anjunar.scalaee.ui.dsl.DslLayer.render
import com.anjunar.scalaee.ui.html.ElementComponent
import com.anjunar.scalaee.ui.statement.dynamic
import ember.editor.standard.TableSupport
import ember.editor.ui.DocumentView

/** The Markdown of an [[Editor]] as its readers see it: headings, paragraphs, lists and tables as
  * plain HTML in a `div`, on a server as in the browser, with no editor behind it and no class of
  * its own. How it looks is the page's.
  *
  * {{{
  * markdownText(offer.description) {
  *   classes = "prose"
  * }
  * }}}
  *
  * It shows no HTML that somebody has written into the text, no address of a link that could be a
  * program, and only the pictures that the policy lets through: a text of a visitor's is safe here.
  */
final class MarkdownText private (source: ReadOnlyProperty[String], pictures: MediaUrlPolicy)
    extends ElementComponent {
  val tagName: String = "div"

  override def compose(): Unit = render(this) {
    dynamic(source.map[AbstractComponent](new MarkdownText.Shown(_, pictures)))
  }
}

object MarkdownText {

  /** Shows `source`, and shows it anew when it is a holder that gets another text.
    *
    * @param pictures
    *   whose pictures it shows, as the editor's `mediaUrlPolicy`
    */
  def markdownText(
      source: String | ReadOnlyProperty[String],
      pictures: MediaUrlPolicy = MediaUrlPolicy.internal
  )(body: MarkdownText ?=> Unit = {})(using AbstractComponent): MarkdownText = {
    val text = source match {
      case holder: ReadOnlyProperty[String @unchecked] => holder
      case text: String                                => Property(text)
    }
    DslLayer.child(new MarkdownText(text, pictures))(body)
  }

  private final class Shown(source: String, pictures: MediaUrlPolicy)
      extends AbstractCustomComponent {
    override def compose(): Unit =
      ControlEditing.read(Option(source).getOrElse(""), pictures) match {
        case Right(document) => DocumentView.show(document, this, TableSupport.views): Unit
        // What the editor has only as Markdown: marks it does not know, HTML, a picture from
        // somewhere else.
        case Left(_) =>
          render(this) { DslLayer.child(new MarkdownRenderer(source, pictures)) {} }
      }
  }
}
