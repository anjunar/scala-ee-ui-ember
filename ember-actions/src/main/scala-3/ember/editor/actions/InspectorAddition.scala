package ember.editor.actions

import ember.editor.toolbar.ToolbarItem

/** What a module adds to an inspector, the pane beside a document with everything there is to set
  * about the selection: sections over the module's items and dialogs, and a name for what is
  * selected. Mixed into an [[EditorAddition]], which the inspector then finds among the editor's
  * additions by its type, as a ribbon finds a [[RibbonAddition]].
  *
  * An inspector has no commands of its own. Its buttons run the items a toolbar or a ribbon shows,
  * and its fields are those of the items' dialogs, each taken over as it is changed ([[LiveForm]]).
  */
trait InspectorAddition:

  /** Items the module has for an inspector alone. */
  def inspectorItems(parts: EditorParts): Vector[ToolbarItem] = Vector.empty

  /** Words the module brings for its sections; `inspector.<id>` is a shorter label for an item or a
    * field than its own. They go under the editor's text, whose own entries win.
    */
  def inspectorTexts(language: String): Map[String, String] = Map.empty

  /** The module's sections, labelled in the language of the parts' text. */
  def inspector(parts: EditorParts): InspectorFragment

/** What one module brings: its sections and what it calls a selection. */
final class InspectorFragment(
    val sections: Vector[InspectorSection] = Vector.empty,
    val subjects: Vector[InspectorSubject] = Vector.empty
):

  def withSections(more: InspectorSection*): InspectorFragment =
    new InspectorFragment(sections ++ more, subjects)

  def withSubject(more: InspectorSubject): InspectorFragment =
    new InspectorFragment(sections, subjects :+ more)

/** The name of what is selected, under the inspector's title: "Table, row 3, column 2".
  *
  * @param order
  *   which of several counts, the smallest first ([[InspectorOrder]])
  * @param words
  *   the name while there is such a thing; none while there is not
  * @param levels
  *   the kinds of levels it is about ([[LevelKind]]), in a document that has levels; those of the
  *   content without any
  */
final class InspectorSubject(
    val order: Int,
    val icon: String,
    val words: () => Option[String],
    val levels: Set[String]
):

  /** A subject of the content, in a document that has levels. */
  def this(order: Int, icon: String, words: () => Option[String]) =
    this(order, icon, words, Set.empty)

/** Where a section stands: what is selected itself first, then what it stands in. The numbers leave
  * room between them.
  */
object InspectorOrder:

  /** A thing that is selected as a whole: a picture, the part of an add-in. */
  val Thing: Int = 100

  /** The cell, the row and the table the selection is in. */
  val Table: Int = 200

  /** The selected text. */
  val Text: Int = 300

  /** The selected paragraphs. */
  val Paragraph: Int = 400

  /** What stands around them: a region, a band. */
  val Around: Int = 500

/** A section of an inspector: a heading that folds, and lines below it.
  *
  * @param id
  *   its name, by which an inspector remembers whether it is folded and an application leaves it
  *   out
  * @param order
  *   where it stands ([[InspectorOrder]]); sections of one number stand as they were given
  * @param shows
  *   whether the selection has to do with it
  * @param open
  *   whether it is open until someone folds it
  * @param levels
  *   the kinds of levels it is about ([[LevelKind]]); those of the content without any
  */
final class InspectorSection private (
    val id: String,
    val title: String,
    val order: Int,
    val lines: Vector[InspectorLine],
    val shows: () => Boolean,
    val open: Boolean,
    val levels: Set[String]
):

  /** This section, shown only while `when` says so. */
  def showing(when: => Boolean): InspectorSection =
    new InspectorSection(id, title, order, lines, () => when, open, levels)

  /** This section, folded until someone opens it. */
  def folded: InspectorSection =
    new InspectorSection(id, title, order, lines, shows, false, levels)

  /** This section with more lines after its own. */
  def withLines(more: InspectorLine*): InspectorSection =
    new InspectorSection(id, title, order, lines ++ more, shows, open, levels)

  /** This section, in a document that has levels shown only while one of these kinds is the chosen
    * one. A document without levels shows it wherever the selection has to do with it.
    */
  def at(kinds: String*): InspectorSection =
    new InspectorSection(id, title, order, lines, shows, open, levels ++ kinds)

  /** This section with the lines of another of the same id, shown where either is. Buttons that
    * meet stand together, those that take something away last.
    */
  private[actions] def joined(other: InspectorSection): InspectorSection =
    val both = (lines.lastOption, other.lines.headOption) match
      case (Some(mine: InspectorLine.Buttons), Some(more: InspectorLine.Buttons)) =>
        val (removing, others) = (mine.buttons ++ more.buttons).partition(_.removes)
        (lines.init :+ new InspectorLine.Buttons(others ++ removing)) ++ other.lines.tail
      case _ => lines ++ other.lines
    new InspectorSection(
      id,
      title,
      order,
      both,
      () => shows() || other.shows(),
      open,
      levels ++ other.levels
    )

object InspectorSection:

  def apply(id: String, title: String, order: Int)(lines: InspectorLine*): InspectorSection =
    new InspectorSection(id, title, order, lines.toVector, () => true, true, Set.empty)

/** A line of a section. What it names and the editor does not have is left out, and so is a line
  * with nothing left and a section without lines.
  */
sealed trait InspectorLine

object InspectorLine:

  /** Commands as buttons with their icons and words, two beside each other; the last one alone
    * takes the whole line.
    */
  final class Buttons private[actions] (val buttons: Vector[InspectorButton]) extends InspectorLine

  /** Commands that are on or off, as a row of icons: bold, italic, underlined. */
  final class Toggles private[actions] (val label: String, val ids: Vector[String])
      extends InspectorLine

  /** The value of an item beside its name: a choice, a font, a colour, a number. An action that is
    * on or off is a box to tick.
    */
  final class Value private[actions] (val id: String) extends InspectorLine

  /** Fields of a dialog, by their keys and in their order, all of them without any.
    *
    * @param dialog
    *   the id of the [[ember.editor.toolbar.ToolbarDialog]] whose form has them
    * @param icons
    *   the icons of a choice's options, by the field's key and the option's value: such a choice is
    *   a row of icons
    * @param conditions
    *   when a field is there, by its key and the values of all: the second colour of a gradient
    *   once there is a first
    */
  final class Fields private[actions] (
      val dialog: String,
      val keys: Vector[String],
      val icons: Map[String, Map[String, String]],
      val conditions: Map[String, Map[String, String] => Boolean]
  ) extends InspectorLine:

    /** These fields, the choice `key` as a row of icons. */
    def withIcons(key: String, options: (String, String)*): Fields =
      new Fields(dialog, keys, icons + (key -> options.toMap), conditions)

    /** These fields, `key` only while the form's values are such that it says something. */
    def only(keys: String*)(when: Map[String, String] => Boolean): Fields =
      new Fields(dialog, this.keys, icons, conditions ++ keys.map(_ -> when))

  def buttons(ids: String*): Buttons = new Buttons(ids.toVector.map(InspectorButton(_)))

  def buttons(first: InspectorButton, more: InspectorButton*): Buttons =
    new Buttons(first +: more.toVector)

  def toggles(label: String, ids: String*): Toggles = new Toggles(label, ids.toVector)

  def value(id: String): Value = new Value(id)

  def fields(dialog: String, keys: String*): Fields =
    new Fields(dialog, keys.toVector, Map.empty, Map.empty)

/** A command as a button of an inspector.
  *
  * @param icon
  *   an icon in place of the item's own
  * @param removes
  *   whether it takes something away, which a renderer shows in a colour of its own
  * @param label
  *   what it is called in this section, in place of the inspector's word for the item
  */
final class InspectorButton private (
    val id: String,
    val icon: Option[String],
    val removes: Boolean,
    val label: Option[String]
):

  def withIcon(name: String): InspectorButton =
    new InspectorButton(id, Some(name), removes, label)

  def withLabel(text: String): InspectorButton =
    new InspectorButton(id, icon, removes, Some(text))

  def removing: InspectorButton = new InspectorButton(id, icon, true, label)

object InspectorButton:

  def apply(id: String): InspectorButton = new InspectorButton(id, None, false, None)
