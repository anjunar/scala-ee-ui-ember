package ember.editor.browsersdt

import org.scalajs.dom

/** The stylesheet of the regions in an editor (`ember-regions.css`), once per page and first in its
  * head, so that the page's own rules win. Nothing is written into a page that links it itself.
  */
private[browsersdt] object PageStyles:

  private val Id = "ember-region-styles"

  def install(document: dom.HTMLDocument): Unit =
    if document.getElementById(Id) == null then
      Option(document.head).foreach { head =>
        val style = document.createElement("style")
        style.id = Id
        style.textContent = RegionsCss.text
        head.insertBefore(style, head.firstChild)
      }
