package ember.editor.browseraddin

import org.scalajs.dom

/** The stylesheet of the add-ins in an editor (`ember-addin.css`), once per page and first in its
  * head, so that the page's own rules win. Nothing is written into a page that links it itself.
  */
private[browseraddin] object AddInStyles:

  private val Id = "ember-addin-styles"

  def install(document: dom.HTMLDocument): Unit =
    if document.getElementById(Id) == null then
      Option(document.head).foreach { head =>
        val style = document.createElement("style")
        style.id = Id
        style.textContent = AddInCss.text
        head.insertBefore(style, head.firstChild)
      }
