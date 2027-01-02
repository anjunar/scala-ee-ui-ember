package ember.editor.actions

import ember.editor.core.EditorError
import ember.editor.ribbon.{BoundItem, RibbonLabels}
import ember.editor.toolbar.*

/** From an editor's parts to the inspector a renderer draws: the sections of every addition, bound
  * to the items they name. All of it is headless.
  */
object InspectorSetup:

  /** The inspector of an editor.
    *
    * @param groups
    *   the toolbar's groups as the editor builds them
    * @param additions
    *   the editor's additions in use; those that are [[InspectorAddition]]s bring sections, and the
    *   items of those that are [[RibbonAddition]]s can be named; one that is a
    *   [[StructureAddition]] says which level the selection is about
    */
  def model(
      parts: EditorParts,
      groups: Vector[ToolbarGroup],
      additions: Vector[EditorAddition],
      options: InspectorOptions
  ): InspectorModel =
    val modules = options.base +: additions.collect { case addition: InspectorAddition =>
      addition
    }
    val ribbons  = additions.collect { case addition: RibbonAddition => addition }
    val language = parts.text.language
    // The application's words, then each module's, then the editor's own.
    val text = InspectorText.over(
      RibbonText.over(
        (modules.map(_.inspectorTexts(language)) ++ ribbons.map(_.ribbonTexts(language)))
          .foldLeft(parts.text)(_.orElse(_))
      )
    )
    val named = parts.withText(text).withPictures(options.pictures.orElse(parts.pictures))
    val items = groups.flatMap(_.items) ++
      modules.flatMap(_.inspectorItems(named)) ++ ribbons.flatMap(_.ribbonItems(named))
    val fragments = modules.map(_.inspector(named))
    val own       = new OwnChange()
    new InspectorModel(
      text,
      items.filterNot(item => options.hidden(item.id)),
      new Binding(named, items, options.hidden, own).bound(fragments.flatMap(_.sections)),
      fragments.flatMap(_.subjects).sortBy(_.order),
      own,
      additions
        .collectFirst { case addition: StructureAddition => addition }
        .map(_.structure(named.session, text, named.available))
    )

  /** Sections with the items they name; what there is no item for is left out. */
  private final class Binding(
      parts: EditorParts,
      items: Vector[ToolbarItem],
      hidden: Set[String],
      own: OwnChange
  ):

    private val text     = parts.text
    private val measures = new Measures(text)

    // The first item of an id, as a ribbon takes it.
    private val byId: Map[String, ToolbarItem] =
      items.reverseIterator.filterNot(item => hidden(item.id)).map(item => item.id -> item).toMap

    // One form of each dialog, however many sections show a part of it.
    private val forms = scala.collection.mutable.Map.empty[String, LiveForm]

    def bound(sections: Vector[InspectorSection]): Vector[BoundSection] =
      joined(sections.filterNot(section => hidden(section.id)))
        .sortBy(_.order)
        .flatMap { section =>
          val lines = section.lines.flatMap(line)
          Option.when(lines.nonEmpty)(
            new BoundSection(section, lines.map(_._1), lines.flatMap(_._2).distinct)
          )
        }

    // Sections of one id are one: an application adds its buttons to a module's.
    private def joined(sections: Vector[InspectorSection]): Vector[InspectorSection] =
      sections.foldLeft(Vector.empty[InspectorSection]) { (known, section) =>
        known.indexWhere(_.id == section.id) match
          case -1 => known :+ section
          case at => known.updated(at, known(at).joined(section))
      }

    private def line(line: InspectorLine): Option[(BoundLine, Option[LiveForm])] = line match
      case buttons: InspectorLine.Buttons =>
        Some(buttons.buttons.flatMap(button))
          .filter(_.nonEmpty)
          .map(found => new BoundLine.Buttons(found) -> None)
      case toggles: InspectorLine.Toggles =>
        Some(toggles.ids.flatMap(id => button(InspectorButton(id))))
          .filter(_.nonEmpty)
          .map(found => new BoundLine.Toggles(toggles.label, found) -> None)
      case value: InspectorLine.Value =>
        for
          item  <- byId.get(value.id)
          bound <- BoundItem.of(item, RibbonText.named(text))
        yield
          val kept = new ItemField(bound, label(item.id, item.label))
          new BoundLine.Fields(() => Vector(kept.read())) -> None
      case fields: InspectorLine.Fields =>
        byId.get(fields.dialog).collect { case dialog: ToolbarDialog =>
          val form = forms.getOrElseUpdate(dialog.id, new LiveForm(dialog.form))
          new BoundLine.Fields(() => fieldsOf(form, fields)) -> Some(form)
        }

    private def fieldsOf(form: LiveForm, line: InspectorLine.Fields): Vector[InspectorField] =
      val all    = form.fields
      val values = all.map(field => field.key -> field.value).toMap
      val those  =
        if line.keys.isEmpty then all else line.keys.flatMap(key => all.find(_.key == key))
      those
        .filter(field => !hidden(field.key) && line.conditions.get(field.key).forall(_(values)))
        .map(field =>
          InspectorField.of(
            field,
            label(field.key, field.label),
            line.icons.getOrElse(field.key, Map.empty),
            form,
            measures,
            own.run
          )
        )

    // An item says why it refuses a text once; its field shows both until the text is another.
    private final class ItemField(item: BoundItem, name: String):

      private var refused = Option.empty[(String, String)]

      own.onOther(() => refused = None)

      def read(): InspectorField = InspectorField.of(
        item,
        name,
        refused,
        () => ThemeColours.of(parts.session.document, text),
        value =>
          val done = own.run(InspectorField.write(item, value))
          refused = done.left.toOption.map(error => value -> error.message)
          done
        ,
        () => refused = None
      )

    private def button(button: InspectorButton): Option[BoundButton] =
      byId.get(button.id).flatMap {
        case item: (ToolbarAction | ToolbarDialog) =>
          Some(
            new BoundButton(
              item,
              button.label.getOrElse(label(item.id, item.label)),
              button.icon.orElse(iconOf(item)),
              button.removes,
              own.run
            )
          )
        case _ => None
      }

    private def iconOf(item: ToolbarItem): Option[String] = item match
      case action: ToolbarAction => action.icon
      case dialog: ToolbarDialog => dialog.icon
      case _                     => None

    // The shorter label of the inspector, or the item's own without its dialog's ellipsis.
    private def label(id: String, own: String): String =
      val key = s"inspector.$id"
      Some(text(key)).filter(_ != key).getOrElse(RibbonLabels.plain(RibbonLabels.panel(own)))

/** Tells the inspector's own changes of the document from all others. */
private[actions] final class OwnChange:

  private var working = false
  private var others  = Vector.empty[() => Unit]

  def run(change: => Either[EditorError, Unit]): Either[EditorError, Unit] =
    val before = working
    working = true
    try change
    finally working = before

  /** Calls `listener` after a change that was somebody else's. */
  def onOther(listener: () => Unit): Unit = others :+= listener

  def changed(): Unit = if !working then others.foreach(_())

/** An editor's inspector: its sections over the items, what is selected, and the forms its fields
  * come from. Whoever draws it calls [[refresh]] before it reads, and [[changed]] when the document
  * or the selection became another one.
  *
  * @param items
  *   the items the sections name theirs among; of two of one id the first counts
  * @param structure
  *   the document's levels, where it has any: the sections are those of the chosen one
  */
final class InspectorModel private[actions] (
    val text: ActionText,
    val items: Vector[ToolbarItem],
    val sections: Vector[BoundSection],
    subjects: Vector[InspectorSubject],
    own: OwnChange,
    val structure: Option[DocumentStructure] = None
):

  private val forms: Vector[LiveForm] = sections.flatMap(_.forms).distinct

  own.onOther(() => forms.foreach(_.forget()))

  /** The level of the document the sections are about; none in a document without levels. */
  def level: Option[StructureLevel] = structure.flatMap(_.path.current)

  private def isAbout(level: Option[StructureLevel], kinds: Set[String]): Boolean =
    level.forall(found => if kinds.isEmpty then found.isContent else kinds(found.kind))

  /** What is selected, with its icon. */
  def subject: Option[(String, String)] =
    val now = level
    now
      .filterNot(_.isContent)
      .map(found => found.icon -> found.subject)
      .orElse(
        subjects.iterator
          .filter(subject => isAbout(now, subject.levels))
          .flatMap(subject => subject.words().map(subject.icon -> _))
          .nextOption()
      )

  /** The sections that have to do with the selection, in their order: in a document with levels
    * those of the chosen one.
    */
  def showing: Vector[BoundSection] =
    val now = level
    sections.filter(found => isAbout(now, found.section.levels) && found.section.shows())

  /** Reads the document again, as far as the sections that show need it. */
  def refresh(): Unit = showing.flatMap(_.forms).distinct.foreach(_.refresh())

  /** Says that the document or the selection changed. Values the document did not take are let go
    * of then, unless the change is one of the inspector's own.
    */
  def changed(): Unit = own.changed()

/** A section with the items its lines name. */
final class BoundSection private[actions] (
    private[actions] val section: InspectorSection,
    val lines: Vector[BoundLine],
    private[actions] val forms: Vector[LiveForm]
):
  def id: String    = section.id
  def title: String = section.title
  def order: Int    = section.order

  /** Whether it is open until someone folds it. */
  def open: Boolean = section.open

/** A button of an inspector with its item, an action or a dialog. */
final class BoundButton private[actions] (
    val item: ToolbarAction | ToolbarDialog,
    val label: String,
    val icon: Option[String],
    val removes: Boolean,
    own: (=> Either[EditorError, Unit]) => Either[EditorError, Unit]
):

  def id: String = item.id

  def state: CommandState = item match
    case action: ToolbarAction => action.state()
    case dialog: ToolbarDialog => dialog.state()

  /** Runs the action, or hands the dialog's form to `open`. */
  def run(open: DialogForm => Unit): Either[EditorError, Unit] = item match
    case action: ToolbarAction => own(action.activate())
    case dialog: ToolbarDialog => dialog.form().map(open)

/** A line with the items it names. */
sealed trait BoundLine

object BoundLine:

  final class Buttons private[actions] (val buttons: Vector[BoundButton]) extends BoundLine

  final class Toggles private[actions] (val label: String, val toggles: Vector[BoundButton])
      extends BoundLine

  /** Fields under each other. Which there are may change with the document: a picture's dialog has
    * others than a paragraph's.
    */
  final class Fields private[actions] (read: () => Vector[InspectorField]) extends BoundLine:
    def fields: Vector[InspectorField] = read()
