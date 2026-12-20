package ember.editor.browsersdt

import ember.editor.actions.*
import ember.editor.core.*
import ember.editor.document.ProfileAddition
import ember.editor.documentcontrol.{DocumentEditorView, DocumentViewAddition}
import ember.editor.ribbon.*
import ember.editor.sdt.*
import ember.editor.toolbar.*

/** The regions of a page in a `DocumentEditor`, as one of its additions: what an author does with
  * them in the toolbar or the ribbon, the frame of a region the layout places, and the question
  * whether a region whose place was deleted is to go for good.
  *
  * {{{
  * val profile = new DocumentProfile(additions = Vector(PageEditing.profile))
  * DocumentEditor.mount(element, Some(json), DocumentEditorOptions(
  *   profile = profile,
  *   additions = Vector(PageEditing, EditorRibbon.addition())
  * ))
  * }}}
  *
  * The editor's document is a page made by `Regions.compose`. A page whose layout says nothing is
  * edited like any other document: nothing is drawn on it.
  */
object PageEditing
    extends EditorAddition
    with RibbonAddition
    with InspectorAddition
    with DocumentViewAddition:

  /** The regions in a document profile: the nodes, the rules and the commands, JSON and HTML. */
  val profile: ProfileAddition = profileOf(PageBlocks.none)

  /** The regions on pages with more than text: the parts of add-ins, which are regions of their
    * own, and grids, which belong to the layout.
    *
    * {{{
    * new PageBlocks(alone = _.isInstanceOf[PartBlockNode], layout = WebCommands.isGrid)
    * }}}
    */
  def profileOf(blocks: PageBlocks): ProfileAddition =
    ProfileAddition(
      "regions",
      generator => Vector(SdtExtension(generator, blocks)),
      SdtJson.json,
      SdtHtml.html
    )

  private def words(text: ActionText): ActionText =
    text.orElse(PageText.forLanguage(text.language))

  /** What an author calls a region: what it says. */
  private[browsersdt] def nameOf(page: Document, key: RegionKey, text: ActionText): String =
    RegionPlaces
      .of(page)
      .find(_.key == key)
      .map(_.words(page))
      .filter(_.nonEmpty)
      .getOrElse(text("region-blank"))

  // ---------------------------------------------------------------------------------------------
  // The items
  // ---------------------------------------------------------------------------------------------

  private def items(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): Vector[ToolbarItem] =
    val word   = words(text)
    def page   = session.document
    def isPage = available() && !session.isDisposed && page.contains(RegionRestNode.fixedId)
    def here   =
      if isPage then RegionNode.atCaret(page, session.selection) else None
    def placed(region: RegionNode): Boolean =
      RegionPlaces.stateOf(page, region) == RegionState.Placed

    def run[A](command: EditorCommand[A], payload: A): Either[EditorError, Unit] =
      session
        .dispatch(TransactionMeta.labelled(command.name).withHistory(HistoryPolicy.Push))(
          command,
          payload
        )
        .flatMap(outcome =>
          if outcome.wasHandled then Right(()) else Left(ToolbarFailure(word("region-not-here")))
        )

    def about(run: RegionKey => Either[EditorError, Unit]): Either[EditorError, Unit] =
      here.fold(Left(ToolbarFailure(word("region-none"))))(region => run(region.key))

    def moves(move: RegionMove): Boolean =
      isPage && RegionMove.isPossible(page, session.selection, move)

    def item(id: String, icon: String, enabled: => Boolean)(
        act: => Either[EditorError, Unit]
    ): ToolbarAction =
      ToolbarAction(id, word(id), () => CommandState(enabled), () => act, icon = Some(icon))

    Vector(
      item("region-insert", "segment", isPage)(run(RegionCommands.Insert, ())),
      ToolbarGallery[RegionKey](
        "region-place",
        word("region-place"),
        () => choices(page, word),
        () => ValueState(isPage && RegionPlaces.of(page).nonEmpty, None),
        key => run(RegionCommands.Place, RegionTarget.behind(page, session.selection, key))
      ),
      item("region-up", "arrow_upward", moves(RegionMove.Up))(
        run(RegionCommands.Move, RegionMove.Up)
      ),
      item("region-down", "arrow_downward", moves(RegionMove.Down))(
        run(RegionCommands.Move, RegionMove.Down)
      ),
      item("region-split", "split_scene", here.exists(_.kind == RegionKind.Block))(
        run(RegionCommands.Split, ())
      ),
      item("region-join", "merge", here.exists(joins(page, _)))(run(RegionCommands.Join, ())),
      item("region-release", "arrow_downward", here.exists(placed))(
        about(run(RegionCommands.Release, _))
      ),
      item("region-hide", "playlist_remove", here.isDefined)(about(run(RegionCommands.Hide, _))),
      ToolbarDialog(
        "region-delete",
        word("region-delete"),
        () => CommandState(here.isDefined),
        () =>
          here.toRight(ToolbarFailure(word("region-none"))).map { region =>
            DialogForm(
              word("region-delete-title"),
              Vector(
                FormSection(
                  word("region-delete-question", nameOf(page, region.key, word)),
                  Vector.empty
                )
              ),
              _ => run(RegionCommands.Delete, region.key),
              apply = word("region-delete-yes"),
              cancel = word("region-delete-no")
            )
          },
        icon = Some("delete")
      )
    )

  /** The regions by their words, those the layout says nothing of first. */
  private def choices(page: Document, word: ActionText): Vector[GalleryEntry[RegionKey]] =
    RegionPlaces.of(page).sortBy(_.state == RegionState.Placed).map { region =>
      val name  = Some(region.words(page)).filter(_.nonEmpty).getOrElse(word("region-blank"))
      val label = region.state match
        case RegionState.InRest => name
        case RegionState.Placed => s"$name (${word("region-state-placed")})"
        case RegionState.Hidden => s"$name (${word("region-state-hidden")})"
      GalleryEntry(region.key, label, Preview())
    }

  /** Whether another region of blocks follows this one. */
  private def joins(page: Document, region: RegionNode): Boolean =
    region.kind == RegionKind.Block && page
      .parentOf(region.id)
      .zip(page.indexOfChild(region.id))
      .flatMap((parent, index) => page.childrenOf(parent).lift(index + 1))
      .flatMap(page.node)
      .exists {
        case next: RegionBlockNode => next.key != region.key
        case _                     => false
      }

  override def groups(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): Vector[ToolbarGroup] =
    Vector(ToolbarGroup(words(text)("regions"), items(session, text, available)))

  // ---------------------------------------------------------------------------------------------
  // The ribbon
  // ---------------------------------------------------------------------------------------------

  override def ribbonTexts(language: String): Map[String, String] = PageText.forLanguage(language)

  /** A group of Insert, the first there. */
  def ribbon(parts: EditorParts): RibbonFragment =
    def medium(item: String) = new Control.Button(item, ControlSize.Medium)
    val group                = new RibbonGroup(
      "regions",
      words(parts.text)("regions"),
      Vector(
        new GroupLayout(
          Vector(
            Column.Tall(new Control.Button("region-insert", ControlSize.Large)),
            Column.Tall(new Control.GalleryButton("region-place", ControlSize.Large)),
            Column.Stack(Vector("region-up", "region-down", "region-split").map(medium)),
            Column.Stack(Vector("region-join", "region-release").map(medium)),
            Column.Stack(Vector("region-hide", "region-delete").map(medium))
          )
        )
      ),
      icon = Some("toc"),
      essentials = Vector("region-insert", "region-place")
    )
    new RibbonFragment(
      groups = Vector(("insert", group, Place.First)),
      icons = Map("region-place" -> "toc")
    )

  // ---------------------------------------------------------------------------------------------
  // The inspector
  // ---------------------------------------------------------------------------------------------

  /** What one does with the region at the caret. */
  def inspector(parts: EditorParts): InspectorFragment =
    val session = parts.session
    def here    = RegionNode.atCaret(session.document, session.selection).isDefined
    new InspectorFragment().withSections(
      InspectorSection("region", words(parts.text)("region"), InspectorOrder.Around)(
        InspectorLine.buttons(
          InspectorButton("region-up"),
          InspectorButton("region-down"),
          InspectorButton("region-insert"),
          InspectorButton("region-split"),
          InspectorButton("region-join"),
          InspectorButton("region-release"),
          InspectorButton("region-hide"),
          InspectorButton("region-delete").removing
        )
      ).showing(here)
    )

  override def inspectorTexts(language: String): Map[String, String] =
    PageText.forLanguage(language)

  // ---------------------------------------------------------------------------------------------
  // The view
  // ---------------------------------------------------------------------------------------------

  def attach(shown: DocumentEditorView): Subscription =
    val layer = new RegionLayer(shown, words(shown.editor.options.text))
    Subscription(() => layer.dispose())
