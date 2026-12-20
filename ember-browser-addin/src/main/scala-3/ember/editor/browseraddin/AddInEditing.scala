package ember.editor.browseraddin

import ember.editor.actions.*
import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.documentcontrol.*
import ember.editor.ribbon.*
import ember.editor.richtext.RichText
import ember.editor.toolbar.*

import scala.collection.mutable

/** The add-ins in a `DocumentEditor`, as one of its additions: the catalogue under Insert, a part's
  * settings, its frame while it is selected, a contextual tab, the add-ins' own ribbon and their
  * panes. It works with the editor's toolbar and with a ribbon. In an editor with an inspector the
  * settings of the selected part stand there and not in a dialog.
  *
  * The editor's profile has the same add-ins ([[BrowserAddIns.profile]]). An editor mounted for a
  * component (`DocumentEditor.mountFor`) gives the parts, the forms and the panes that component's
  * tree; it may open the settings in windows of its own ([[PartWindows]]).
  */
final class AddInEditing private[browseraddin] (addIns: BrowserAddIns, windows: PartWindows)
    extends EditorAddition
    with RibbonAddition
    with InspectorAddition
    with InspectorPanelAddition
    with DocumentViewAddition:

  private def words(text: ActionText): ActionText =
    text.orElse(AddInText.forLanguage(text.language))

  // ---------------------------------------------------------------------------------------------
  // The items
  // ---------------------------------------------------------------------------------------------

  private def items(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): Vector[ToolbarItem] =
    val word                              = words(text)
    val state                             = AddInState.of(session)
    def picked: Option[PartNode]          = PartContexts.selected(session)
    def refused(key: String): EditorError = ToolbarFailure(word(key))

    val catalogue = ToolbarGallery[PartKey](
      "part-insert",
      word("part-insert"),
      () => addIns.offered.map(part => GalleryEntry(part.key, part.title, Preview())),
      () => ValueState(available() && addIns.offered.nonEmpty, None),
      key =>
        addIns.offered.find(_.key == key) match
          case None       => Left(refused("not-available"))
          case Some(part) => insert(session, state, part, refused("no-place"))
    )
    val settings = ToolbarAction(
      "part-settings",
      word("part-settings"),
      () => CommandState(available() && picked.exists(hasForm(session, _))),
      () =>
        picked match
          case None       => Left(refused("no-part"))
          case Some(part) =>
            if hasForm(session, part) then state.openSettings(part.id)
            else Left(refused("no-settings"))
      ,
      icon = Some("tune")
    )
    val remove = ToolbarAction(
      "part-delete",
      word("part-delete"),
      () => CommandState(available() && picked.isDefined),
      () => delete(session, word),
      icon = Some("delete")
    )
    (Option.when(addIns.offered.nonEmpty)(catalogue) ++ Vector(settings, remove)).toVector ++
      panes.map { (id, pane) =>
        ToolbarAction(
          id,
          pane.title,
          () => CommandState(available(), Some(state.pane.contains(id).toString)),
          () =>
            state.showPane(Option.unless(state.pane.contains(id))(id))
            Right(())
          ,
          icon = Some("view_sidebar")
        )
      }

  /** Deletes the selected part. */
  private[browseraddin] def delete(
      session: EditorSession,
      text: ActionText
  ): Either[EditorError, Unit] =
    if PartContexts.selected(session).isEmpty then Left(ToolbarFailure(text("no-part")))
    else
      session
        .dispatch(TransactionMeta.labelled("addin.delete").withHistory(HistoryPolicy.Push))(
          RichText.DeleteBackward,
          ()
        )
        .map(_ => ())

  /** The panes of the add-ins that are switched on, by their ids in the editor. */
  private[browseraddin] def panes: Vector[(String, PaneType)] =
    addIns.active.flatMap(own =>
      own.panes.map(pane => s"pane-${own.addIn.manifest.id.value}-${pane.id}" -> pane)
    )

  private def hasForm(session: EditorSession, part: PartNode): Boolean =
    formOf(session, part).isDefined

  private def insert[S](
      session: EditorSession,
      state: AddInState,
      part: PartType[S],
      noPlace: EditorError
  ): Either[EditorError, Unit] =
    val before = PartNode.all(session.document).map(_.id).toSet
    session
      .dispatch(TransactionMeta.labelled("addin.insert").withHistory(HistoryPolicy.Push))(
        AddInCommands.InsertPart,
        PartPayload.of(part)
      )
      .flatMap(outcome => if outcome.wasHandled then Right(()) else Left(noPlace))
      .map { _ =>
        // A part that has to be told something first asks at once, as a picture asks for its file.
        if part.check(part.defaults).nonEmpty then
          PartNode
            .all(session.document)
            .find(node => !before(node.id))
            .filter(hasForm(session, _))
            .foreach(node => state.openSettings(node.id))
      }

  override def groups(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): Vector[ToolbarGroup] =
    Vector(ToolbarGroup(words(text)("addins"), items(session, text, available)))

  // ---------------------------------------------------------------------------------------------
  // The ribbon
  // ---------------------------------------------------------------------------------------------

  private def ownRibbons: Vector[RibbonAddition] = addIns.active.flatMap(_.ribbon)

  override def ribbonItems(parts: EditorParts): Vector[ToolbarItem] =
    ownRibbons.flatMap(_.ribbonItems(parts))

  override def ribbonTexts(language: String): Map[String, String] =
    ownRibbons.map(_.ribbonTexts(language)).foldLeft(AddInText.forLanguage(language))(_ ++ _)

  /** The catalogue and the panes in a group of Insert, after the illustrations, or on the one tab
    * of a ribbon without Insert; the settings of a selected part on a contextual tab; then what the
    * add-ins add themselves.
    */
  def ribbon(parts: EditorParts): RibbonFragment =
    val word                 = words(parts.text)
    def large(item: String)  = Column.Tall(new Control.Button(item, ControlSize.Large))
    def medium(item: String) = new Control.Button(item, ControlSize.Medium)
    val open                 = panes.map(_._1)

    val insert = new RibbonGroup(
      "addins",
      word("addins"),
      Vector(
        new GroupLayout(
          Option
            .when(addIns.offered.nonEmpty)(
              Column.Tall(new Control.GalleryButton("part-insert", ControlSize.Large))
            )
            .toVector ++ open.map(medium).grouped(3).map(Column.Stack(_))
        )
      ),
      icon = Some("playlist_add"),
      essentials = Vector("part-insert").filter(_ => addIns.offered.nonEmpty)
    )
    val part = new RibbonTab(
      "part",
      word("part-tab"),
      Vector(
        new RibbonGroup(
          "part",
          word("part-group"),
          Vector(GroupLayout.of(large("part-settings"), large("part-delete"))),
          icon = Some("tune"),
          essentials = Vector("part-settings", "part-delete")
        )
      ),
      context = Some(PartContexts.any(parts.session)),
      touch = Vector("part-settings", "part-delete")
    )
    val own = new RibbonFragment(
      tabs = Vector(part -> Place.Last),
      groups =
        if insert.items.isEmpty then Vector.empty
        else Vector(("insert", insert, Place.After("illustrations", "tables"))),
      icons = Map("part-insert" -> "playlist_add")
    )
    ownRibbons.map(_.ribbon(parts)).foldLeft(own) { (all, next) =>
      new RibbonFragment(
        all.tabs ++ next.tabs,
        all.groups ++ next.groups,
        all.quickAccess ++ next.quickAccess,
        all.hidden ++ next.hidden,
        all.icons ++ next.icons
      )
    }

  // ---------------------------------------------------------------------------------------------
  // The inspector
  // ---------------------------------------------------------------------------------------------

  private def ownInspectors: Vector[InspectorAddition] =
    addIns.active.flatMap(_.ribbon).collect { case own: InspectorAddition => own }

  override def inspectorItems(parts: EditorParts): Vector[ToolbarItem] =
    ownInspectors.flatMap(_.inspectorItems(parts))

  override def inspectorTexts(language: String): Map[String, String] =
    ownInspectors.map(_.inspectorTexts(language)).foldLeft(AddInText.forLanguage(language))(_ ++ _)

  /** The name of the selected part, and what can be done with it; its settings are a panel
    * ([[inspectorPanel]]), or a button where the form needs a window. An add-in whose ribbon is an
    * `InspectorAddition` too adds its own.
    */
  def inspector(parts: EditorParts): InspectorFragment =
    val word     = words(parts.text)
    val session  = parts.session
    def selected = PartContexts.selected(session)
    val own      = InspectorFragment()
      .withSubject(
        new InspectorSubject(
          InspectorOrder.Thing,
          "widgets",
          () =>
            selected.map(part =>
              word("part-subject").replace("%s", addIns.registry.titleOf(part.payload.key))
            )
        )
      )
      .withSections(
        InspectorSection("part-content", word("part-content"), InspectorOrder.Thing)(
          InspectorLine.buttons("part-settings")
        ).showing(selected.flatMap(formOf(session, _)).exists(form => windows.takes(form.form))),
        InspectorSection("part-actions", word("part-actions"), InspectorOrder.Thing + 50)(
          InspectorLine.buttons(InspectorButton("part-delete").removing)
        ).showing(selected.isDefined)
      )
    ownInspectors.map(_.inspector(parts)).foldLeft(own) { (all, next) =>
      new InspectorFragment(all.sections ++ next.sections, all.subjects ++ next.subjects)
    }

  /** The form of the selected part. */
  def inspectorPanel(editor: DocumentEditor): Option[InspectorPanel] =
    val session = editor.session
    for
      part <- PartContexts.selected(session)
      form <- formOf(session, part)
      if !windows.takes(form.form)
    yield
      val word = words(editor.options.text)
      new InspectorPanel(
        "part-content",
        part.id.value,
        word("part-content"),
        InspectorOrder.Thing,
        new PartPanel(_, editor, addIns, part.id, word)
      )

  private def formOf(session: EditorSession, part: PartNode): Option[OpenForm[?]] =
    OpenForm.of(addIns, session, part)

  // ---------------------------------------------------------------------------------------------
  // The view
  // ---------------------------------------------------------------------------------------------

  def attach(shown: DocumentEditorView): Subscription =
    val layer = new PartLayer(
      shown,
      addIns,
      this,
      AddInState.of(shown.editor.session),
      windows,
      words(shown.editor.options.text)
    )
    Subscription(() => layer.dispose())

/** What the items of one session share with the view that shows it: how the settings are opened,
  * and which pane is. The pane stays open over a switch between pages and the continuous surface.
  */
private[browseraddin] final class AddInState private ():

  private var opener    = Option.empty[NodeId => Either[EditorError, Unit]]
  private var opened    = Option.empty[String]
  private var listeners = Vector.empty[(Long, () => Unit)]
  private var next      = 0L

  def openSettings(id: NodeId): Either[EditorError, Unit] =
    opener.fold(Left(ToolbarFailure("The editor shows no view.")))(_(id))

  /** Lets a view open the settings, until the answer is disposed. */
  def settingsOpenWith(open: NodeId => Either[EditorError, Unit]): Subscription =
    opener = Some(open)
    Subscription(() => if opener.exists(_ eq open) then opener = None)

  /** The pane that is open, by its id. */
  def pane: Option[String] = opened

  def showPane(id: Option[String]): Unit =
    if id != opened then
      opened = id
      listeners.foreach(_._2())

  def onPane(listener: () => Unit): Subscription =
    next += 1
    val handle = next
    listeners :+= (handle -> listener)
    Subscription(() => listeners = listeners.filterNot(_._1 == handle))

private[browseraddin] object AddInState:

  private val known = mutable.ArrayBuffer.empty[(EditorSession, AddInState)]

  /** The state over `session`: the same for every view of it. */
  def of(session: EditorSession): AddInState =
    known.filterInPlace((known, _) => !known.isDisposed)
    known.find(_._1 eq session).map(_._2).getOrElse {
      val state = new AddInState()
      known += session -> state
      state
    }
