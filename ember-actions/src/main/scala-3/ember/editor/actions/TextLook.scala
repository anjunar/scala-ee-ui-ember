package ember.editor.actions

import ember.editor.core.*
import ember.editor.format.{FontFamily, FontName, FontSize, ResolvedRunFormat}
import ember.editor.richtext.StandardMarks

/** How words look where an editor shows them.
  *
  * A document knows its styles and its marks. What the page around the editor makes of them, as the
  * style sheet of a site does, it knows nothing of; the tools show it all the same, because it is
  * what the author sees.
  */
trait TextLook:

  /** The look of the words at a node, a run or a block without one. `None` where the view does not
    * show the node, or does not show it yet as the document has it now.
    */
  def of(node: NodeId): Option[SeenText]

object TextLook:

  /** Nothing is seen: the tools show what the document says. */
  val none: TextLook = _ => None

/** What the view adds to the document's word about a text.
  *
  * @param font
  *   the font, where it is another than the document says
  * @param size
  *   the size, where it is another than the document says
  * @param bold
  *   whether the words are bold by what is around them, without a mark of their own
  * @param italic
  *   the same for italics
  */
final case class SeenText(
    font: Option[FontName] = None,
    size: Option[Length] = None,
    bold: Boolean = false,
    italic: Boolean = false
):

  /** Whether words without a mark of their own look as if they had this one. */
  def gives(mark: MarkId): Boolean =
    (bold && mark == StandardMarks.Strong.markId) ||
      (italic && mark == StandardMarks.Emphasis.markId)

  /** This look over a run's formatting: what the run's own marks state stands. */
  private[actions] def over(format: ResolvedRunFormat, own: MarkSet): ResolvedRunFormat =
    val seen = Vector(
      font.filterNot(_ => own.contains(FontFamily.markId)).map(FontFamily(_)),
      size.filterNot(_ => own.contains(FontSize.markId)).map(FontSize(_))
    ).flatten ++
      Vector(StandardMarks.Strong, StandardMarks.Emphasis).filter(mark =>
        gives(mark.markId) && MarkOff.stated(own, mark.markId).isEmpty
      )
    if seen.isEmpty then format else format.copy(marks = seen.foldLeft(format.marks)(_ + _))
