package ember.editor.browsersdt

import org.scalajs.dom

/** The stylesheet of the regions in an editor, once per page and first in its head, so that the
  * page's own rules win. `--ember-handle` is the frames' colour, as it is the handles' of a
  * picture.
  */
private[browsersdt] object PageStyles:

  private val Id = "ember-region-styles"

  def install(document: dom.HTMLDocument): Unit =
    if document.getElementById(Id) == null then
      Option(document.head).foreach { head =>
        val style = document.createElement("style")
        style.id = Id
        style.textContent = css
        head.insertBefore(style, head.firstChild)
      }

  private val colour = "var(--ember-handle,#2b579a)"
  private val words  = "font:12px/16px system-ui,sans-serif;white-space:nowrap"

  val css: String = Vector(
    ".ember-region-layer{position:fixed;left:0;top:0;width:0;height:0;overflow:visible;z-index:40;" +
      "pointer-events:none}",
    s".ember-region-frame{position:fixed;box-sizing:border-box;border:1px dashed $colour;" +
      "border-radius:2px}",
    s".ember-region-name{position:fixed;$words;height:18px;box-sizing:border-box;padding:0 .4em;" +
      s"max-width:20rem;overflow:hidden;text-overflow:ellipsis;color:#fff;background:$colour;" +
      "border-radius:2px 2px 0 0}",
    s".ember-region-rest{position:fixed;$words;height:0;box-sizing:border-box;text-align:right;" +
      s"color:$colour;border-top:1px dashed $colour}",
    ".ember-region-question{position:sticky;bottom:0;z-index:42;display:flex;flex-wrap:wrap;" +
      "align-items:center;gap:.5rem;padding:.5rem .75rem;font:14px/1.4 system-ui,sans-serif;" +
      s"color:#fff;background:$colour}",
    ".ember-region-question__text{flex:1 1 20rem}",
    ".ember-region-question__button{font:inherit;color:inherit;background:transparent;cursor:pointer;" +
      "border:1px solid currentColor;border-radius:2px;padding:.2rem .75rem}",
    ".ember-region-question__button:hover{background:rgb(255 255 255 / 20%)}"
  ).mkString("\n")
