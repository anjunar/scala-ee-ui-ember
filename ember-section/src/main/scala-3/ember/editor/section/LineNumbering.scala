package ember.editor.section

import ember.editor.core.*
import ember.editor.format.FormatPropertyType

// Line numbers (docs/WORD-LEVEL-PLAN.md, 5.7.10; WL9): Word's Line Numbers of the Layout group, a
// property of a section's setup and one of a paragraph. They stand beside `PageSetup`, whose case
// class 3.x keeps as it is: what a section shows is read through [[LineNumbering.of]].

/** When line numbers start again at the first number (`w:restart` of `w:lnNumType`). */
enum LineNumberRestart:

  /** On every page: Word's default. */
  case EachPage

  /** At the start of every section. */
  case EachSection

  /** Never: the numbers run on through the document, over every section that numbers its lines. */
  case Continuous

/** The line numbers of a section (`w:lnNumType`): every line of its body's text is counted, and
  * every `countBy`-th line shows its number in the margin before its column, `distance` from the
  * column's edge. A count of 0 numbers no line: a section that says so, after one that numbers its
  * lines, has none (D-WL79 makes a section inherit what it leaves out).
  *
  * Word counts the lines of the body's paragraphs, list items and headings; it does not count the
  * lines of tables, notes, headers, footers and text boxes, nor those of a paragraph with
  * [[SuppressLineNumbers]].
  *
  * @param start
  *   the number of the first line, from 1, as Word's dialog has it
  * @param distance
  *   from the column's start edge to the number's end, or `None` for Word's automatic distance
  */
final case class LineNumbering(
    countBy: Int = 1,
    start: Int = 1,
    distance: Option[Length] = None,
    restart: LineNumberRestart = LineNumberRestart.EachPage
) extends FormatProperty:
  if countBy < 0 || countBy > 100 then
    throw EditorContractViolation(s"Line numbers count by 0 to 100, as in Word: $countBy")
  if start < 1 || start > 32767 then
    throw EditorContractViolation(s"Line numbers start at 1 to 32767, as in Word: $start")
  distance.foreach(length =>
    if length.toEmu < 0 then
      throw EditorContractViolation(
        s"The distance of line numbers is not negative: ${length.toEmu}"
      )
  )

  def propertyId: PropertyId = LineNumbering.propertyId

  /** Whether the section numbers its lines. */
  def on: Boolean = countBy > 0

  /** Whether line `number` shows its number. */
  def shows(number: Int): Boolean = on && number % countBy == 0

object LineNumbering extends FormatPropertyType[LineNumbering]("ember.section.line-numbering/1"):

  /** No line numbers: what a section without the property shows, unless one before it has them. */
  val off: LineNumbering = LineNumbering(countBy = 0)

  /** Word's automatic distance from the text: a quarter of an inch. */
  val AutomaticDistance: Length = Length.emu(Length.PerInch / 4)

  // The answers for the documents asked about last, as `Sections.of` keeps its own.
  private val answers = DocumentAnswers[Vector[LineNumbering]]()

  /** The line numbers of each section of the body, in the order of [[Sections.of]]: a section that
    * says nothing of them has the section before's, the first section none.
    */
  def of(document: DocumentRead): Vector[LineNumbering] =
    answers.of(document) {
      var current = LineNumbering.off
      Sections.of(document).map { section =>
        val own = section.node.flatMap(document.node).flatMap {
          case marker: SectionNode     => marker.setup.get(LineNumbering)
          case first: FirstSectionNode => first.setup.get(LineNumbering)
          case _                       => None
        }
        own.foreach(value => current = value)
        current
      }
    }

  /** Whether any section of the body numbers its lines. */
  def any(document: DocumentRead): Boolean = of(document).exists(_.on)

/** Whether a paragraph's lines are left out of the line numbers (`w:suppressLineNumbers`): neither
  * numbered nor counted.
  */
final case class SuppressLineNumbers(on: Boolean) extends FormatProperty:
  def propertyId: PropertyId = SuppressLineNumbers.propertyId

object SuppressLineNumbers
    extends FormatPropertyType[SuppressLineNumbers]("ember.section.suppress-line-numbers/1")
