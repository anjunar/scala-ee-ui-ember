package ember.editor.browserdecoration

import org.scalajs.dom

import scala.scalajs.js

/** A stylesheet of an editor whose rules change while it runs: which cells are selected, what a
  * decoration paints.
  *
  * It is a style element in the head, which a page can find and whose place says what wins over it.
  * A content security policy without `unsafe-inline` refuses its text. The rules are then in a
  * sheet that the program makes, which such a policy allows.
  */
private[editor] final class LiveSheet private (page: dom.HTMLDocument, element: dom.Element):

  private var written = ""
  private var made    = Option.empty[js.Dynamic]

  /** Writes its rules, in the place of those it had. */
  def write(rules: String): Unit = if rules != written then
    written = rules
    if made.isEmpty then
      element.textContent = rules
      if LiveSheet.isRefused(element) then made = LiveSheet.adopted(page)
    made.foreach(_.replaceSync(rules))

  def dispose(): Unit =
    Option(element.parentNode).foreach(_.removeChild(element))
    made.foreach(sheet => LiveSheet.adopt(page, LiveSheet.sheets(page).filterNot(_ eq sheet)))
    made = None

private[editor] object LiveSheet:

  /** A sheet at the end of a document's head, if it has one. The attribute is for who looks for it.
    */
  def in(document: dom.Document, attribute: String, value: String): Option[LiveSheet] =
    val page = document.asInstanceOf[dom.HTMLDocument]
    Option(page.head).map { head =>
      val element = page.createElement("style")
      element.setAttribute(attribute, value)
      head.appendChild(element)
      new LiveSheet(page, element)
    }

  /** Adds a rule that stays to a style element of the head. */
  def add(document: dom.Document, element: dom.Element, rule: String): Unit =
    element.textContent = element.textContent + rule
    if isRefused(element) then adopted(document).foreach(_.replaceSync(rule))

  // An element whose text was refused has no sheet.
  private def isRefused(element: dom.Element): Boolean =
    element.asInstanceOf[js.Dynamic].sheet.asInstanceOf[Any] == null

  private def adopted(document: dom.Document): Option[js.Dynamic] =
    Option(document.asInstanceOf[dom.HTMLDocument].defaultView)
      .map(_.asInstanceOf[js.Dynamic].CSSStyleSheet)
      .filter(js.typeOf(_) == "function")
      .map { kind =>
        val sheet = js.Dynamic.newInstance(kind)()
        adopt(document, sheets(document) :+ sheet)
        sheet
      }

  private def sheets(document: dom.Document): Vector[js.Dynamic] =
    document
      .asInstanceOf[js.Dynamic]
      .adoptedStyleSheets
      .asInstanceOf[js.UndefOr[js.Iterable[js.Dynamic]]]
      .fold(Vector.empty)(_.toVector)

  private def adopt(document: dom.Document, sheets: Vector[js.Dynamic]): Unit =
    document.asInstanceOf[js.Dynamic].adoptedStyleSheets = js.Array(sheets*)
