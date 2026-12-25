package ember.editor.documentcontrol

import com.anjunar.scalaee.ui.browser.DomNodes
import ember.editor.actions.{SeenText, TextLook}
import ember.editor.core.*
import ember.editor.format.FontName
import ember.editor.ui.{ProjectedView, TextRunElement}
import org.scalajs.dom

/** How the words look in the editor's view, read from the browser.
  *
  * A site's style sheet may give the words another font, another size, or make them bold or italic:
  * a quote, the head of a table, a whole document without styles of its own. Ember writes what a
  * document says of its words as styles of their elements. So where the element's look is what is
  * written there, the document's word holds, a size that follows the window among it; where it is
  * another, it is the page's.
  *
  * @param view
  *   the view shown now, none while there is none yet
  */
private[documentcontrol] final class ViewLook(
    session: EditorSession,
    view: () => Option[ProjectedView]
) extends TextLook:

  private var asked = false

  /** Whether somebody asked before the view had drawn the last change, and got no answer. Asking
    * for it takes it back.
    */
  def askedTooEarly(): Boolean =
    val early = asked
    asked = false
    early

  def of(node: NodeId): Option[SeenText] =
    view().filter(_.projectedRevision == session.state.revision) match
      case None =>
        asked = true
        None
      case Some(shown) =>
        shown.componentsFor(node).headOption.flatMap {
          case run: TextRunElement =>
            for
              words  <- run.textHost.flatMap(DomNodes.option).flatMap(parentOf)
              whole  <- ProjectedView.hostOf(run).flatMap(DomNodes.option)
              around <- parentOf(whole)
            yield read(words, around)
          case block =>
            ProjectedView
              .hostOf(block)
              .flatMap(DomNodes.option)
              .collect { case element: dom.Element => read(element, element) }
        }

  private def parentOf(node: dom.Node): Option[dom.Element] =
    Option(node.parentNode).collect { case element: dom.Element => element }

  // `words` holds the text itself, within the elements of its marks; `around` is what the run stands in.
  private def read(words: dom.Element, around: dom.Element): SeenText =
    val style   = dom.window.getComputedStyle(words)
    val outside = dom.window.getComputedStyle(around)
    SeenText(
      font = ViewLook
        .fontOf(style.fontFamily)
        .filterNot(font => written(words, "font-family").flatMap(ViewLook.fontOf).contains(font))
        .filter(FontName.isValid)
        .map(FontName(_)),
      size = ViewLook
        .pixelsOf(style.fontSize)
        .filterNot(size => saysSize(words, size))
        .flatMap(ViewLook.points),
      bold = ViewLook.isBold(outside.fontWeight),
      italic = outside.fontStyle.startsWith("italic") || outside.fontStyle.startsWith("oblique")
    )

  // Whether the size written nearest to the words is the one they have.
  private def saysSize(words: dom.Element, size: Double): Boolean =
    nearest(words, "font-size").exists { (element, written) =>
      ViewLook.pixelsOf(written) match
        case Some(stated) => math.abs(stated - size) < 0.1
        // One that follows the window: it holds if nothing between it and the words changes it.
        case None =>
          ViewLook
            .pixelsOf(dom.window.getComputedStyle(element).fontSize)
            .exists(there => math.abs(there - size) < 0.1)
    }

  private def written(words: dom.Element, property: String): Option[String] =
    nearest(words, property).map(_._2)

  // The nearest element from the words up to the editor's surface that says this property itself.
  private def nearest(words: dom.Element, property: String): Option[(dom.Element, String)] =
    Iterator
      .iterate(Option(words))(_.flatMap(parentOf))
      .takeWhile(_.isDefined)
      .flatten
      .takeWhile(element => !element.classList.contains(ViewLook.Surface))
      .collect { case element: dom.HTMLElement =>
        element -> element.style.getPropertyValue(property)
      }
      .find(_._2.nonEmpty)

private[documentcontrol] object ViewLook:

  /** The class of the element the editor's view stands in. */
  val Surface = "ember-document-editor__surface"

  // Families that name no font: whatever the reader's computer has for them.
  private val generic = Set(
    "serif",
    "sans-serif",
    "monospace",
    "cursive",
    "fantasy",
    "system-ui",
    "math",
    "emoji",
    "fangsong",
    "-apple-system",
    "blinkmacsystemfont"
  )

  /** The first font a `font-family` names. */
  def fontOf(families: String): Option[String] =
    ViewLook.namesOf(families).find { name =>
      val lower = name.toLowerCase
      name.nonEmpty && !generic(lower) && !lower.startsWith("ui-") && !lower.startsWith("var(")
    }

  // The names of a list, whose commas may stand in quotes.
  private def namesOf(families: String): Vector[String] =
    val names               = Vector.newBuilder[String]
    val name                = new StringBuilder
    var quote: Option[Char] = None
    families.foreach {
      case char if quote.contains(char)         => quote = None
      case char @ ('"' | '\'') if quote.isEmpty => quote = Some(char)
      case ',' if quote.isEmpty                 =>
        names += name.toString.trim
        name.clear()
      case char => name += char
    }
    names += name.toString.trim
    names.result()

  /** A size in CSS pixels, where it is written in pixels or points. */
  def pixelsOf(size: String): Option[Double] =
    val text = size.trim
    if text.endsWith("px") then text.dropRight(2).toDoubleOption
    else if text.endsWith("pt") then text.dropRight(2).toDoubleOption.map(_ * 96 / 72)
    else None

  /** Pixels as a size for the tools, in tenths of a point. */
  def points(pixels: Double): Option[Length] =
    Length.ofUnits(math.round(pixels * 72 / 96 * 10) / 10.0, Length.PerPoint)

  /** Whether a `font-weight` is bold, as browsers have it for their own editing. */
  def isBold(weight: String): Boolean =
    weight == "bold" || weight.toIntOption.exists(_ >= 600)
