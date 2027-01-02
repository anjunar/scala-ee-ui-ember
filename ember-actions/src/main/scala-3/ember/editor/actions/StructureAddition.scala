package ember.editor.actions

import ember.editor.core.*

/** What a module adds to an editor whose documents are made of more than paragraphs: the levels
  * around the text, such as the bands and grids of a web page. Mixed into an [[EditorAddition]],
  * which the editor finds among its additions by its type: its status bar shows the way to the
  * caret, its surface frames the chosen level, and an inspector shows that level's fields alone.
  */
trait StructureAddition:

  /** The levels of `session`'s document, named in `text`'s language; `available` says whether the
    * editor takes commands now.
    */
  def structure(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): DocumentStructure

/** The levels a document is made of, at the selection and everywhere. */
trait DocumentStructure:

  /** The levels the selection stands in. */
  def path: StructurePath

  /** Every level of the document except its content, each before what is in it. */
  def all: Vector[StructureLevel]

  /** What a level consists of: the cells of a grid. */
  def parts(level: StructureLevel): Vector[StructureLevel]

  /** The levels to change between from here with a short word for each, the innermost first. */
  def near: Vector[(StructureLevel, String)]

  /** Chooses a level: what the commands and the inspector are about then. */
  def choose(level: StructureLevel): Either[EditorError, Unit]

  /** Chooses the level around the chosen one; passes at the last. */
  def outward(): Either[UpdateError, DispatchOutcome]

  /** Leaves a chosen level for the caret there was before; passes where none is chosen. */
  def inward(): Either[UpdateError, DispatchOutcome]

  /** Whether the whole document shows what it is made of. */
  def outlined: Boolean

  def outline(on: Boolean): Either[EditorError, Unit]

  /** What the way to the caret is called. */
  def pathLabel: String

  /** What showing the whole structure is called. */
  def outlineLabel: String

/** The levels the selection stands in, from the outermost to the text, and which one is chosen.
  *
  * @param isHeld
  *   whether somebody chose that level; else it is what the selected cells come to
  */
final class StructurePath(
    val levels: Vector[StructureLevel],
    val at: Int,
    val isHeld: Boolean = false
):

  /** The level the selection is about: the content while there is but a caret. */
  def current: Option[StructureLevel] = levels.lift(at)

  /** The level chosen as a whole, none while the selection is in the content. */
  def chosen: Option[StructureLevel] = current.filterNot(_.isContent)

object StructurePath:
  val empty: StructurePath = new StructurePath(Vector.empty, -1)

/** One level of what a document is made of. */
trait StructureLevel:

  /** Tells it from every other level of the document, and stays while the document changes. */
  def key: String

  /** What it is, for the sections of an inspector ([[LevelKind]]). */
  def kind: String

  def icon: String

  /** What it is called: "Grid · Prices", "Cell 2". */
  def title: String

  /** What a frame adds to the title, such as the shares of its columns. */
  def detail: Option[String]

  /** What an inspector says is selected: "Grid “Prices” · 3 columns". */
  def subject: String

  /** The attribute and its value by which a view finds the level's element; none where no single
    * one shows it, as with several selected cells.
    */
  def mark: Option[(String, String)]

  def isContent: Boolean = kind == LevelKind.Content

/** The kinds of levels the editors' modules know. A module may have others: a kind is but the name
  * a level and an inspector's section share ([[InspectorSection.at]]).
  */
object LevelKind:

  /** What is in the document itself: a paragraph, a picture. */
  val Content: String = "content"

  /** A table that shows as one, and its cells. */
  val Table: String = "table"
  val Cell: String  = "cell"

  /** A table that arranges what it holds, and its cells. */
  val Grid: String     = "grid"
  val GridCell: String = "grid-cell"

  /** A band across a web page. */
  val Band: String = "band"
