package ember.editor.island.client

import org.scalajs.dom

/** The program that the JAR of `ember-island` has for the browser. */
object Main:
  def main(args: Array[String]): Unit = PageIsland.define()

/** The style sheets of the editor's modules are parts of the page's own sheet
  * (`PageEditor.Styles`), so that no policy of the page's is in their way.
  */
private[client] object PageStyles:

  // Each writes its sheet into the head itself, unless something there has its id.
  private val Signs = Vector(
    "ember-ribbon-styles",
    "ember-inspector-styles",
    "ember-label-styles",
    "ember-context-menu-styles",
    "ember-addin-styles",
    "ember-region-styles"
  )

  def take(): Unit = Signs.foreach { id =>
    if dom.document.getElementById(id) == null then
      val sign = dom.document.createElement("meta")
      sign.id = id
      dom.document.head.appendChild(sign): Unit
  }
