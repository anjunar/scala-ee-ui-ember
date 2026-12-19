package ember.editor.templates

import ember.editor.core.*
import ember.editor.format.*

/** A document with the styles of a template (D-WL258), and the nodes in which it differs from the
  * document it was made from: the style sheet, the styles it replaced or added, and the numbering
  * definitions it added with their sheet.
  */
final case class StylesApplied(document: Document, changed: Set[NodeId])

/** What the gallery does with templates (docs/WORD-LEVEL-PLAN.md, 5.13; WL10). */
object Templates:

  /** `document` with the styles of `template`, as Word updates a document's styles from its
    * template (D-WL258): the template's document defaults; each of its styles in place of the
    * document's of the same id, or added after the document's own; the document's other styles
    * kept; and the numbering definitions the template's styles name that the document lacks. A
    * definition the document has already stays the document's, so that its lists keep their
    * numbers. Nothing of the body changes.
    */
  def applyStyles(
      document: Document,
      template: DocumentRead
  ): Either[TemplateError, StylesApplied] =
    StyleAdoption
      .adopt(document, template)
      .map(adopted => StylesApplied(adopted.document, adopted.changed))
      .left
      .map {
        case AdoptionError.NoHead              => TemplateError.NoHead
        case AdoptionError.Invalid(violations) => TemplateError.Invalid(violations.map(_.render))
      }

  /** Whether `document` has the styles of `template` as [[applyStyles]] gives them: its defaults,
    * and each of its styles as it is.
    */
  def hasStylesOf(document: DocumentRead, template: DocumentRead): Boolean =
    StyleAdoption.hasStylesOf(document, template)
