package ember.editor.island.client

import ember.editor.format.{FontName, ThemeNode, ThemeSlot}
import ember.editor.island.SiteLook
import org.scalajs.dom

import scala.scalajs.js

/** The look of the site in its editor. A site has its colours and its fonts in its styles, where no
  * server reads them; here, in the author's browser, the editor takes them from there, so that its
  * tools offer an author the site's own before anybody made a design, and a design begins with
  * them.
  */
private[client] final class PageLook(look: SiteLook, around: dom.Element):

  /** The site's colours and fonts as its styles have them around the editor. */
  val site: ThemeNode = ThemeNode(colors = colours, fonts = fonts)

  /** Gives a page the colours of its design; one that is the site's stays as the site has it. */
  def wear(page: dom.HTMLElement, theme: ThemeNode): Unit =
    look.colours.foreach { (slot, property) =>
      theme.slot(slot).filterNot(site.slot(slot).contains) match
        case Some(colour) => page.style.setProperty(property, PageLook.css(colour))
        case None         => page.style.removeProperty(property): Unit
    }

  // The browser says what a colour is, however the styles write it, by painting it. One that lets
  // the ground through is what it looks like on the page's.
  private def colours: Vector[ThemeSlot] =
    val style                                     = dom.window.getComputedStyle(around)
    def written(property: String): Option[String] = Option(style.getPropertyValue(property))
      .map(_.trim)
      .filter(value => value.nonEmpty && PageLook.isColour(value))
    val canvas = dom.document.createElement("canvas").asInstanceOf[dom.HTMLCanvasElement]
    canvas.width = 1
    canvas.height = 1
    val painter = canvas
      .getContext("2d", js.Dynamic.literal(willReadFrequently = true))
      .asInstanceOf[dom.CanvasRenderingContext2D]
    def paint(colour: String): Unit =
      painter.fillStyle = colour
      painter.fillRect(0, 0, 1, 1)
    val ground = look.colours.collectFirst { case ("background1", property) => property }
    for
      (slot, property) <- look.colours
      colour           <- written(property)
      if ThemeNode.slots.contains(slot)
    yield
      paint("#fff")
      ground.flatMap(written).foreach(paint)
      paint(colour)
      val seen = painter.getImageData(0, 0, 1, 1).data
      ThemeSlot(slot, (seen(0) << 16) | (seen(1) << 8) | seen(2))

  /** The fonts the site loads to write with, by their names. */
  private def fonts: Vector[FontName] =
    val found = Vector.newBuilder[String]
    js.Dynamic.global.document.fonts
      .forEach((face: js.Dynamic) => found += face.family.asInstanceOf[String]): Unit
    PageLook.forText(found.result()).map(FontName(_))

private[client] object PageLook:

  def css(colour: Int): String = f"#$colour%06x"

  private def isColour(value: String): Boolean =
    js.Dynamic.global.CSS.supports("color", value).asInstanceOf[Boolean]

  /** Of the font families of a site those for text: no icons, and none that only stands in until
    * another one is there.
    */
  def forText(families: Vector[String]): Vector[String] = families
    .map(_.trim.stripPrefix("\"").stripSuffix("\"").trim)
    .filter(name => FontName.isValid(name) && !Aside.exists(name.toLowerCase.contains))
    .distinct
    .sortBy(_.toLowerCase)

  private val Aside = Vector("icon", "symbol", "fallback")
