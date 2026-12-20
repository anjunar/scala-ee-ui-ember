package ember.editor.browseraddin

import ember.editor.addin.AddInHtml
import org.scalajs.dom

/** The stylesheet of the add-ins in an editor, once per page and first in its head, so that the
  * page's own rules win. `--ember-handle` is the frame's colour, as it is the handles' of a
  * picture, and `--ember-part-pane-width` a pane's width.
  */
private[browseraddin] object AddInStyles:

  private val Id = "ember-addin-styles"

  def install(document: dom.HTMLDocument): Unit =
    if document.getElementById(Id) == null then
      Option(document.head).foreach { head =>
        val style = document.createElement("style")
        style.id = Id
        style.textContent = css
        head.insertBefore(style, head.firstChild)
      }

  private val part   = s"[${AddInHtml.PartAttribute}]"
  private val editor = ".ember-document-editor"

  val css: String = Vector(
    s"$editor $part{cursor:default;user-select:none;-webkit-user-select:none}",
    // A part that shows nothing yet can still be found and clicked.
    s"$editor $part:has(>[inert]:empty){min-height:1.5em;outline:1px dashed currentColor}",
    s"$editor span$part:has(>[inert]:empty){display:inline-block;min-width:1.5em}",
    ".ember-part-layer{position:fixed;left:0;top:0;width:0;height:0;overflow:visible;z-index:41;" +
      "pointer-events:none}",
    ".ember-part-frame{position:fixed;box-sizing:border-box;" +
      "border:2px solid var(--ember-handle,#2b579a);border-radius:2px}",
    ".ember-part-bar{position:fixed;display:flex;align-items:center;gap:.25rem;height:26px;" +
      "box-sizing:border-box;padding:0 .25rem;font:13px/1 system-ui,sans-serif;white-space:nowrap;" +
      "color:#fff;background:var(--ember-handle,#2b579a);border-radius:3px;pointer-events:auto}",
    ".ember-part-bar__name{max-width:min(20rem,40vw);overflow:hidden;text-overflow:ellipsis;" +
      "padding:0 .25rem}",
    ".ember-part-bar__button{font:inherit;color:inherit;background:transparent;cursor:pointer;" +
      "border:0;border-radius:2px;padding:.3rem .4rem}",
    ".ember-part-bar__button:hover{background:rgb(255 255 255 / 20%)}",
    ".ember-part-fields{display:contents}",
    // One problem per line.
    ".ember-part-dialog .ember-dialog-error{white-space:pre-line}",
    ".ember-part-panel__problems{white-space:pre-line;margin:0}",
    s"$editor.ember-part-side{display:grid;column-gap:.5rem;align-items:start;" +
      "grid-template-columns:minmax(0,1fr) var(--ember-part-pane-width,20rem)}",
    s"$editor.ember-part-side>*{grid-column:1/-1}",
    s"$editor.ember-part-side>${editor}__surface{grid-column:1}",
    s"$editor.ember-part-side>.ember-part-pane{grid-column:2}",
    // Beside the reviewing pane, which has the second column.
    s"$editor.ember-review-side.ember-part-side{grid-template-columns:minmax(0,1fr) " +
      "var(--ember-review-pane-width,18rem) var(--ember-part-pane-width,20rem)}",
    s"$editor.ember-review-side.ember-part-side>.ember-review-pane{grid-column:2}",
    s"$editor.ember-review-side.ember-part-side>.ember-part-pane{grid-column:3}",
    ".ember-part-pane{font:inherit;max-height:80vh;overflow:auto;border:1px solid currentColor;" +
      "padding:.5rem .75rem;box-sizing:border-box}",
    ".ember-part-pane__head{display:flex;align-items:center;justify-content:space-between}",
    ".ember-part-pane__head h2{font-size:1em;margin:.25rem 0}",
    ".ember-part-pane__head button{font:inherit;background:none;border:0;cursor:pointer;" +
      "padding:.25rem .5rem;color:inherit}",
    "@media (max-width:48rem){" +
      s"$editor.ember-part-side{grid-template-columns:minmax(0,1fr)}" +
      s"$editor.ember-part-side>.ember-part-pane{grid-column:1;max-height:none}}"
  ).mkString("\n")
