package ember.editor.toolbar

import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.html.ElementComponent

/** The drawings of an [[IconSet]] in components, for a page that has no icon font. */
private[editor] object IconDrawing:

  private val Svg = "http://www.w3.org/2000/svg"

  /** Draws the icon `name` in `component`, behind what it has. Says whether the set has it: without
    * a drawing the font of the page shows the name.
    */
  def draw(icons: IconSet, name: String, component: ElementComponent): Boolean =
    icons.shape(name).fold(false) { shape =>
      DomNodes.option(component.host).foreach { node =>
        val drawing = node.ownerDocument.createElementNS(Svg, "svg")
        drawing.setAttribute("class", "ember-icon")
        drawing.setAttribute("aria-hidden", "true")
        drawing.setAttribute("viewBox", s"${shape.minX} ${shape.minY} ${shape.size} ${shape.size}")
        drawing.setAttribute("width", "20")
        drawing.setAttribute("height", "20")
        drawing.setAttribute("fill", "currentColor")
        val path = node.ownerDocument.createElementNS(Svg, "path")
        path.setAttribute("d", shape.path)
        drawing.appendChild(path)
        node.appendChild(drawing)
      }
      true
    }
