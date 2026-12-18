package ember.editor.profiles

import com.anjunar.scalaee.ui.browser.{HydratingRoot, UiBrowser}
import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.html.ElementComponent
import com.anjunar.scalaee.ui.ssr.{SsrRoot, UiServer}
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, DocumentViews, ProfileAddition}
import ember.editor.field.{FieldExtension, FieldHtml, FieldJsonCodecs}
import ember.editor.html.RenderProfile
import ember.editor.json.DocumentJson
import ember.editor.note.{NoteExtension, NoteHtml, NoteJsonCodecs}
import ember.editor.section.{SectionExtension, SectionHtml, SectionJsonCodecs}
import ember.editor.ui.{DocumentView, ViewSupport}
import org.scalajs.dom

/** What a visitor's page of the CMS needs of Ember, and no more (M1 of the CMS plan, section 11.2):
  * the Word profile with sections and fields, its JSON, and `DocumentView` in the content profile.
  * No input, no toolbar, no clipboard, no page view.
  */
object DisplayProfile:

  /** Sections and fields, with the notes the fields refer to. */
  val sections: ProfileAddition = ProfileAddition(
    "pages",
    generator =>
      Vector(SectionExtension(generator), NoteExtension(generator), FieldExtension(generator)),
    SectionJsonCodecs.json ++ NoteJsonCodecs.json ++ FieldJsonCodecs.json,
    SectionHtml.html ++ NoteHtml.html ++ FieldHtml.html
  )

  val generator: NodeIdGenerator   = NodeIdGenerator.sequential("display")
  val profile: DocumentProfile     = new DocumentProfile(additions = Vector(sections))
  val views: ViewSupport           = DocumentViews.of(profile)
  val resolved: ResolvedExtensions =
    ExtensionResolver
      .resolve(profile.extensions(generator))
      .fold(
        errors => throw new IllegalStateException(errors.map(_.render).mkString("; ")),
        identity
      )

  def read(json: String): Document =
    DocumentJson
      .decodeString(json, resolved.schema, profile.json)
      .fold(errors => throw new IllegalArgumentException(errors.toString), _.document)

  def write(document: Document): String =
    DocumentJson
      .encodeToString(document, profile.json)
      .fold(errors => throw new IllegalArgumentException(errors.toString), identity)

  def session(document: Document): EditorSession =
    EditorSession
      .create(document, resolved, resolved.sessionConfig())
      .fold(
        errors => throw new IllegalArgumentException(errors.map(_.render).mkString("; ")),
        identity
      )

  /** A page with a document in it, as a route's component has it. */
  final class Page(document: Document) extends ElementComponent:
    val tagName = "main"

    private var editor: EditorSession = null

    override def compose(): Unit =
      editor = session(document)
      DocumentView.mountChild(editor, this, views, RenderProfile.Content): Unit

    override protected def onDispose(): Unit = if editor != null then editor.dispose()

  /** The page on the server: with a session, below a component of the application. */
  def page(document: Document): String =
    val root = new SsrRoot()
    val app  = Runtime.mountRoot(new Page(document), root, UiServer.environment())
    try root.collectHtml()
    finally Runtime.unmount(app)

  /** The page in the browser: claims the server's markup. */
  def boot(host: dom.Element, document: Document): Unit =
    val root = new HydratingRoot(host)
    Runtime.mountRoot(new Page(document), root, UiBrowser.environment()): Unit
    root.completeHydration()
