package ember.editor.browserinspector

import ember.editor.actions.*
import ember.editor.browser.Shortcut
import ember.editor.core.*
import ember.editor.documentcontrol.*
import ember.editor.input.WriteIntent
import ember.editor.ribbon.RibbonTheme
import ember.editor.toolbar.ToolbarItem
import org.scalajs.dom

import scala.scalajs.js

import InspectorDom.*

/** The inspector of an editor in the browser: a pane beside the document with everything there is
  * to set about what is selected, or a sheet from below where there is no room beside it.
  *
  * What it shows is the model's ([[ember.editor.actions.InspectorSetup]]): the sections the
  * selection has to do with, their fields and commands. This class draws, keeps what is being
  * typed, and hands the values on. A change shows at once and is one step of the history.
  */
final class InspectorPane private[browserinspector] (
    host: EditorChromeHost,
    options: InspectorOptions,
    link: InspectorLink
) extends EditorInspector:

  private val editor: DocumentEditor     = host.editor
  private val session: EditorSession     = editor.session
  private val document: dom.HTMLDocument =
    host.element.ownerDocument.asInstanceOf[dom.HTMLDocument]
  private val window: dom.Window = document.defaultView
  private val container          = host.element.parentNode.asInstanceOf[dom.html.Element]
  private var disposed           = false
  private var modelled           = false

  BrowserInspector.install(document)

  /** The sections over the editor's items; made when the pane is first shown. */
  lazy val model: InspectorModel =
    modelled = true
    InspectorSetup.model(host.parts, host.groups, host.additions, options)

  def items: Vector[ToolbarItem] = model.items

  private val panels = host.additions.collect { case addition: InspectorPanelAddition => addition }
  private val make   = new InspectorDom(document, options.icons)
  private val words  = InspectorText.over(editor.options.text)

  // ---------------------------------------------------------------------------------------------
  // The pane
  // ---------------------------------------------------------------------------------------------

  /** The pane's element. */
  val element: dom.html.Element = document.createElement("aside").asInstanceOf[dom.html.Element]
  element.className = "ember-inspector"
  element.setAttribute("aria-label", words("inspector"))
  element.setAttribute("lang", words.language)
  element.setAttribute("data-theme", options.theme.key)

  private val head    = make.element("div", "head")
  private val name    = make.element("h2", "name")
  private val subject = make.element("p", "subject")
  private val about   = make.span("")
  private val levels  = make.element("div", "levels")
  private val body    = make.element("div", "body")
  private val nothing = make.element("p", "note")
  private val note    = make.element("p", "note")

  private def tool(kind: String, word: String, icon: String)(clicked: => Unit): dom.html.Button =
    val made = make.button("tool", s"tool--$kind")(clicked)
    made.setAttribute("aria-label", words(word))
    made.setAttribute("title", words(word))
    made.appendChild(make.icon(icon))
    made

  private val taller: dom.html.Button = tool("size", "inspector-size", "keyboard_arrow_up") {
    tall(!element.hasAttribute("data-tall"))
  }

  private def tall(on: Boolean): Unit =
    set(element, "data-tall", Option.when(on)(""))
    set(taller, "aria-pressed", on.toString)

  name.textContent = words("inspector")
  nothing.textContent = words("inspector-nothing")
  note.textContent = words("inspector-note")
  tall(false)
  head.appendChild(name)
  head.appendChild(taller)
  head.appendChild(tool("close", "inspector-close", "close")(close()))
  subject.appendChild(about)
  element.appendChild(head)
  element.appendChild(subject)
  levels.setAttribute("role", "group")
  element.appendChild(levels)
  element.appendChild(body)
  host.element.appendChild(element)

  private var coloured = options.theme

  /** The set of colours the pane wears. */
  def theme: RibbonTheme = coloured

  /** Changes the colours, for an application that has a switch of its own for light and dark. */
  def theme_=(theme: RibbonTheme): Unit =
    coloured = theme
    element.setAttribute("data-theme", theme.key)

  // ---------------------------------------------------------------------------------------------
  // Shown or not, beside the document or from below
  // ---------------------------------------------------------------------------------------------

  private var state = options.state

  /** What the inspector remembers: whether it was closed, and which sections are folded. */
  def remembers: InspectorState = state

  private def remember(next: InspectorState): Unit = if next != state then
    state = next
    options.onState(next)

  // From below it covers a part of the document: it is there when somebody asks for it, and that is
  // not remembered.
  private var sheet     = false
  private var sheetOpen = false

  /** Whether it stands at the window's lower end, as on a phone. */
  def isSheet: Boolean = sheet

  def isShown: Boolean =
    !disposed && (if sheet then sheetOpen else state.shown.getOrElse(true))

  private def touched: Boolean = window.matchMedia("(pointer: coarse)").matches

  def show(focus: Boolean): Unit = if !disposed then
    if sheet then
      sheetOpen = true
      // The keyboard of a phone would cover it.
      if touched && host.documentFocused then
        document.activeElement.asInstanceOf[dom.html.Element].blur()
    else remember(state.withShown(Some(true)))
    settle()
    if sheet then reveal()
    // Nor does one open the keyboard for a field nobody has touched.
    if focus && !(sheet && touched) then focusFirst()

  def hide(): Unit = if isShown then
    val inside = element.contains(document.activeElement)
    commit()
    if sheet then sheetOpen = false else remember(state.withShown(Some(false)))
    settle()
    if inside then host.focusDocument()

  private def close(): Unit =
    hide()
    if !(sheet && touched) then host.focusDocument()

  private var wasShown = false

  private def settle(): Unit =
    val shown = isShown
    InspectorDom.hide(element, !shown)
    set(element, "data-form", if sheet then "sheet" else "side")
    if shown && !sheet then container.classList.add("ember-inspector-side")
    else container.classList.remove("ember-inspector-side")
    if shown && sheet then container.classList.add("ember-inspector-sheet")
    else container.classList.remove("ember-inspector-sheet")
    if shown then refreshNow() else cancel()
    if shown != wasShown then
      wasShown = shown
      // The command shows whether the pane is there.
      editor.refreshCommands()

  /** Which of the two forms the editor's width allows. */
  private def measure(): Unit = if !disposed then
    val width = container.getBoundingClientRect().width
    // An editor that is not in the page, or not shown, has no width to go by.
    if width > 0 then
      val size  = window.getComputedStyle(document.documentElement).fontSize.stripSuffix("px")
      val rem   = size.toDoubleOption.getOrElse(16.0)
      val paper = sheetOfPaper
      // A sheet keeps its width beside the pane, which gives a little of its own for it.
      paper match
        case Some(sheet) => container.style.setProperty("--ember-inspector-room", s"${sheet}px")
        case None        => container.style.removeProperty("--ember-inspector-room"): Unit
      val needed = paper.fold(InspectorPane.Text * rem)(math.min(_, InspectorPane.Paper * rem))
      val narrow = width - others < InspectorPane.Least * rem + needed
      if narrow != sheet then
        commit()
        sheet = narrow
        sheetOpen = false
        settle()
      stick()

  // The panes of a review and of an add-in that stand beside the document too.
  private def others: Double = InspectorPane.Others
    .filter((side, _) => container.classList.contains(side))
    .flatMap((_, pane) => Option(container.querySelector(s":scope > .$pane")))
    .map(_.getBoundingClientRect().width)
    .sum

  // Text flows in what is left, a sheet of paper does not: without its room it would scroll beside
  // the pane. One that is enlarged does not count as more.
  private def sheetOfPaper: Option[Double] =
    beside("surface")
      .flatMap(surface => Option(surface.querySelector(".ember-page")))
      .map(_.getBoundingClientRect().width)
      .filter(_ > 0)

  private def beside(name: String): Option[dom.Element] =
    Option(container.querySelector(s":scope > .ember-document-editor__$name"))

  // A command surface or a status bar that stays in sight while the page scrolls keeps its room:
  // the pane, which stays too, stands between them.
  private def stick(): Unit =
    def kept(names: String*): Double =
      names
        .flatMap(beside)
        .filter(element => window.getComputedStyle(element).position == "sticky")
        .map(_.getBoundingClientRect().height)
        .sum
    element.style.setProperty("--ember-inspector-above", s"${kept("chrome", "toolbar")}px")
    element.style.setProperty("--ember-inspector-below", s"${kept("status")}px")

  // Scrolls what is selected above the sheet.
  private def reveal(): Unit =
    val picked = session.selection
      .collect { case nodes: NodeSelection => nodes }
      .flatMap(_.nodes.headOption)
      .flatMap(id => Option(container.querySelector(InspectorPane.selector(id))))
    def caret =
      val native = window.getSelection()
      Option
        .when(native != null && native.rangeCount > 0)(native.getRangeAt(0))
        .filter(range => container.contains(range.startContainer))
        .flatMap(range =>
          range.startContainer match
            case element: dom.Element => Some(element)
            case node                 =>
              Option(node.parentNode).collect { case parent: dom.Element => parent }
        )
    picked.orElse(caret).map(_.getBoundingClientRect()).foreach { box =>
      val around = scroller
      // Not so far that its beginning goes under what stands above the document, with room for the
      // bar of a part.
      val top  = around.fold(0.0)(_.getBoundingClientRect().top) + 32
      val edge = element.getBoundingClientRect().top - 16
      val over =
        math.min(box.bottom - edge, box.top - math.max(top, window.innerHeight * 0.2))
      if over > 0 then
        around
          .fold(window.asInstanceOf[js.Dynamic])(_.asInstanceOf[js.Dynamic])
          .scrollBy(js.Dynamic.literal(top = over)): Unit
    }

  // What scrolls the document: the nearest box around it that can, or the window.
  private def scroller: Option[dom.Element] =
    def up(node: dom.Node): Option[dom.Element] = node match
      case element: dom.Element if element ne document.body =>
        val style = window.getComputedStyle(element).overflowY
        if element.scrollHeight > element.clientHeight + 1 && Set("auto", "scroll")(style) then
          Some(element)
        else up(element.parentNode)
      case _ => None
    beside("surface").flatMap(up)

  // ---------------------------------------------------------------------------------------------
  // What it shows
  // ---------------------------------------------------------------------------------------------

  private var shown    = Vector.empty[String]
  private var sections = Map.empty[String, LinesSection]
  private var drawn    = Map.empty[InspectorPanelAddition, PanelSection]

  // A panel before the sections of its order, the sections as the model has them.
  private def all: Vector[SectionView] =
    (drawn.values.toVector ++ shown.flatMap(sections.get)).sortBy(_.order)

  private def opened(id: String, usual: Boolean): Boolean = state.sections.getOrElse(id, usual)

  private val folded: (String, Boolean) => Unit = (id, open) =>
    remember(state.withSection(id, open))
    // A button further down stands in for one nobody sees now.
    refreshNow()

  private val desk: Desk = new Desk:
    def make: InspectorDom                              = InspectorPane.this.make
    def word(key: String): String                       = words(key)
    def change(run: => Either[EditorError, Unit]): Unit = perform(run): Unit
    def reread(): Unit                                  = refreshNow()

  private def press(button: BoundButton): Unit =
    // What is being typed counts first: the pointer left the focus where it was.
    commit()
    perform(button.run(host.openForm)).left.foreach(error => editor.announce(error.message))

  private var working = false

  private def perform(run: => Either[EditorError, Unit]): Either[EditorError, Unit] =
    if disposed || session.isDisposed then Right(())
    else if working then run
    else
      working = true
      try
        // The caret the user sees is the one the command is about.
        val focused = host.documentFocused
        if focused then host.selection.importPendingNative()
        val result = run
        if result.isRight then editor.announce("")
        refreshNow()
        if focused && host.documentFocused then
          host.selection.write(session.selection, WriteIntent.Explicit): Unit
        result
      finally working = false

  /** Takes over what is being typed. */
  private def commit(): Unit = all.filter(_.isTyping).foreach(_.commit())

  private def refreshNow(): Unit =
    cancel()
    if isShown && !session.isDisposed then
      val inside = element.contains(document.activeElement)
      model.refresh()
      val showing = model.showing
      // What nobody sees is not kept: its fields would come back with yesterday's texts.
      (sections.keySet -- showing.map(_.id)).foreach { id =>
        sections(id).dispose()
        sections -= id
      }
      showing.foreach { section =>
        if !sections.contains(section.id) then
          sections += section.id ->
            new LinesSection(section, opened(section.id, section.open), desk, press, folded)
      }
      shown = showing.map(_.id)
      shown.foldLeft(Set.empty[String]) { (above, id) =>
        val section = sections(id)
        section.leaveOut(above)
        section.refresh()
        above ++ section.buttons
      }: Unit
      panels.foreach(panelOf)
      val views = all
      arrange(body, if views.isEmpty then Vector(nothing) else views.map(_.element) :+ note)
      drawn.values.foreach(_.mount())
      val named = model.subject
      InspectorDom.hide(subject, named.isEmpty)
      named.foreach { (icon, text) =>
        make.drawIcon(subject, icon)
        write(about, text)
      }
      showLevels()
      // The field that had the focus went with the selection it was about.
      if inside && !element.contains(document.activeElement) then host.focusDocument()

  // The levels of the document around the selection, to change between: made again only when they are others, so that
  // one keeps the focus while it is pressed.
  private var near  = Vector.empty[(StructureLevel, String)]
  private var chips = Vector.empty[dom.html.Button]

  private def showLevels(): Unit = model.structure.foreach { structure =>
    val next = structure.near
    if next.map((level, word) => level.key -> word) != near.map((level, word) => level.key -> word)
    then
      chips = next.indices.toVector.map { at =>
        val chip = make.button("level")(near.lift(at).foreach((level, _) => choose(level)))
        chip.setAttribute("data-level", next(at)._1.kind)
        chip.textContent = next(at)._2
        chip
      }
      arrange(levels, chips)
    near = next
    val now = structure.path.current.map(_.key)
    near.zip(chips).foreach { case ((level, _), chip) =>
      set(chip, "aria-pressed", now.contains(level.key).toString)
      set(chip, "title", level.subject)
    }
    set(levels, "aria-label", structure.pathLabel)
    InspectorDom.hide(levels, near.length < 2)
  }

  private def choose(level: StructureLevel): Unit =
    commit()
    editor.chooseLevel(level)

  // A panel is about the thing the selection is in, not about what stands around it.
  private def isInContent: Boolean = model.level.forall(_.isContent)

  private def panelOf(addition: InspectorPanelAddition): Unit =
    (drawn.get(addition), addition.inspectorPanel(editor).filter(_ => isInContent)) match
      case (Some(view), Some(panel)) if view.panel.key == panel.key && view.id == panel.id =>
        view.refresh()
      case (known, wanted) =>
        // What is typed is about what the panel is about, whatever is selected now.
        known.foreach { view =>
          view.commit()
          view.dispose()
        }
        drawn -= addition
        wanted.foreach(panel =>
          drawn += addition -> new PanelSection(panel, opened(panel.id, true), make, folded)
        )

  private def focusFirst(): Unit =
    val focused = all.headOption.exists {
      case panel: PanelSection => panel.focus()
      case lines: LinesSection =>
        lines.unfold()
        false
    }
    if !focused then first(body).orElse(first(element)).foreach(_.focus())

  // ---------------------------------------------------------------------------------------------
  // When it reads again
  // ---------------------------------------------------------------------------------------------

  private var frame = 0
  private var timer = 0

  private def cancel(): Unit =
    if frame != 0 then window.cancelAnimationFrame(frame)
    if timer != 0 then window.clearTimeout(timer)
    frame = 0
    timer = 0

  def refresh(): Unit =
    if isShown && !working && frame == 0 then
      frame = window.requestAnimationFrame { _ =>
        frame = 0
        refreshNow()
      }

  // While one types, the pane waits for a pause: it says nothing new with every letter.
  private def pause(): Unit =
    if isShown && !working && frame == 0 then
      if timer != 0 then window.clearTimeout(timer)
      timer = window.setTimeout(
        () =>
          timer = 0
          refreshNow()
        ,
        InspectorPane.Pause
      )

  private val commits = session.onCommit { commit =>
    if modelled then model.changed()
    if commit.changes.isEmpty then refresh() else pause()
  }

  // ---------------------------------------------------------------------------------------------
  // The keyboard
  // ---------------------------------------------------------------------------------------------

  private def editing(target: dom.EventTarget): Boolean = target match
    case input: dom.html.Input =>
      !Set("checkbox", "radio", "color", "button")(input.getAttribute("type"))
    case _: dom.html.TextArea => true
    case _                    => false

  element.addEventListener(
    "keydown",
    (event: dom.KeyboardEvent) =>
      if !event.defaultPrevented && !event.isComposing && !event.altKey then
        if event.ctrlKey || event.metaKey then
          // A text being typed has an undo of its own, and every field its own clipboard; every
          // other key does what it does in the document.
          val undoes = Set("z", "y")(event.key.toLowerCase)
          val own    = editing(event.target) && (!undoes || all.exists(_.isTyping))
          if !own && host.press(Shortcut.of(event).chord) then
            event.preventDefault()
            refreshNow()
        else if event.key == "Escape" then
          event.preventDefault()
          if sheet then close() else host.focusDocument()
  )

  // Alt+Enter goes into it from the document, as it opens the properties of a file.
  private val opening = host.onKey { event =>
    if event.key == "Enter" && event.altKey && !event.ctrlKey && !event.metaKey &&
      !event.shiftKey && !event.isComposing && host.documentFocused && editor.editable
    then
      event.preventDefault()
      event.stopPropagation()
      host.selection.importPendingNative()
      show(focus = true)
  }

  // ---------------------------------------------------------------------------------------------
  // Put together
  // ---------------------------------------------------------------------------------------------

  // A chrome keeps the selection in sight while a field has the focus; without one this does.
  private val selected = Option.when(editor.chrome.isEmpty)(host.keepSelectionShown())

  // Room that comes or goes beside the document changes the form in the next frame. The pane
  // itself does not change the editor's width, so watching cannot loop.
  private var measuring                       = 0
  private val changedRoom: js.Function0[Unit] = () =>
    if measuring == 0 then
      measuring = window.requestAnimationFrame { _ =>
        measuring = 0
        measure()
      }

  private val sizes =
    val made = js.Dynamic.newInstance(window.asInstanceOf[js.Dynamic].ResizeObserver)(changedRoom)
    made.observe(container)
    Vector("chrome", "toolbar", "status").flatMap(beside).foreach(made.observe(_))
    made

  // Another pane that comes or goes marks the editor and leaves its width as it was.
  private val marks =
    val made = new dom.MutationObserver((_, _) => changedRoom())
    made.observe(
      container,
      new dom.MutationObserverInit:
        attributes = true
        attributeFilter = js.Array("class")
    )
    made

  // The keyboard of a phone lies over the window's lower end: the sheet stands on it. While one
  // types in the document, which then has little room, the sheet steps aside.
  private val viewport = window.asInstanceOf[js.Dynamic].visualViewport

  private val keyboard: js.Function1[dom.Event, Unit] = _ =>
    if sheet && !disposed then
      val free    = viewport.height.asInstanceOf[Double] + viewport.offsetTop.asInstanceOf[Double]
      val covered = math.max(0.0, window.innerHeight - free)
      element.style.setProperty("--ember-inspector-keyboard", s"${covered}px")
      set(element, "data-away", Option.when(covered > 120 && host.documentFocused)(""))

  private val hasViewport = !js.isUndefined(viewport) && viewport != null
  if hasViewport then
    viewport.addEventListener("resize", keyboard)
    viewport.addEventListener("scroll", keyboard): Unit

  private val commanded = link.to(this)

  measure()
  settle()

  def dispose(): Unit = if !disposed then
    cancel()
    disposed = true
    commanded.dispose()
    if measuring != 0 then window.cancelAnimationFrame(measuring)
    sizes.disconnect(): Unit
    marks.disconnect()
    if hasViewport then
      viewport.removeEventListener("resize", keyboard)
      viewport.removeEventListener("scroll", keyboard): Unit
    commits.dispose()
    opening.dispose()
    selected.foreach(_.dispose())
    all.foreach(_.dispose())
    container.classList.remove("ember-inspector-side")
    container.classList.remove("ember-inspector-sheet")
    container.style.removeProperty("--ember-inspector-room")
    if element.parentNode != null then element.parentNode.removeChild(element)

private[browserinspector] object InspectorPane:

  /** The width of the pane, of a document of flowing text beside it and of a sheet of paper, at
    * least and in rem. An editor with less room has the pane from below. The pane is 20rem wide, or
    * `--ember-inspector-width`, and narrower only for the room of a sheet.
    */
  val Least: Double = 18
  val Text: Double  = 28
  val Paper: Double = 52

  /** The panes of other modules, by the mark on the editor while they stand beside the document. */
  val Others: Vector[(String, String)] =
    Vector("ember-review-side" -> "ember-review-pane", "ember-part-side" -> "ember-part-pane")

  /** How long typing pauses before the pane reads again, in milliseconds. */
  val Pause: Double = 150

  def selector(id: NodeId): String =
    s"""[data-ember-node="${id.value.replace("\\", "\\\\").replace("\"", "\\\"")}"]"""
