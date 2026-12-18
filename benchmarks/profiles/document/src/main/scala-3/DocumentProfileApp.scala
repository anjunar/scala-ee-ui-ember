package ember.editor.profiles

import ember.editor.actions.{ActionText, DocumentViewOption, RibbonOptions}
import ember.editor.browserhandles.BrowserHandles
import ember.editor.browserreview.BrowserReview
import ember.editor.core.NodeIdGenerator
import ember.editor.document.DocumentProfile
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.docx.{DocxExport, DocxFormat, DocxImport, DocxMediaStore}
import ember.editor.review.{Author, AuthorProvider, Review, ReviewSettings}
import ember.editor.ribbon.EditorRibbon
import org.scalajs.dom

import scala.concurrent.ExecutionContext
import scala.scalajs.js
import scala.scalajs.js.typedarray.Int8Array
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** What an author's page of the CMS needs of Ember beyond the display (M1 of the CMS plan, section
  * 11.2): the document editor in its flow view with the ribbon, the handles, the review and DOCX.
  */
@JSExportTopLevel("profile")
object DocumentProfileApp:

  private val review =
    Review.addition(ReviewSettings(authors = AuthorProvider.fixed(Author("cms", "CMS", "C"))))

  private def profile =
    new DocumentProfile(additions = Vector(DisplayProfile.sections, review, DocxFormat.addition()))

  private def options = DocumentEditorOptions(
    text = ActionText.German,
    view = DocumentViewOption.FlowOnly,
    name = "Seite",
    profile = profile,
    additions =
      Vector(new BrowserReview(), new BrowserHandles(), EditorRibbon.addition(RibbonOptions()))
  )

  private var editor: DocumentEditor = null

  @JSExport def mount(host: dom.Element, json: String): Unit =
    editor = DocumentEditor
      .mount(host, Some(json), options)
      .fold(error => throw new IllegalArgumentException(error.toString), identity)

  @JSExport def value(): String = editor.json

  private given ExecutionContext = ExecutionContext.parasitic

  private val store = DocxMediaStore.inMemory()

  /** The document as a DOCX file: how many bytes it has. */
  @JSExport def docx(done: js.Function1[Int, Unit]): Unit =
    DocxExport
      .write(editor.session.document, store)
      .foreach(written => done(written.fold(_ => -1, _.bytes.length)))

  /** A DOCX file read into a document of the profile: how many nodes it has. */
  @JSExport def readDocx(bytes: Int8Array, done: js.Function1[Int, Unit]): Unit =
    DocxImport
      .read(bytes.toArray, editor.session.document.schema, store, NodeIdGenerator.random("f"))
      .foreach(read => done(read.fold(_ => -1, _.document.size)))

  @JSExport def display(host: dom.Element, json: String): Unit =
    DisplayProfile.boot(host, DisplayProfile.read(json))
