package ember.editor.island.client

import ember.editor.actions.*
import ember.editor.addin.PartBlockNode
import ember.editor.browserhandles.{BrowserHandles, MenuHost}
import ember.editor.browserinspector.BrowserInspector
import ember.editor.browsersdt.PageEditing
import ember.editor.core.EditorSession
import ember.editor.document.DocumentProfile
import ember.editor.documentcontrol.DocumentEditorOptions
import ember.editor.icons.EmberIcons
import ember.editor.island.{PageWriting, Setup}
import ember.editor.ribbon.*
import ember.editor.sdt.{PageBlocks, RegionNode}
import ember.editor.table.Tables
import ember.editor.toolbar.ToolbarItem
import ember.editor.web.WebCommands
import ember.editor.webactions.WebAddition

/** The editor's tools as this author gets them: Ember's ribbon and inspector without what is for
  * sheets of paper, and for one who only writes also without what would change the layout. How the
  * author leaves them stays, whatever becomes of the editor below them.
  */
private[client] final class PageTools:

  private var ribbon    = new RibbonState(tab = Some("home"))
  private var inspector = new InspectorState()

  private var shows = PageTools.outlinedLast

  /** Whether the author has the page's structure shown. It stays so in the next editor, too: a site
    * may have an editor of its own for each device and each language.
    */
  def outlined: Boolean = shows

  def outlined_=(on: Boolean): Unit =
    shows = on
    PageTools.outlinedLast = on

  /** Both as texts, for an editor that is built again elsewhere. */
  def state: (String, String) = (ribbon.encode, inspector.encode)

  def state_=(kept: (String, String)): Unit =
    RibbonState.decode(kept._1).foreach(ribbon = _)
    InspectorState.decode(kept._2).foreach(inspector = _)

  def options(
      setup: Setup,
      profile: DocumentProfile,
      additions: Vector[EditorAddition],
      theme: RibbonTheme,
      session: () => Option[EditorSession]
  ): DocumentEditorOptions =
    // A web page is measured in pixels, the spaces of its paragraphs too.
    val words = ActionText.forLanguage(setup.language) ++
      (if setup.format.web.isDefined then Map("length-unit" -> "px") else Map.empty[String, String])
    val writes   = setup.writing == PageWriting.Content
    val pictures = setup.pictures.map(new PostedPictures(_, words))

    // A grid is a table as well, and one of the layout.
    def inTable = session().exists(session =>
      Tables
        .contextAt(session.document, session.selection)
        .exists(cell => RegionNode.around(session.document, cell.cell).nonEmpty)
    )
    val ribbonOptions = RibbonOptions()
      .withIcons(EmberIcons)
      .withTheme(theme)
      .withState(ribbon)
      .withOnState(state => ribbon = state)
      .withCustomize(
        if writes then PageTools.onlyWords(_, () => inTable) else PageTools.withoutPages
      )
    val shown = InspectorOptions()
      .withIcons(EmberIcons)
      .withTheme(theme)
      .withState(inspector)
      .withOnState(state => inspector = state)
      // There are no sheets the row of a table could be divided between.
      .withHidden("row-break")
    val inspectorOptions =
      if writes then shown.withBase(new WordsOnly(() => inTable)).withHidden("region") else shown

    DocumentEditorOptions(
      text = words,
      view = DocumentViewOption.FlowOnly,
      name = setup.label,
      profile = profile,
      additions = Option.when(setup.format.regions)(PageEditing).toVector ++
        Option.when(setup.format.web.isDefined && !writes)(new WebAddition()) ++
        Vector(new BrowserHandles(MenuHost.withIcons(EmberIcons))) ++ additions ++
        Vector(
          EditorRibbon.addition(pictures.fold(ribbonOptions)(ribbonOptions.withPictures)),
          new BrowserInspector(pictures.fold(inspectorOptions)(inspectorOptions.withPictures))
        )
    )

  /** The inspector's sections for an author who only writes: a grid is the layout's, so its cell is
    * no table of theirs.
    */
  private final class WordsOnly(inTable: () => Boolean) extends InspectorAddition:
    private val all = DocumentInspector.word

    override def inspectorItems(parts: EditorParts): Vector[ToolbarItem] = all.inspectorItems(parts)

    override def inspectorTexts(language: String): Map[String, String] =
      all.inspectorTexts(language)

    override def inspector(parts: EditorParts): InspectorFragment =
      val fragment = all.inspector(parts)
      new InspectorFragment(
        fragment.sections.map(section =>
          if section.order == InspectorOrder.Table then
            section.showing(section.shows() && inTable())
          else section
        ),
        fragment.subjects.map(subject =>
          if subject.order == InspectorOrder.Table then
            new InspectorSubject(
              subject.order,
              subject.icon,
              () => subject.words().filter(_ => inTable())
            )
          else subject
        )
      )

private[client] object PageTools:

  // For as long as the browser's page is there, whatever the site shows in it.
  private var outlinedLast = false

  /** What is more than text on a page ([[PageBlocks]]): a part has a region of its own, which says
    * the same in every language, and a grid arranges the regions of one layout. Who only writes
    * makes no new regions: a part stands in the one it is put into.
    */
  def blocks(writing: PageWriting): PageBlocks = writing match
    case PageWriting.Everything =>
      new PageBlocks(alone = _.isInstanceOf[PartBlockNode], layout = WebCommands.isGrid)
    case PageWriting.Content => new PageBlocks(layout = WebCommands.isGrid)

  /** Without what is for sheets of paper. A picture is turned from its menu. */
  private def withoutPages(ribbon: Ribbon): Ribbon =
    val left = without(ribbon, "pages")
    left.withHidden(left.hidden ++ Set("page-break", "image-rotate-right", "image-rotate-left"))

  /** Without a group of Insert: its commands are nowhere, so that they do not turn up on a tab
    * "More".
    */
  private def without(ribbon: Ribbon, group: String): Ribbon =
    val items = ribbon.tab("insert").flatMap(_.group(group)).toVector.flatMap(_.items)
    ribbon
      .mapTab("insert")(tab => tab.withGroups(tab.groups.filterNot(_.id == group)))
      .withHidden(ribbon.hidden ++ items)

  private def onlyWords(ribbon: Ribbon, inTable: () => Boolean): Ribbon =
    without(withoutPages(ribbon), "regions").mapTab("table")(tab =>
      tab.withContext(
        tab.context.map(found =>
          new RibbonContext(found.id, () => found.active() && inTable(), found.select, found.leave)
        )
      )
    )
