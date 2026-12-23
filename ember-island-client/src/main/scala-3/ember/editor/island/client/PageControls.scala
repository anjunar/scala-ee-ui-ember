package ember.editor.island.client

import com.anjunar.scalaee.property.ReadOnlyProperty
import com.anjunar.scalaee.ui.browser.IslandElement
import ember.editor.actions.*
import ember.editor.browseraddin.PartContexts
import ember.editor.core.*
import ember.editor.field.{FieldCommands, FieldKind}
import ember.editor.island.{IslandText, Names, Protocol, Setup}
import ember.editor.json.JsonValue
import ember.editor.ribbon.*
import ember.editor.toolbar.*

/** What the page adds to the editor: its tabs and groups in the ribbon, its sections in the
  * inspector, and the fields of its records under Insert. What a control does is the page's; the
  * editor tells it which one was used.
  */
private[client] final class PageControls(
    island: IslandElement,
    setup: Setup,
    states: ReadOnlyProperty[String]
) extends EditorAddition
    with RibbonAddition
    with InspectorAddition:

  import Protocol.*

  private val word = IslandText.forLanguage(setup.language)

  private val buttons: Vector[Setup.Button] =
    (setup.tabs.flatMap(_.groups) ++ setup.groups.map(_._2)).flatMap(_.buttons) ++
      setup.sections.flatMap(_.buttons)

  private var now     = JsonValue.obj()
  private var nowText = ""

  private def state(kind: String): JsonValue.Obj =
    if states.get != nowText then
      nowText = states.get
      now = read(nowText).getOrElse(JsonValue.obj())
    now.inner(kind).getOrElse(JsonValue.obj())

  private def control(id: String): JsonValue.Obj =
    state("controls").inner(id).getOrElse(JsonValue.obj())

  private def use(
      session: EditorSession,
      id: String,
      value: Option[String] = None
  ): Either[EditorError, Unit] =
    island.tell(
      Names.Command,
      write(obj("id" -> id, "value" -> value, "selection" -> selection(session.selection)))
    )
    Right(())

  private def items(session: EditorSession, available: () => Boolean): Vector[ToolbarItem] =
    buttons.map { button =>
      ToolbarAction(
        button.id,
        button.name,
        () => {
          val state = control(button.id)
          val on    = state.get("on").collect { case JsonValue.Bool(on) => on.toString }
          CommandState(state.isOn("enabled"), on)
        },
        () => use(session, button.id),
        icon = Some(button.icon)
      )
    } ++ setup.choices.map { choice =>
      ToolbarChoice[String](
        choice.id,
        choice.name,
        choice.values.map(ToolbarOption(_, _)),
        () => {
          val state = control(choice.id)
          ValueState(state.isOn("enabled"), state.text("value"))
        },
        value =>
          if control(choice.id).text("value").contains(value) then Right(())
          else use(session, choice.id, Some(value))
      )
    } ++ Option.when(hasFields)(
      ToolbarGallery[String](
        "page-field",
        word("page-field"),
        () => setup.fields.map(field => GalleryEntry(field.name, field.title, Preview())),
        () => ValueState(available(), None),
        name => PageControls.insertField(session, name, word("page-field-none"))
      )
    )

  private def hasFields: Boolean = setup.format.fields && setup.fields.nonEmpty

  override def ribbonItems(parts: EditorParts): Vector[ToolbarItem] =
    items(parts.session, parts.available)

  override def ribbonTexts(language: String): Map[String, String] =
    IslandText.entries(setup.language) ++
      buttons.filter(_.tip.nonEmpty).map(button => s"tip.${button.id}" -> button.tip)

  def ribbon(parts: EditorParts): RibbonFragment =
    val fields = Option.when(hasFields)(
      (
        "insert",
        new RibbonGroup(
          "page-fields",
          word("page-fields"),
          Vector(
            GroupLayout.of(Column.Tall(new Control.GalleryButton("page-field", ControlSize.Large)))
          ),
          icon = Some("variable_insert"),
          essentials = Vector("page-field")
        ),
        Place.First
      )
    )
    new RibbonFragment(
      tabs = setup.tabs.map(tab =>
        new RibbonTab(tab.id, tab.name, tab.groups.map(group)) -> Place.Last
      ),
      groups = fields.toVector ++ setup.groups.map((tab, of, place) => (tab, group(of), place)),
      icons = Map("page-field" -> "variable_insert")
    )

  private def group(of: Setup.Group): RibbonGroup =
    val (large, small) = of.buttons.partition(_.large)
    new RibbonGroup(
      of.id,
      of.name,
      Vector(
        new GroupLayout(
          large.map(button => Column.Tall(new Control.Button(button.id, ControlSize.Large))) ++
            small
              .map(button => new Control.Button(button.id, ControlSize.Medium))
              .grouped(3)
              .map(Column.Stack(_))
        )
      ),
      icon = Some(of.icon).filter(_.nonEmpty),
      essentials = large.map(_.id)
    )

  override def inspectorItems(parts: EditorParts): Vector[ToolbarItem] =
    items(parts.session, parts.available)

  /** The page's sections, around the settings of the selected part. */
  def inspector(parts: EditorParts): InspectorFragment =
    def isPart = PartContexts.selected(parts.session).isDefined
    new InspectorFragment().withSections(setup.sections.map { section =>
      val order = if section.above then InspectorOrder.Thing - 10 else InspectorOrder.Thing + 50
      InspectorSection(section.id, section.name, order)(lines(section.lines)*)
        .showing(isPart && state("sections").isOn(section.id))
    }*)

  // Buttons that follow each other stand together.
  private def lines(of: Vector[(String, Boolean)]): Vector[InspectorLine] =
    if of.isEmpty then Vector.empty
    else if of.head._2 then InspectorLine.value(of.head._1) +: lines(of.tail)
    else
      val (buttons, rest) = of.span(!_._2)
      InspectorLine.buttons(buttons.map(_._1)*) +: lines(rest)

private[client] object PageControls:

  def insertField(session: EditorSession, name: String, noPlace: String): Either[EditorError, Unit] =
    session
      .dispatch(TransactionMeta.labelled("page.field").withHistory(HistoryPolicy.Push))(
        FieldCommands.InsertField,
        FieldKind.MergeField(name)
      )
      .flatMap(outcome => Either.cond(outcome.wasHandled, (), ToolbarFailure(noPlace)))
