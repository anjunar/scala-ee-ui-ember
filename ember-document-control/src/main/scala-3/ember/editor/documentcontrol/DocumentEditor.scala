package ember.editor.documentcontrol

import com.anjunar.scalaee.ui.browser.{DomNodes, UiBrowser}
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import ember.editor.actions.*
import ember.editor.browser.*
import ember.editor.browserdecoration.BrowserDecorations
import ember.editor.browsersupport.{EditorBindings, HistoryBindings, TableBindings, TableColumnResize, TableSelectionView}
import ember.editor.clipboard.*
import ember.editor.core.*
import ember.editor.decoration.{DecorationLayer, SpellChecker, SpellingDecorations}
import ember.editor.document.*
import ember.editor.format.TextBlocks
import ember.editor.history.*
import ember.editor.html.RenderProfile
import ember.editor.search.FindReplace
import ember.editor.input.*
import ember.editor.json.DocumentJson
import ember.editor.richtext.StandardMarks
import ember.editor.toolbar.{EditorToolbar, ToolbarGroup}
import ember.editor.ui.{DocumentView, ProjectedView, ViewPlace}
import org.scalajs.dom

import scala.scalajs.js

/** What a [[DocumentEditor]] is made with.
  *
  * @param text
  *   the labels of its toolbar and dialogs, in their language
  * @param view
  *   how it shows the document: the continuous surface or pages to begin with, or the continuous
  *   surface only
  * @param name
  *   the accessible name of the document surface; the toolbar is named after it
  * @param profile
  *   the Word profile: which links and images the document may hold
  * @param spelling
  *   a dictionary of the application's, to check spelling with in place of the browser's own: the
  *   same as on JavaFX
  * @param pages
  *   what the page module gives (`PageViews.pages` of `ember-page`), for an editor that shows
  *   pages; it adds the sections to the profile. Without it, or with
  *   [[DocumentViewOption.FlowOnly]], there are no pages and the profile stays as it is.
  * @param additions
  *   toolbar groups the application adds after the editor's own, as the page module's Layout group
  *   (`PageActions` of `ember-page-actions`); those about pages are left out where there are none
  */
final case class DocumentEditorOptions(
    text: ActionText = ActionText.English,
    view: DocumentViewOption = DocumentViewOption.Flow,
    name: String = "Document",
    profile: DocumentProfile = new DocumentProfile(),
    spelling: Option[SpellChecker] = None,
    pages: Option[DocumentPages] = None,
    additions: Vector[EditorAddition] = Vector.empty
):

  /** The pages, unless the view is the continuous surface only. */
  private[documentcontrol] def pagesInUse: Option[DocumentPages] =
    if view == DocumentViewOption.FlowOnly then None else pages

  /** The profile with the pages' addition where there are pages. */
  private[documentcontrol] def profileInUse: DocumentProfile =
    pagesInUse.fold(profile)(_.profile(profile))

  /** The additions the editor shows: those about pages only where there are pages. */
  private[documentcontrol] def additionsInUse: Vector[EditorAddition] =
    additions.filter(addition => !addition.needsPages || pagesInUse.isDefined)

  /** The addition whose chrome stands in the toolbar's place, if there is one: the last. */
  private[documentcontrol] def chromeInUse: Option[EditorChromeAddition] =
    additionsInUse.collect { case addition: EditorChromeAddition => addition }.lastOption

  /** The addition that brings the inspector, if there is one: the last. */
  private[documentcontrol] def inspectorInUse: Option[EditorInspectorAddition] =
    additionsInUse.collect { case addition: EditorInspectorAddition => addition }.lastOption

/** The editor of the Word profile in the browser (docs/WORD-LEVEL-PLAN.md, 5.12): a toolbar of the
  * profile's actions over the editable document, which shows the formatting `ember-format`
  * resolves, with tab stops, the style gallery and the font and paragraph dialogs. Its value is
  * Ember JSON. The Markdown control (`ember-control`) stays beside it.
  *
  * The shell grows with each phase of the plan; in WL3 it is the toolbar and the continuous
  * surface, whose tables take a cell selection dragged across them and column edges dragged. Tab
  * types a tab character, or moves a list item; Escape, then Tab, leaves the editor. Pasted HTML
  * keeps Word's styles, as the profile's import reads them. Since WL4 it finds and replaces over
  * every story (Ctrl+F or Ctrl+H for the dialog, F3 and Shift+F3 to find again), its matches
  * painted as decorations; the browser's own spell check works in it, in the language of each run.
  * Since WL5 it shows pages where the options give the page module's addition, and switches between
  * them and the continuous surface ([[showPages]]) with the selection and the history kept.
  *
  * An addition may bring another command surface, a ribbon ([[EditorChromeAddition]],
  * docs/RIBBON-PLAN.md): it then stands where the toolbar would be, and no toolbar is mounted.
  * Another may bring a pane with the fields of what is selected ([[EditorInspectorAddition]]).
  *
  * `mount` puts it into a container, which it owns until `dispose`.
  */
final class DocumentEditor private (
    container: dom.Element,
    document: Document,
    val options: DocumentEditorOptions,
    resolved: ResolvedExtensions,
    val history: History,
    /** The component the editor belongs to, if it was mounted for one
      * ([[DocumentEditor.mountFor]]).
      */
    val owner: Option[AbstractComponent]
):

  private val holder      = new CompositionHolder()
  private val profile     = options.profileInUse
  private val chromeAdded = options.chromeInUse
  private val pageSupport = options.pagesInUse
  private val toolbarHost = container.ownerDocument.createElement("div")
  private val rulerHost   = container.ownerDocument.createElement("div")
  private val surface     = container.ownerDocument.createElement("div")
  private val statusHost  = container.ownerDocument.createElement("div")
  private var changes     = Vector.empty[String => Unit]
  private var disposed    = false

  container.classList.add("ember-document-editor")
  toolbarHost.classList.add("ember-document-editor__toolbar")
  surface.classList.add(ViewLook.Surface)
  surface.setAttribute("aria-label", options.name)
  container.appendChild(toolbarHost)
  container.appendChild(rulerHost)
  container.appendChild(surface)
  container.appendChild(statusHost)

  /** The editor's session. */
  val session: EditorSession =
    EditorSession
      .create(document, resolved, resolved.sessionConfig())
      .fold(
        errors => throw new IllegalArgumentException(errors.map(_.render).mkString("; ")),
        identity
      )

  /** The decorations over the document: the matches of a search, the selected cells of a table
    * (WL4).
    */
  val decorations: DecorationLayer = DecorationLayer.attach(session)

  /** Find and replace over every story of the document (WL4). */
  val find: FindReplace = new FindReplace(session)

  private val searching = decorations.add(find)

  private val columns =
    TableColumnResize.attach(session, surface.asInstanceOf[dom.HTMLElement])

  private val codec =
    val plain = new ClipboardCodec(
      "ember.document",
      resolved.schema,
      profile.json,
      profile.html,
      profile.htmlImport,
      htmlPolicy = profile.htmlPolicy
    )
    // A chrome has a button for Paste, to which the browser hands HTML and text only.
    if chromeAdded.isDefined then plain.carrying else plain

  /** The profile the editor works with: the options', with what the pages add. */
  private[documentcontrol] def profileInUse: DocumentProfile = profile

  // How the view shows the words: what the page around the editor makes of them.
  private val look = new ViewLook(session, () => Option(shown).map(_.view))

  /** The actions of the toolbar, and of an application's own menus. */
  val actions: DocumentActions =
    new DocumentActions(
      session,
      profile.resolver,
      options.text,
      Some(history),
      () => available,
      Some(find),
      look
    )

  // Bold and italics as the toolbar's buttons switch them: also where only the page around the editor gives them.
  private val marksByKey = ChordBindings.of {
    case KeyChord("b", true, false, false) => _ => actions.toggleMark(StandardMarks.Strong)
    case KeyChord("i", true, false, false) => _ => actions.toggleMark(StandardMarks.Emphasis)
  }

  private val marksByIntent = InputBindings.of {
    case InputIntent.Format(NativeFormat.Bold)   => _ => actions.toggleMark(StandardMarks.Strong)
    case InputIntent.Format(NativeFormat.Italic) =>
      _ => actions.toggleMark(StandardMarks.Emphasis)
  }

  /** The toolbar's groups: the actions', then the application's additions, as the Layout group
    * where there are pages (D-WL112).
    */
  val groups: Vector[ToolbarGroup] =
    actions.groups ++ options.additionsInUse.flatMap(
      _.groups(session, options.text, () => available)
    )

  /** What the document is made of around its text, where an addition knows it: the status bar shows
    * the way to the caret, and the chosen level has a frame.
    */
  val structure: Option[DocumentStructure] =
    options.additionsInUse
      .collectFirst { case addition: StructureAddition => addition }
      .map(_.structure(session, options.text, () => available))

  // Out to the level around with Escape, back to the caret with Enter; where there is none the keys do what they do.
  private val structureKeys = structure.fold(ChordBindings.empty) { levels =>
    ChordBindings.of {
      case KeyChord("Escape", false, false, false) => _ => levels.outward()
      case KeyChord("Enter", false, false, false)  => _ => levels.inward()
    }
  }

  // A level somebody chose has a frame, cells somebody dragged across are coloured.
  private def isFramed: Boolean = structure.exists(_.path.isHeld)

  /** The spell check with the application's dictionary, if the options give one (WL4). Without one
    * the browser's own checks the surface, in the language each block and run says (`lang`).
    */
  val spelling: Option[SpellingDecorations] = options.spelling.map(checker =>
    DocumentSpelling.decorations(
      checker,
      profile.resolver,
      schedule = run => dom.window.setTimeout(() => run(), 0): Unit
    )
  )

  private val proofing = spelling.map(decorations.add)

  surface.setAttribute("spellcheck", options.spelling.isEmpty.toString)

  /** What the status bar shows: the page, the words, the language, the zoom (WL5). */
  val documentStatus: DocumentStatus = new DocumentStatus(session, actions, options.text)

  private var zoomLevel                    = 1.0
  private var statusBar: DocumentStatusBar = null

  // A page view at the editor's zoom.
  private def mountPages(): Option[PagedDocumentView] =
    pageSupport.map { addition =>
      val paged = owner match
        case Some(component) => addition.mountFor(component, session, surface, profile)
        case None            => addition.mount(session, surface, profile)
      if zoomLevel != 1.0 then paged.setZoom(zoomLevel)
      paged
    }

  // Everything that hangs on the view the editor shows: built again when it shows the other one.
  private final class Shown(val pages: Option[PagedDocumentView]):

    private val place = ViewPlace.of(surface, owner)

    val view: ProjectedView = pages.getOrElse(
      DocumentView.mountAt(
        session,
        place,
        pageSupport.fold(DocumentViews.of(profile))(addition =>
          addition.flowViews(options.text.language) ++ DocumentViews.of(profile)
        ),
        RenderProfile.Editor
      )
    )

    // The notes after the body, in the continuous surface (WL6).
    private val flowNotes =
      if pages.isDefined then Subscription.cancelled
      else pageSupport.fold(Subscription.cancelled)(_.attachFlow(view, session, profile))

    // The page view lays its tab stops out itself.
    private val tabs =
      if pages.isEmpty then Some(DocumentTabs.attach(view, session, profile)) else None

    private val labels = DocumentLabels.attach(view, session, profile, surface)

    val selection: SelectionPort = SelectionPort.attachTo(session, view, surface)

    private val painter = BrowserDecorations.attach(decorations, view, Some(surface))

    // A cell rectangle dragged across a table, painted as decorations (WL3).
    private val cells =
      TableSelectionView.attach(session, view, selection, Some(decorations), () => !isFramed)

    // What is typed or pasted goes to the caret, and so does an arrow: a chosen level is left before the browser and
    // the editor's own keys look at the selection, which would put the text in place of a whole grid.
    private val leaving = structure.map(levels =>
      new LevelLeaving(
        surface,
        levels,
        () => selection.write(session.selection, WriteIntent.Explicit): Unit
      )
    )

    val input: BrowserInputController = BrowserInputController.attachTo(
      session,
      view,
      selection,
      marksByIntent ++ EditorBindings.everything,
      KeyboardBindings.fromChords(
        structureKeys ++ marksByKey ++ DocumentInput.keys ++ DocumentInput.find(
          () => showDialog("find-replace"),
          forward => actions.findAgain(forward),
          message => announce(message)
        )
      ) ++ KeyboardBindings.fromChords(DocumentInput.tab) ++ EditorBindings.everythingKeyboard ++
        TableBindings.keyboard,
      tabPolicy = TabPolicy.IndentsUntilEscape,
      semantics = Some(profile.html)
    )
    holder.bind(input)

    private val compositions = HistoryBindings.groupCompositions(input, history)

    val clipboard = new BrowserClipboardController(session, selection, input, codec)

    // Tools that hear of a change before this view does ask it too early how the words look: they ask again.
    private val drawn = view.onProjected(_ => if look.askedTooEarly() then refreshCommands())

    private var toolbarMade = false

    // Where a chrome stands in its place the toolbar is not built, unless an application asks for
    // it: it then hangs on no document (D-RB2).
    lazy val toolbar: EditorToolbar =
      toolbarMade = true
      UiBrowser.render(
        if chromeAdded.isEmpty then toolbarHost else container.ownerDocument.createElement("div")
      )(
        new EditorToolbar(
          session,
          selection,
          Vector.empty,
          options.text("toolbar"),
          groups
        )
      )

    if chromeAdded.isEmpty then toolbar: Unit

    // The status bar follows the pages: their count, the page of the selection.
    private val laidOut = pages.map(_.onLayout(() => refreshStatus(wordsNow = false)))

    // What the additions that draw on the view hang on it (D-WL202).
    var attached: Vector[Subscription] = Vector.empty

    /** The frames of the document's levels. */
    var frames: Option[StructureLayer] = None

    def attachAdditions(): Unit =
      val parts =
        new DocumentEditorView(DocumentEditor.this, view, selection, painter, container, surface)
      frames = structure.map(new StructureLayer(parts, _, chooseLevel))
      attached = options.additionsInUse.collect { case addition: DocumentViewAddition =>
        addition.attach(parts)
      }

    def dispose(): Unit =
      attached.foreach(_.dispose())
      attached = Vector.empty
      frames.foreach(_.dispose())
      frames = None
      leaving.foreach(_.dispose())
      drawn.dispose()
      holder.release()
      flowNotes.dispose()
      clipboard.dispose()
      compositions.dispose()
      if toolbarMade then Runtime.unmount(toolbar)
      input.dispose()
      cells.dispose()
      painter.dispose()
      selection.dispose()
      laidOut.foreach(_.dispose())
      tabs.foreach(_.dispose())
      labels.dispose()
      pages match
        case Some(paged) => paged.dispose()
        case None        =>
          view.asInstanceOf[DocumentView].dispose()
          place.dispose()

  private var shown: Shown =
    new Shown(if options.view == DocumentViewOption.Page then mountPages() else None)

  /** The ruler over the caret's paragraph, where an addition gives one: above the pages only, where
    * its lengths are the page's (WL5, D-WL114).
    */
  private val rulerBar: Option[DocumentRuler] =
    options.additionsInUse
      .flatMap(_.ruler(session, actions, options.text, () => available))
      .headOption
      .map(new DocumentRuler(rulerHost, _, options.text, () => focus()))
  rulerHost.setAttribute("hidden", "")

  // The ruler lines up with the page of the caret's paragraph, which a scroll or a resize moves.
  private val placeRuler: js.Function1[dom.Event, Unit] = _ => refreshRuler()
  rulerBar.foreach { _ =>
    dom.window.addEventListener("scroll", placeRuler, true)
    dom.window.addEventListener("resize", placeRuler)
  }

  // Placed in the next frame, once for all that asked in this one: reading where the page stands
  // after every key would make the browser lay the pages out once more (WL5.6).
  private var rulerFrame = 0

  private def refreshRuler(): Unit =
    if rulerBar.isDefined && rulerFrame == 0 && !disposed then
      rulerFrame = dom.window.requestAnimationFrame { _ =>
        rulerFrame = 0
        if shown != null && !disposed then
          rulerBar.foreach(
            _.show(
              shown.pages
                .filter(_ => rulerWanted)
                .flatMap(paged => pageEdge.map(_ -> paged.zoom))
            )
          )
      }

  private var rulerWanted = true

  /** Whether the ruler is shown above the pages; none where no addition gives one. */
  def rulerShown: Option[Boolean] = Option.when(rulerBar.isDefined)(rulerWanted)

  /** Shows the ruler above the pages, or takes it away. */
  def showRuler(on: Boolean): Unit =
    rulerWanted = on
    refreshRuler()
    refreshCommands()

  // The client x of the start edge of the page the caret's paragraph stands on.
  private def pageEdge: Option[Double] =
    session.selection
      .collect { case range: RangeSelection => range.focus }
      .map {
        case Point.Text(id, _, _)     => id
        case Point.Children(id, _, _) => id
      }
      .flatMap(id => shown.view.componentsFor(id).headOption)
      .flatMap(ProjectedView.hostOf)
      .flatMap(DomNodes.option)
      .flatMap {
        case element: dom.Element => Some(element)
        case node                 => Option(node.parentNode).collect { case up: dom.Element => up }
      }
      .flatMap(element => Option(element.closest(".ember-page")))
      .orElse(Option(surface.querySelector(".ember-page")))
      .map(_.getBoundingClientRect().left)

  statusBar = new DocumentStatusBar(
    statusHost,
    documentStatus,
    options.text,
    pageSupport.isDefined,
    on => showPages(on): Unit,
    setZoom,
    structure,
    DocumentStatusBar.Choosing(
      chooseLevel,
      level => if shown != null then shown.frames.foreach(_.point(level)),
      outlineStructure
    )
  )

  // What the status bar shows, read again.
  private def refreshStatus(wordsNow: Boolean): Unit =
    if statusBar != null && shown != null && !disposed then
      val pagesNow = shown.pages.map { paged =>
        val page = session.selection
          .collect { case range: RangeSelection => range.focus }
          .map {
            case Point.Text(id, _, _)     => id
            case Point.Children(id, _, _) => id
          }
          .flatMap(paged.pageOfNode)
        (page, paged.pageCount)
      }
      statusBar.show(pagesNow, zoomLevel, wordsNow)
      refreshRuler()

  refreshStatus(wordsNow = true)

  /** The scale the pages are shown at, 1 for 100 %; it stays over a switch. */
  def zoom: Double = zoomLevel

  /** Shows the pages at a scale, from 10 % to 500 %: the slider of the status bar. Nothing happens
    * while the editor shows the continuous surface, which follows the window's width.
    */
  def setZoom(value: Double): Unit =
    shown.pages.foreach { paged =>
      paged.setZoom(value)
      zoomLevel = paged.zoom
      refreshStatus(wordsNow = false)
      // The toolbar shows no zoom, a chrome may.
      mountedChrome.foreach(_.refresh())
    }

  /** The view the editor shows now: the continuous surface, or the pages. */
  def view: ProjectedView = shown.view

  /** The pages, while the editor shows them. */
  def pages: Option[PagedDocumentView] = shown.pages

  /** Whether the editor can show pages: the options give them and allow a switch. */
  def canShowPages: Boolean = pageSupport.isDefined

  /** Whether the editor shows pages now. */
  def showsPages: Boolean = shown.pages.isDefined

  /** Shows the pages or the continuous surface (D-WL109). The session stays, with its document, its
    * selection and its history; everything that hangs on the view is built again over the other
    * one, the toolbar among them, and the selection is shown where it was, with the focus if the
    * editor had it. Nothing happens where the editor cannot show pages, or while an input method
    * composes. Returns whether the editor shows pages afterwards.
    */
  def showPages(on: Boolean): Boolean =
    if !disposed && on != showsPages && pageSupport.isDefined && shown.input.composition.isEmpty
    then
      val focused = shown.selection.scope.focusWithin
      if focused then shown.selection.importPendingNative()
      shown.dispose()
      shown = new Shown(if on then mountPages() else None)
      shown.attachAdditions()
      if focused then shown.selection.scope.focus()
      shown.selection.write(session.selection, WriteIntent.Explicit): Unit
      refreshCommands()
      revealSelection()
      refreshStatus(wordsNow = false)
      switched.foreach(_(on))
    showsPages

  private var switched = Vector.empty[Boolean => Unit]

  /** Calls `listener` after the editor switched between pages and the continuous surface. */
  def onViewSwitch(listener: Boolean => Unit): Unit = switched :+= listener

  // Scrolls the selection's focus into view: after a switch it may be pages away.
  private def revealSelection(): Unit =
    session.selection
      .collect { case range: RangeSelection => range.focus }
      .map {
        case Point.Text(id, _, _)     => id
        case Point.Children(id, _, _) => id
      }
      .flatMap(id => shown.view.componentsFor(id).headOption)
      .flatMap(ProjectedView.hostOf)
      .flatMap(DomNodes.option)
      .collect { case element: dom.Element => element }
      .foreach(element =>
        element.asInstanceOf[js.Dynamic].scrollIntoView(js.Dynamic.literal(block = "nearest")): Unit
      )

  /** The selection between the session and the browser, over the view shown now. */
  def selection: SelectionPort = shown.selection

  /** The input: typing, the keys of the profile and the standard ones, Tab as in Word; over the
    * view shown now.
    */
  def input: BrowserInputController = shown.input

  /** The toolbar. Where an addition's chrome stands in its place it is in no document: the chrome
    * has the commands then ([[chrome]], [[showDialog]], [[refreshCommands]]).
    */
  def toolbar: EditorToolbar = shown.toolbar

  // Whether the keyboard is a Mac's, for how a shortcut is written.
  private[documentcontrol] def keyboardIsMac: Boolean =
    val navigator = container.ownerDocument.asInstanceOf[js.Dynamic].defaultView.navigator
    val platform  = navigator.userAgentData
    val name      =
      if js.isUndefined(platform) || platform == null then navigator.platform.toString
      else platform.platform.toString
    name.toLowerCase.startsWith("mac")

  private var mountedChrome: Option[EditorChrome]  = None
  private var chromeHost: Option[EditorChromeHost] = None

  private var mountedInspector: Option[EditorInspector] = None
  private var inspectorHost: Option[EditorChromeHost]   = None

  /** What an addition brought in the toolbar's place, such as a ribbon (docs/RIBBON-PLAN.md, 16.1).
    */
  def chrome: Option[EditorChrome] = mountedChrome

  /** The pane with everything there is to set about the selection, where an addition brings one. */
  def inspector: Option[EditorInspector] = mountedInspector

  /** The editor around the document as the items of a ribbon see it: its clipboard, its view, its
    * zoom, its ruler, printing and choosing a picture file.
    */
  lazy val shell: EditorShell =
    new BrowserShell(this, surface, () => shown.clipboard, Vector(toolbarHost, statusHost))

  /** Opens the dialog of an item by its id, as its button does, whichever surface has the button.
    */
  def showDialog(id: String): Either[EditorError, Unit] =
    mountedChrome.fold(toolbar.showDialog(id))(_.showDialog(id))

  // Runs a command about the levels from outside the document. The selection it leaves is shown at once: the browser
  // would otherwise tell of the old one as of one somebody made.
  private def onLevels(run: DocumentStructure => Either[EditorError, Unit]): Unit =
    structure.foreach { levels =>
      val focused = selection.scope.focusWithin
      // A step of the path that had the focus is another one now: it goes on in the document.
      val inPath =
        statusHost.contains(container.ownerDocument.asInstanceOf[dom.HTMLDocument].activeElement)
      if focused then selection.importPendingNative()
      run(levels).left.foreach(error => announce(error.message))
      if inPath then focus()
      if focused || inPath then selection.write(session.selection, WriteIntent.Explicit): Unit
      refreshCommands()
    }

  /** Chooses a level of the document's [[structure]], and shows it if it is out of sight. */
  def chooseLevel(level: StructureLevel): Unit =
    onLevels(_.choose(level))
    level.mark
      .flatMap((name, value) => Option(surface.querySelector(StructureLayer.selector(name, value))))
      .foreach { element =>
        val box   = element.getBoundingClientRect()
        val sight = ViewLayer.visible(surface)
        if box.bottom <= sight.top || box.top >= sight.bottom then
          element
            .asInstanceOf[js.Dynamic]
            .scrollIntoView(js.Dynamic.literal(block = "nearest")): Unit
      }

  /** Shows what the whole document is made of, or only what is chosen. */
  def outlineStructure(on: Boolean): Unit = onLevels(_.outline(on))

  /** Shows a message where refusals are shown: in the toolbar, or in the chrome in its place. */
  def announce(message: String): Unit =
    mountedChrome.fold(toolbar.announce(message))(_.announce(message))

  /** Reads the commands' states again, after a change the session does not tell of. */
  def refreshCommands(): Unit =
    actions.forget()
    mountedChrome.fold(toolbar.refresh())(_.refresh())
    mountedInspector.foreach(_.refresh())

  private val spellingMenu = new SpellingMenu(container, options.text("spelling"), () => focus())

  /** The model point under the client point `(x, y)`, if it is in the document's text. */
  def pointAt(x: Double, y: Double): Option[Point] =
    val document = container.ownerDocument.asInstanceOf[js.Dynamic]
    val native   =
      if js.typeOf(document.selectDynamic("caretPositionFromPoint")) == "function" then
        val at = document.caretPositionFromPoint(x, y)
        if at == null || js.isUndefined(at) then None
        else Some(DomPosition(at.offsetNode.asInstanceOf[dom.Node], at.offset.asInstanceOf[Int]))
      else if js.typeOf(document.selectDynamic("caretRangeFromPoint")) == "function" then
        val at = document.caretRangeFromPoint(x, y)
        if at == null || js.isUndefined(at) then None
        else
          Some(
            DomPosition(at.startContainer.asInstanceOf[dom.Node], at.startOffset.asInstanceOf[Int])
          )
      else None
    native.flatMap(selection.positions.toPoint(_, session.document).toOption)

  // The text of a text block, without that of a text box or a note that hangs on it.
  private def textOf(block: NodeId): Option[RangeSelection] =
    val document = session.document
    val runs     = document
      .subtreeOf(block)
      .flatMap(document.node)
      .collect {
        case run: TextNode if TextBlocks.blockOf(document, run.id).contains(block) => run
      }
      .toVector
    for
      first <- runs.headOption
      last  <- runs.lastOption
    yield RangeSelection(Point.textBefore(first.id, 0), Point.textBefore(last.id, last.text.length))

  // A triple click selects the paragraph. The browsers select on to the start of the next block,
  // where typing joins the two and a format takes the next one too. On pages the view does it.
  private val mouseDown: js.Function1[dom.MouseEvent, Unit] = event =>
    if event.detail == 3 && event.button == 0 && !event.shiftKey && !showsPages &&
      input.state == ControllerState.Ready
    then
      for
        point <- pointAt(event.clientX, event.clientY)
        block <- TextBlocks.blockOf(session.document, point.owner)
        text  <- textOf(block)
      do
        event.preventDefault()
        focus()
        if session.update(_.select(text): Unit).isRight then
          selection.write(session.selection, WriteIntent.Explicit): Unit

  surface.addEventListener("mousedown", mouseDown)

  // The spelling menu, over a misspelt word, in place of the browser's.
  private val contextMenu: js.Function1[dom.MouseEvent, Unit] = event =>
    for
      source <- spelling
      point  <- pointAt(event.clientX, event.clientY)
      found  <- source.misspeltAt(point)
    do
      event.preventDefault()
      val suggestions = source.suggestions(found, 5)
      val choices     =
        if suggestions.isEmpty then Vector((options.text("spelling-none"), false, () => ()))
        else
          suggestions.map(word =>
            (
              word,
              true,
              () => actions.correct(found, word).left.foreach(e => announce(e.message))
            )
          )
      spellingMenu.show(
        event.clientX,
        event.clientY,
        choices :+ (options.text("spelling-ignore-all"), true, () => source.ignore(found.word))
      )

  surface.addEventListener("contextmenu", contextMenu)

  // D-WL116. Writing a long document as JSON takes longer than a keystroke may: the listeners hear
  // of changes once typing pauses, as the word count does, and a change still waiting is told when
  // the editor is disposed.
  private var changeTimer = 0

  private def tellChanges(): Unit =
    changeTimer = 0
    if changes.nonEmpty then
      val value = json
      changes.foreach(_(value))

  private val commits = session.onCommit { commit =>
    if !commit.changes.isEmpty && changes.nonEmpty then
      if changeTimer != 0 then dom.window.clearTimeout(changeTimer)
      changeTimer =
        dom.window.setTimeout(() => if !disposed then tellChanges(), DocumentEditor.ChangePause)
    refreshStatus(wordsNow = false)
  }

  private def available: Boolean =
    !disposed && shown != null && input.mode == EditorMode.Editable &&
      input.state == ControllerState.Ready

  /** The document as Ember JSON. */
  def json: String =
    DocumentJson
      .encodeToString(session.document, profile.json)
      .fold(
        errors => throw new IllegalStateException(errors.map(_.message).mkString("; ")),
        identity
      )

  /** Calls `listener` with the JSON after the document changed, once typing pauses (D-WL116). */
  def onChange(listener: String => Unit): Unit = changes :+= listener

  /** Tells the change listeners now of a change that waits for typing to pause. */
  def flushChanges(): Unit =
    if changeTimer != 0 then
      dom.window.clearTimeout(changeTimer)
      tellChanges()

  /** Whether the user may edit. */
  def editable: Boolean = input.mode == EditorMode.Editable

  def editable_=(on: Boolean): Unit =
    input.setMode(if on then EditorMode.Editable else EditorMode.ReadOnly)
    refreshCommands()

  /** Puts the focus into the document. */
  def focus(): Unit = selection.scope.focus()

  chromeAdded.foreach { addition =>
    toolbarHost.setAttribute("class", "ember-document-editor__chrome")
    val host = new EditorChromeHost(
      this,
      toolbarHost.asInstanceOf[dom.html.Element],
      container,
      surface,
      statusHost,
      () => available
    )
    chromeHost = Some(host)
    mountedChrome = Some(addition.chrome(host))
  }

  options.inspectorInUse.foreach { addition =>
    val element = container.ownerDocument.createElement("div").asInstanceOf[dom.html.Element]
    element.setAttribute("class", "ember-document-editor__inspector")
    container.insertBefore(element, statusHost)
    val host =
      new EditorChromeHost(this, element, container, surface, statusHost, () => available)
    inspectorHost = Some(host)
    mountedInspector = Some(addition.inspector(host))
  }

  shown.attachAdditions()

  def dispose(): Unit = if !disposed then
    flushChanges()
    disposed = true
    commits.dispose()
    surface.removeEventListener("mousedown", mouseDown)
    surface.removeEventListener("contextmenu", contextMenu)
    spellingMenu.close(refocus = false)
    proofing.foreach(_.dispose())
    inspectorHost.foreach(_.closeForm())
    mountedInspector.foreach(_.dispose())
    mountedInspector = None
    chromeHost.foreach(_.closeForm())
    mountedChrome.foreach(_.dispose())
    mountedChrome = None
    shown.dispose()
    columns.dispose()
    statusBar.dispose()
    if rulerFrame != 0 then dom.window.cancelAnimationFrame(rulerFrame)
    rulerBar.foreach { bar =>
      bar.dispose()
      dom.window.removeEventListener("scroll", placeRuler, true)
      dom.window.removeEventListener("resize", placeRuler)
    }
    searching.dispose()
    find.dispose()
    decorations.dispose()
    session.dispose()
    container.removeChild(toolbarHost)
    container.removeChild(rulerHost)
    container.removeChild(surface)
    container.removeChild(statusHost)
    inspectorHost.foreach(host => container.removeChild(host.element))
    container.classList.remove("ember-document-editor")

object DocumentEditor:

  // How long typing pauses before the change listeners hear of it (D-WL116).
  private val ChangePause = 300.0

  /** Mounts an editor for `document` (Ember JSON), or an empty one with the default template. */
  def mount(
      container: dom.Element,
      document: Option[String] = None,
      options: DocumentEditorOptions = DocumentEditorOptions()
  ): Either[String, DocumentEditor] = build(None, container, document, options)

  /** [[mount]] for an editor that belongs to `owner`, a mounted component of an application: the
    * components in the document, such as the parts of add-ins, and the ones additions open find
    * what `owner`'s tree provides -- its beans, its language -- and go when it goes. The
    * application still disposes the editor, when `owner` is disposed at the latest.
    */
  def mountFor(
      owner: AbstractComponent,
      container: dom.Element,
      document: Option[String] = None,
      options: DocumentEditorOptions = DocumentEditorOptions()
  ): Either[String, DocumentEditor] = build(Some(owner), container, document, options)

  private def build(
      owner: Option[AbstractComponent],
      container: dom.Element,
      document: Option[String],
      options: DocumentEditorOptions
  ): Either[String, DocumentEditor] =
    val generator = NodeIdGenerator.random("d")
    val history   = new History()
    val profile   = options.profileInUse
    val resolver  = ExtensionResolver.resolve(
      profile.extensions(generator) ++ Vector(history, new ClipboardExtension(generator))
    )
    for
      resolved <- resolver.left.map(_.map(_.render).mkString("; "))
      initial  <- document match
        case Some(source) =>
          DocumentJson
            .decodeString(source, resolved.schema, profile.json)
            .map(_.document)
            .left
            .map(_.map(_.message).mkString("; "))
        case None =>
          profile
            .emptyDocument(resolved.schema, generator)
            .left
            .map(_.map(_.toString).mkString("; "))
    yield new DocumentEditor(container, initial, options, resolved, history, owner)
