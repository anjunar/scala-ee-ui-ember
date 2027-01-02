package ember.editor.island.client

import com.anjunar.scalaee.property.{ReadOnlyProperty, Subscription}
import com.anjunar.scalaee.ui.browser.{DomNodes, IslandElement}
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.actions.{ActionText, EditorAddition}
import ember.editor.addin.{AddInCommands, PartChange, PartNode, PartPayload}
import ember.editor.browseraddin.{BrowserAddIn, PartContexts}
import ember.editor.browserinspector.BrowserInspector
import ember.editor.browsersdt.PageEditing
import ember.editor.core.*
import ember.editor.documentcontrol.DocumentEditor
import ember.editor.format.ThemeNode
import ember.editor.input.WriteIntent
import ember.editor.island.*
import ember.editor.json.JsonValue
import ember.editor.review.Review
import ember.editor.ribbon.{EditorRibbon, RibbonTheme}
import ember.editor.sdt.*
import ember.editor.ui.ProjectedView
import ember.editor.web.{WebCommands, WebPiece}
import org.scalajs.dom

import scala.scalajs.js

/** The big editor in the element of a `PageEditor` (docs/ISLAND.md): Ember's document editor over
  * the document that is the element's value, with what the page says of itself and of its add-ins.
  */
final class PageIsland private (island: IslandElement, beside: Vector[BrowserAddIn]):

  import PageIsland.*
  import Protocol.*

  private val setup   = island.property(Names.Setup, "")
  private val theme   = island.property(Names.Theme, RibbonTheme.Auto.key)
  private val states  = island.property(Names.States, "")
  private val form    = island.property(Names.Form, "")
  private val answer  = island.property(Names.Answer, "")
  private val orders  = island.property(Names.Waiting, "")
  private val isFixed = island.property("readOnly", false)

  // The editor puts a class on its element, and those of the island are the page's. What opens over
  // it, such as a window of the page's, belongs to a component.
  private val owner = island.show(new PageIsland.Box)
  private val host  = DomNodes.raw(owner.host).asInstanceOf[dom.HTMLElement]

  private val previews = new PagePreviews(island.element)
  private val settings = new PageSettings(tell, form, answer)(changeLate)
  private val windows  = new PageWindows(tell)
  private val tools    = new PageTools

  private var open    = Option.empty[Open]
  private var shown   = ""                          // what the editor began with
  private var place   = Option.empty[Selection]
  private var told    = Option.empty[JsonValue.Obj] // where the page has heard that the author is
  private var page    = ""                          // whose orders these are
  private var seen    = 0
  private var isStale = false
  private var isGone  = false

  private def tell(event: String, said: JsonValue.Obj): Unit = island.tell(event, write(said))

  // The page's value makes the first editor, and that one begins where the author was.
  island.view(() => view)(restore)
  island.field(() => open.fold(shown)(_.json))(show)
  island.own(setup.onChange((_, _) => renew()))
  island.own(theme.onChange((_, _) => paint()))
  island.own(states.onChange((_, _) => open.foreach(_.editor.refreshCommands())))
  island.own(isFixed.onChange((_, fixed) => open.foreach(_.editor.editable = !fixed)))
  island.own(orders.onChange((_, _) => soon(follow())))
  island.own(settings.listening)
  island.onFocus(open.foreach(open => takeFocus(open.editor)))
  island.own(Subscription.onClose {
    isGone = true
    close()
    previews.close()
  })

  // -----------------------------------------------------------------------------------------------
  // The editor
  // -----------------------------------------------------------------------------------------------

  /** Another setup makes another editor, with the document as it is now. */
  private def renew(): Unit = if !isStale then
    isStale = true
    soon {
      isStale = false
      place = open.fold(place)(_.place)
      show(island.element.asInstanceOf[js.Dynamic].value.asInstanceOf[String])
    }

  private def show(json: String): Unit =
    val hadFocus = host.contains(dom.document.activeElement)
    close()
    shown = json
    // Until the page has said what editor this is there is none.
    read(setup.get).map(Setup.read).foreach { setup =>
      opened(setup, json) match
        case Right(made) =>
          open = Some(made)
          made.editor.editable = !isFixed.get
          place.foreach(select(made.editor, _))
          made.editor.session.onCommit(commit => hear(made, commit)): Unit
          paint()
          if hadFocus then takeFocus(made.editor)
          tellPlace(made.editor.session)
          soon(follow())
        case Left(problem) =>
          // The page keeps the document as it is: nobody can change it here.
          val said = dom.document.createElement("p")
          said.setAttribute("role", "alert")
          said.textContent = IslandText.forLanguage(setup.language)("document-refused")
          host.appendChild(said)
          island.tell(Names.Failed, problem)
    }
    place = None

  private def opened(setup: Setup, json: String): Either[String, Open] =
    val parts    = new PageParts(setup, beside, previews, settings)
    val onlyText = setup.writing == PageWriting.Content
    val profile  = setup.format.profile(
      parts.addIns.profile,
      PageEditing.profileOf(PageTools.blocks(setup.writing)),
      // The lock of the layout is one of a review's nodes.
      beside = Option.when(onlyText)(Review.addition()).toVector
    )
    val documents = new PageDocuments(profile)
    val look      = setup.look.map(new PageLook(_, host))
    val head      = new PageHead(setup, look.map(_.site))
    var made      = Option.empty[Open]
    for
      document <- if json.isEmpty then Right(documents.empty) else documents.read(json)
      _ = parts.learn(document)
      dressed <- head.dressed(document)
      editor  <- DocumentEditor.mountFor(
        owner,
        host,
        Some(documents.write(dressed)),
        tools.options(
          setup,
          profile,
          Vector[EditorAddition](
            parts.addIns.editing(windows),
            new PageControls(tell, setup, states)
          ),
          themeNow,
          () => made.map(_.editor.session)
        )
      )
    yield
      val result = new Open(setup, documents, parts, head, look, host, editor)
      made = Some(result)
      result.dress()
      if tools.outlined then editor.outlineStructure(true)
      editor.refreshCommands()
      result

  private def close(): Unit =
    open.foreach(_.editor.dispose())
    open = None
    host.textContent = ""

  private def themeNow: RibbonTheme =
    RibbonTheme.values.find(_.key == theme.get).getOrElse(RibbonTheme.Auto)

  private def paint(): Unit = open.foreach { open =>
    EditorRibbon.of(open.editor).foreach(_.theme = themeNow)
    BrowserInspector.of(open.editor).foreach(_.theme = themeNow)
  }

  // -----------------------------------------------------------------------------------------------
  // What the page hears
  // -----------------------------------------------------------------------------------------------

  private def hear(open: Open, commit: Commit): Unit =
    if !commit.changes.isEmpty then
      island.changed()
      open.wear()
      // The page shows the parts, and shows this one as soon as it knows it.
      val changes                     = commit.changes
      def isPart(id: NodeId): Boolean =
        commit.current.document.node(id).exists(_.isInstanceOf[PartNode])
      if changes.documentReplaced || (changes.created ++ changes.updated).exists(isPart) then
        soon(island.tell(Names.Parts))
    open.editor.structure.foreach(structure => tools.outlined = structure.outlined)
    tellPlace(open.editor.session)

  /** Tells the page the part that is selected and the region the cursor is in, if it is another. */
  private def tellPlace(session: EditorSession): Unit =
    val now = obj(
      "part"   -> PartContexts.selected(session).map(_.id.value),
      "region" -> RegionNode.atCaret(session.document, session.selection).map(_.key.value)
    )
    if !told.contains(now) then
      told = Some(now)
      soon(if told.contains(now) then tell(Names.Placed, now))

  // -----------------------------------------------------------------------------------------------
  // What the author sees beside the document
  // -----------------------------------------------------------------------------------------------

  private def view: String =
    val (ribbon, inspector) = tools.state
    write(
      obj(
        "selection" -> selection(open.fold(place)(_.place)),
        "ribbon"    -> ribbon,
        "inspector" -> inspector,
        "outlined"  -> tools.outlined,
        "page"      -> page,
        "seen"      -> seen
      )
    )

  private def restore(view: String): Unit = read(view).foreach { view =>
    tools.state = (view.text("ribbon").getOrElse(""), view.text("inspector").getOrElse(""))
    tools.outlined = view.isOn("outlined")
    open.foreach(_.editor.outlineStructure(tools.outlined))
    page = view.text("page").getOrElse("")
    seen = view.number("seen").getOrElse(0)
    val before = view.inner("selection").flatMap(Protocol.selection)
    open match
      case None       => place = before
      case Some(open) => before.foreach(select(open.editor, _))
  }

  /** Puts the cursor back; one that is not there any more is refused, and it stays. */
  private def select(editor: DocumentEditor, selection: Selection): Unit =
    editor.session.update(_.select(selection): Unit): Unit

  /** The focus alone would put the cursor at the beginning. */
  private def takeFocus(editor: DocumentEditor): Unit =
    editor.focus()
    editor.selection.write(editor.session.selection, WriteIntent.Explicit): Unit

  // -----------------------------------------------------------------------------------------------
  // What the page wants done
  // -----------------------------------------------------------------------------------------------

  private def follow(): Unit =
    for
      open   <- open if !isGone
      orders <- read(orders.get).flatMap(Orders.read)
    do
      if orders.page != page then
        val isAnother = page.nonEmpty
        page = orders.page
        seen = 0
        // It knows nothing yet of what the one before has heard.
        if isAnother then told = None
        tellPlace(open.editor.session)
        if isAnother then
          settings.askAgain()
          windows.gone()
      val next = orders.waiting.filter(_._1 > seen)
      next.lastOption.foreach { (last, _) =>
        // An order may bring more of them.
        seen = last
        next.foreach((_, order) => carryOut(open, order))
      }
      orders.waiting.lastOption.foreach((last, _) =>
        soon(tell(Names.Done, obj("page" -> page, "number" -> last)))
      )

  /** Changes the document as the editor's own tools do: from the caret the author sees, and with
    * the selection written back. What is selected may stand elsewhere after it, and a browser that
    * still shows the old place reports that as the author's selection.
    */
  private def edit(editor: DocumentEditor)(change: => Unit): Unit =
    if editor.editable then
      if editor.selection.scope.focusWithin then editor.selection.importPendingNative()
      change
      // An input method that is at work keeps the caret.
      if editor.input.composition.isEmpty then editor.selection.sync(): Unit

  private def run[A](open: Open)(command: EditorCommand[A], value: A): Unit =
    val editor = open.editor
    edit(editor) {
      editor.session
        .dispatch(TransactionMeta.labelled("page.order").withHistory(HistoryPolicy.Push))(
          command,
          value
        ) match
        case Left(error)                         => editor.announce(error.message)
        case Right(result) if !result.wasHandled =>
          editor.announce(IslandText.forLanguage(open.setup.language)("not-here"))
        case _ => ()
    }

  private def change(open: Open, part: NodeId, payload: PartPayload): Unit =
    open.parts.learn(payload)
    run(open)(AddInCommands.ChangePart, PartChange(part, payload))

  /** What the page has answered to an author who is somewhere else by now. */
  private def changeLate(part: NodeId, said: Either[String, PartPayload]): Unit =
    // The part may be gone as well.
    open.filter(_.editor.session.document.node(part).isDefined).foreach { open =>
      said.fold(open.editor.announce, change(open, part, _))
    }

  private def carryOut(open: Open, order: Order): Unit =
    val editor = open.editor
    val word   = IslandText.forLanguage(open.setup.language)

    order match
      case Order.Piece(document, keys) =>
        open.documents.read(document) match
          case Left(problem) => editor.announce(problem)
          case Right(piece)  =>
            val named = keys.flatMap((from, to) => RegionKey.parse(from).zip(RegionKey.parse(to)))
            run(open)(WebCommands.InsertPiece, WebPiece(piece, named.toMap))
      case Order.Field(name) =>
        edit(editor) {
          PageControls
            .insertField(editor.session, name, word("page-field-none"))
            .left
            .foreach(error => editor.announce(error.message))
        }
      case Order.Change(node, payload) => change(open, node, payload)
      case Order.Closed(node)          => windows.closed(node)
      case Order.Go(region)            => RegionKey.parse(region).foreach(go(editor, _, word))
      case Order.ToDevice(key)         =>
        RegionKey.parse(key).foreach(run(open)(RegionCommands.ToDevice, _))
      case Order.ToContent(node) => run(open)(RegionCommands.ToContent, node)
      case Order.Say(text)       => editor.announce(text)

  private def go(editor: DocumentEditor, key: RegionKey, word: ActionText): Unit =
    val document = editor.session.document
    val region   = RegionNode
      .all(document)
      .find(found =>
        found.key == key && RegionPlaces.stateOf(document, found) != RegionState.Hidden
      )
    region match
      case None        => editor.announce(word("region-gone"))
      case Some(found) =>
        beginning(document, found.id).foreach(select(editor, _))
        takeFocus(editor)
        elementOf(editor.view, found.id).foreach(reveal)

object PageIsland:

  /** Fills the page editors of the document, those there are and those there will be. An
    * application whose add-ins bring more than parts with their forms -- nodes of their own, or
    * groups in the ribbon and panes with code of theirs -- links a program of its own, which has
    * them:
    *
    * {{{
    * @main def editor(): Unit = PageIsland.define(new MapAddIn(), new ChartsAddIn())
    * }}}
    *
    * The page has the same add-ins, and names this program in place of `PageEditor.Program`.
    */
  def define(beside: BrowserAddIn*): Unit =
    PageStyles.take()
    IslandElement.define(Names.TagName)(new PageIsland(_, beside.toVector): Unit)

  private final class Box extends ElementComponent:
    val tagName = "div"

  /** An editor that is there, with what it was made of. */
  private final class Open(
      val setup: Setup,
      val documents: PageDocuments,
      val parts: PageParts,
      head: PageHead,
      look: Option[PageLook],
      host: dom.Element,
      val editor: DocumentEditor
  ):
    private var worn = Option.empty[ThemeNode]

    private val surface = Option(host.querySelector(".ember-document-editor__surface"))
      .map(_.asInstanceOf[dom.HTMLElement])

    def json: String = documents.write(head.bare(editor.session.document))

    /** Where the author is; the browser may not have told the editor of the last key yet. */
    def place: Option[Selection] =
      editor.selection.importPendingNative()
      editor.session.selection

    /** Gives the document the look it has for visitors. */
    def dress(): Unit =
      surface.foreach { surface =>
        setup.surface.foreach(surface.classList.add(_))
        setup.contentLanguage.foreach(surface.setAttribute("lang", _))
      }
      wear()

    def wear(): Unit =
      val theme = ThemeNode.in(editor.session.document)
      if !worn.contains(theme) then
        worn = Some(theme)
        for
          look    <- look
          surface <- surface
        do look.wear(surface, theme)

  /** Where the cursor goes into a region: in front of its first letter, or its first part as a
    * whole.
    */
  private def beginning(page: Document, region: NodeId): Option[Selection] =
    val inside = page.subtreeOf(region).flatMap(page.node).toVector
    inside
      .collectFirst {
        case text: TextNode => RangeSelection.caret(Point.textBefore(text.id, 0))
        case part: PartNode => NodeSelection(Set(part.id))
      }
      .orElse(
        inside.collectFirst {
          case block: ElementNode if block.id != region && block.children.isEmpty =>
            RangeSelection.caret(Point.childrenBefore(block.id, 0))
        }
      )

  private def elementOf(view: ProjectedView, node: NodeId): Option[dom.Element] = view
    .componentFor(node)
    .flatMap(ProjectedView.hostOf)
    .flatMap(DomNodes.option)
    .collect { case element: dom.Element => element }

  // The styles keep the region off what covers the page above (`scroll-margin-top`).
  private def reveal(element: dom.Element): Unit =
    val box = element.getBoundingClientRect()
    if box.top < 0 || box.top > dom.window.innerHeight - 80 then
      element
        .asInstanceOf[js.Dynamic]
        .scrollIntoView(js.Dynamic.literal(block = "start")): Unit

  private def soon(task: => Unit): Unit =
    val run: js.Function0[Unit] = () => task
    js.Dynamic.global.queueMicrotask(run): Unit
