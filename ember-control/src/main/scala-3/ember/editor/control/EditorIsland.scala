package ember.editor.control

import com.anjunar.scalaee.property.ReadOnlyProperty
import com.anjunar.scalaee.ui.browser.UiEvent
import com.anjunar.scalaee.ui.dsl.DslLayer.render
import com.anjunar.scalaee.ui.forms.IslandInput
import com.anjunar.scalaee.ui.html.EventDsl.on
import com.anjunar.scalaee.ui.html.Island.give

/** The element that an [[EditorProgram]] fills, beside the text area of its [[Editor]]. The page
  * tells it what the control is like, and it tells the page what the author does.
  */
private[control] final class EditorIsland(
    editor: Editor,
    program: EditorProgram,
    plugins: Seq[String],
    placeholder: ReadOnlyProperty[String],
    labels: EditorText,
    takeText: String => Unit
) extends IslandInput(EditorIsland.TagName, editor.name, program.code, standalone = true) {
  import EditorIsland.*

  override def compose(): Unit = {
    value.set(editor.valueProperty.get)
    editableProperty.set(editor.editableProperty.get)
    super.compose()
    render(this) {
      own(editor.valueProperty.observe(value.set))
      own(value.onChange((_, text) => if (text != editor.valueProperty.get) takeText(text)))
      own(editor.editableProperty.observe(editableProperty.set))
      own(focusedProperty.onChange((_, focused) => editor.focusedProperty.set(focused)))

      give(Label, editor.accessibleName)
      give(Hint, placeholder)
      give(Source, editor.markdownModeProperty)
      give(ViewSelector, editor.showModeActions)
      give(Toolbar, editor.toolbarMode.toString)
      give(Pictures, program.pictures.getOrElse(""))
      give(PictureAddresses, editor.mediaUrlPolicy.pattern.getOrElse(""))
      give(
        Words,
        labels.runtime.locale.map(EditorWords.write(labels.runtime.resolver, _, editor.ownLabels))
      )
      give(Language, labels.runtime.locale.map(_.code))
      // Last, because the program begins when it has them.
      give(Plugins, plugins.mkString(" "))

      on(LooksAt)(event => View.read(event.detail).foreach(look))
      on(Uploads) { event =>
        // The text has the picture that has just come, and need not wait for the author to pause.
        current(event)
        readUploads(event.detail).foreach { status =>
          editor.mediaStatusProperty.set(status)
          editor.onMediaStatus(status)
        }
      }
    }
  }

  // An event's listeners run before what they have changed is told, so the control gets it from here.
  private def current(event: UiEvent): Unit =
    if (editable && event.value != value.get) {
      value.set(event.value)
      takeText(event.value)
    }

  /** The author looks at the text in another way. Whether they may write is the page's to say,
    * unless it has left that to them.
    */
  private def look(view: View): Unit = {
    if (editor.showModeActions) editor.editableProperty.set(view != View.Reading)
    if (view != View.Reading) editor.markdownModeProperty.set(view == View.Source)
  }
}

private[control] object EditorIsland {

  /** The name of the element. */
  final val TagName = "ember-markdown-editor"

  // The page's properties.
  final val Label            = "label"
  final val Hint             = "placeholder"
  final val Source           = "source"
  final val ViewSelector     = "viewSelector"
  final val Toolbar          = "toolbar"
  final val Pictures         = "pictures"
  final val PictureAddresses = "pictureAddresses"
  final val Words            = "words"
  final val Language         = "language"
  final val Plugins          = "plugins"

  // The editor's events.
  final val LooksAt = "view"
  final val Uploads = "uploads"

  /** How the author looks at a text. */
  enum View(val key: String) {
    case Text    extends View("text")
    case Reading extends View("reading")
    case Source  extends View("source")
  }

  object View {
    def read(key: String): Option[View] = values.find(_.key == key)
  }

  /** How many pictures are on their way, and behind a blank why the last one did not arrive. */
  def write(uploads: MediaUploadStatus): String =
    s"${uploads.pending} ${uploads.error.getOrElse("")}".trim

  /** It comes from the browser and may be anything: what cannot be read says nothing. */
  def readUploads(from: String): Option[MediaUploadStatus] = {
    val (pending, error) = from.span(_ != ' ')
    pending.toIntOption
      .filter(_ >= 0)
      .map(MediaUploadStatus(_, Some(error.trim).filter(_.nonEmpty)))
  }
}
