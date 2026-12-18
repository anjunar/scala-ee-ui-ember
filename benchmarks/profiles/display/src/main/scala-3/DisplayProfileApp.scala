package ember.editor.profiles

import ember.editor.core.Document
import ember.editor.ui.DocumentView
import org.scalajs.dom

import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** The measurement's entry points: `benchmarks/display.mjs` calls them on Node. */
@JSExportTopLevel("profile")
object DisplayProfileApp:

  private var document: Document = null

  /** The sample page as JSON. */
  @JSExport def sample(bands: Int): String =
    DisplayProfile.write(PageSample.document(DisplayProfile.resolved.schema, bands))

  /** Reads a page, checked, and keeps it for the two renders. */
  @JSExport def read(json: String): Unit = document = DisplayProfile.read(json)

  /** A session over the page and nothing else. */
  @JSExport def session(): Unit = DisplayProfile.session(document).dispose()

  /** The page without a session: `DocumentView.renderToHtml`. */
  @JSExport def render(): String = DocumentView.renderToHtml(document, DisplayProfile.views)

  /** The page with a session, below a component of an application. */
  @JSExport def page(): String = DisplayProfile.page(document)

  @JSExport def boot(host: dom.Element, json: String): Unit =
    DisplayProfile.boot(host, DisplayProfile.read(json))
