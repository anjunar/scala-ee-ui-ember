package ember.editor.control.client

import com.anjunar.scalaee.property.ReadOnlyProperty
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.dsl.DslLayer.render
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.control.*
import ember.editor.control.EditorIsland.View
import ember.editor.control.plugins.*
import ember.editor.icons.EmberIcons
import ember.editor.input.WriteIntent
import org.scalajs.dom

/** One editor in the element: the control, as the page has said. */
private[client] final class MarkdownBox(
    setup: MarkdownBox.Setup,
    label: ReadOnlyProperty[String],
    hint: ReadOnlyProperty[String],
    tell: MediaUploadStatus => Unit
) extends ElementComponent:

  val tagName = "div"

  private var control = Option.empty[Editor]
  private var native  = Option.empty[NativeEditorBinding]

  def editor: Editor = control.get

  override def compose(): Unit = render(this) {
    control = Some(Editor.editor("markdown", standalone = true) {
      val editor = summon[Editor]
      Editor.value = setup.text
      Editor.editable = setup.view != View.Reading
      Editor.markdownMode = setup.view == View.Source
      Editor.showModeActions = setup.viewSelector
      Editor.toolbarMode = setup.toolbar
      Editor.mediaUrlPolicy = setup.pictures
      setup.uploader.foreach(Editor.mediaUploader = _)
      Editor.onMediaStatus = tell
      Editor.accessibleName = label
      editor.placeholder(hint)
      editor.icons = EmberIcons
      editor.windows = ModalWindows
      editor.onNativeSession = Some(binding => native = Some(binding))
      setup.plugins.foreach {
        case "base"           => basePlugin()
        case "heading"        => headingPlugin()
        case "list"           => listPlugin()
        case "link"           => linkPlugin()
        case "image"          => imagePlugin()
        case "code"           => codePlugin()
        case "table"          => tablePlugin()
        case "horizontalRule" => horizontalRulePlugin()
        case _                => ()
      }
    })
  }

  override def afterCompose(): Unit = setup.place.foreach(goTo)

  def view: View =
    if !editor.editable then View.Reading
    else if editor.markdownModeProperty.get then View.Source
    else View.Text

  def lookAt(view: View): Unit = if view != this.view then
    if view != View.Reading then editor.markdownModeProperty.set(view == View.Source)
    editor.editable = view != View.Reading

  def focus(): Unit = source match
    case Some(area) => area.focus()
    case None       =>
      session.foreach { binding =>
        binding.selection.scope.focus()
        // The focus alone would put the cursor at the beginning.
        if binding.session.selection.nonEmpty then
          binding.selection.write(binding.session.selection, WriteIntent.Explicit): Unit
      }

  /** Where the author is; the browser may not have told the editor of the last key yet. */
  def place: AuthorsPlace = source match
    case Some(area) => AuthorsPlace.inSource(area.selectionStart, area.selectionEnd)
    case None       =>
      AuthorsPlace(
        view,
        session.flatMap { binding =>
          if binding.selection.scope.focusWithin then binding.selection.importPendingNative()
          AuthorsPlace.of(binding.session.document, binding.session.selection)
        }
      )

  /** Puts the cursor there; one that is not there any more stays where it is. */
  def goTo(place: AuthorsPlace): Unit = source match
    case Some(area) => place.inSource.foreach((from, to) => area.setSelectionRange(from, to))
    case None       =>
      for
        binding   <- session
        selection <- place.in(binding.session.document)
      do binding.session.update(_.select(selection): Unit): Unit

  private def session: Option[NativeEditorBinding] = native.filterNot(_.session.isDisposed)

  /** The text as Markdown, where the author looks at that. */
  private def source: Option[dom.HTMLTextAreaElement] =
    if view != View.Source then None
    else
      DomNodes
        .option(host)
        .collect { case element: dom.Element => element }
        .flatMap(element => Option(element.querySelector("textarea")))
        .collect { case area: dom.HTMLTextAreaElement => area }

private[client] object MarkdownBox:

  /** What makes another editor when it changes. */
  final case class Setup(
      text: String,
      view: View,
      place: Option[AuthorsPlace],
      plugins: Vector[String],
      toolbar: EditorToolbarMode,
      viewSelector: Boolean,
      uploader: Option[MediaUploader],
      pictures: MediaUrlPolicy
  )
