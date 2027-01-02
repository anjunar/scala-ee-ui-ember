package ember.editor.documentcontrol

import ember.editor.actions.{ActionText, DocumentStatus, DocumentStructure, StructureLevel}
import org.scalajs.dom

import scala.scalajs.js

/** The status bar of the browser's `DocumentEditor` (docs/WORD-LEVEL-PLAN.md, 5.12): the page of
  * the selection and the number of pages, the words, the language at the caret, the view buttons
  * and the zoom, drawn from [[DocumentStatus]] as plain elements. Where the document has levels
  * ([[DocumentStructure]]) it begins with the way to the caret, whose steps choose a level.
  *
  * `show` is called by the editor whenever something it shows may have changed; the words are
  * counted after a pause, so that typing does not count them at every key, and only what differs
  * from what it shows is written (WL5.6).
  */
private[documentcontrol] final class DocumentStatusBar(
    host: dom.Element,
    status: DocumentStatus,
    text: ActionText,
    canSwitch: Boolean,
    switchTo: Boolean => Unit,
    zoomTo: Double => Unit,
    structure: Option[DocumentStructure] = None,
    chooses: DocumentStatusBar.Choosing = DocumentStatusBar.Choosing()
):

  private val document = host.ownerDocument

  private def element(tag: String, data: String, parent: dom.Element): dom.html.Element =
    val made = document.createElement(tag).asInstanceOf[dom.html.Element]
    if data.nonEmpty then made.setAttribute("data-status", data)
    parent.appendChild(made)
    made

  private def hide(target: dom.Element, on: Boolean): Unit =
    if on != target.hasAttribute("hidden") then
      if on then target.setAttribute("hidden", "") else target.removeAttribute("hidden")

  // Writes only what differs: a keystroke changes none of it, mostly.
  private def write(target: dom.Node, value: String): Unit =
    if target.textContent != value then target.textContent = value

  private def attribute(target: dom.Element, name: String, value: String): Unit =
    if target.getAttribute(name) != value then target.setAttribute(name, value)

  private def button(command: String, label: String, parent: dom.Element): dom.html.Button =
    val made = element("button", "", parent).asInstanceOf[dom.html.Button]
    made.setAttribute("type", "button")
    made.setAttribute("data-command", command)
    made.setAttribute("aria-label", label)
    made.title = label
    made

  host.classList.add("ember-document-editor__status")
  host.setAttribute("role", "group")
  host.setAttribute("aria-label", text("status"))

  private val path = structure.map(new PathSteps(_))

  private val page     = element("span", "page", host)
  private val words    = element("span", "words", host)
  private val language = element("span", "language", host)
  language.title = text("status-language")
  private val gap = element("span", "", host)
  gap.classList.add("ember-document-editor__status-gap")
  // The path takes the room there is, what the document counts stands at the end.
  if path.isDefined then host.insertBefore(gap, page): Unit

  private val views = element("span", "view", host)
  views.setAttribute("role", "group")
  views.setAttribute("aria-label", text("view"))
  private val pagesButton = button("view-pages", text("view-pages"), views)
  pagesButton.textContent = "▭"
  private val flowButton = button("view-flow", text("view-flow"), views)
  flowButton.textContent = "≡"
  hide(views, !canSwitch)
  pagesButton.addEventListener("click", (_: dom.MouseEvent) => switchTo(true))
  flowButton.addEventListener("click", (_: dom.MouseEvent) => switchTo(false))

  private val outline = structure.map { levels =>
    val made = button("structure-outline", levels.outlineLabel, host)
    made.textContent = levels.outlineLabel
    // The caret stays where it is, as with a command of the toolbar.
    made.addEventListener("mousedown", (event: dom.Event) => event.preventDefault())
    made.addEventListener("click", (_: dom.MouseEvent) => chooses.outline(!levels.outlined))
    made
  }

  private val zoom    = element("span", "zoom", host)
  private val smaller = button("zoom-out", text("zoom-out"), zoom)
  smaller.textContent = "−"
  private val slider = element("input", "", zoom).asInstanceOf[dom.html.Input]
  slider.`type` = "range"
  slider.min = "10"
  slider.max = "500"
  slider.step = "1"
  slider.setAttribute("data-command", "zoom")
  slider.setAttribute("aria-label", text("zoom"))
  private val larger = button("zoom-in", text("zoom-in"), zoom)
  larger.textContent = "+"
  private val percent = element("span", "zoom-value", zoom)

  private var shownZoom = 1.0
  smaller.addEventListener(
    "click",
    (_: dom.MouseEvent) => zoomTo(DocumentStatus.nextZoom(shownZoom, up = false))
  )
  larger.addEventListener(
    "click",
    (_: dom.MouseEvent) => zoomTo(DocumentStatus.nextZoom(shownZoom, up = true))
  )
  slider.addEventListener("input", (_: dom.Event) => zoomTo(slider.valueAsNumber / 100))

  /** The levels the selection stands in, from the outermost to the text, each a button. */
  private final class PathSteps(levels: DocumentStructure):

    // No `nav`: that would be styled as the site's own.
    private val steps = element("div", "path", host)
    steps.setAttribute("role", "navigation")
    steps.setAttribute("aria-label", levels.pathLabel)

    private var shown   = Vector.empty[(String, String, String)]
    private var now     = Vector.empty[StructureLevel]
    private var buttons = Vector.empty[dom.Element]

    steps.addEventListener("mouseleave", (_: dom.Event) => chooses.point(None))

    def show(): Unit =
      val found = levels.path
      now = found.levels
      val next = now.map(level => (level.key, level.title, level.subject))
      if next != shown then
        shown = next
        chooses.point(None)
        while steps.firstChild != null do steps.removeChild(steps.firstChild)
        buttons = next.zipWithIndex.map { case ((_, title, subject), at) =>
          if at > 0 then
            val between = element("span", "", steps)
            between.setAttribute("aria-hidden", "true")
            between.textContent = "›"
          val made = step(title, subject, at)
          steps.appendChild(made)
          made
        }
      buttons.zipWithIndex.foreach { (step, at) =>
        if at == found.at then attribute(step, "aria-current", "true")
        else if step.hasAttribute("aria-current") then step.removeAttribute("aria-current")
      }
      hide(steps, now.isEmpty)

    private def step(title: String, subject: String, at: Int): dom.Element =
      val made = document.createElement("button").asInstanceOf[dom.html.Button]
      made.setAttribute("type", "button")
      made.textContent = title
      made.title = subject
      made.addEventListener("mousedown", (event: dom.Event) => event.preventDefault())
      made.addEventListener("click", (_: dom.Event) => now.lift(at).foreach(chooses.choose))
      made.addEventListener("mouseenter", (_: dom.Event) => chooses.point(now.lift(at)))
      made

  private var counting = 0

  /** Shows what the editor reads now: the page of the selection and the count (none without pages),
    * the language and the zoom; the words after a pause, or now with `wordsNow`.
    */
  def show(pages: Option[(Option[Int], Int)], zoomFactor: Double, wordsNow: Boolean): Unit =
    path.foreach(_.show())
    structure.zip(outline).foreach { (levels, button) =>
      attribute(button, "aria-pressed", levels.outlined.toString)
    }
    pages match
      case Some((at, count)) =>
        hide(page, false)
        write(page, status.pageLabel(at.getOrElse(0), count))
      case None => hide(page, true)
    val tag = status.language
    hide(language, tag.isEmpty)
    write(language, tag.fold("")(DocumentStatusBar.languageName(_, text.language)))
    tag.foreach(value => attribute(language, "lang", value))
    attribute(pagesButton, "aria-pressed", pages.isDefined.toString)
    attribute(flowButton, "aria-pressed", pages.isEmpty.toString)
    hide(zoom, pages.isEmpty)
    shownZoom = zoomFactor
    val value = math.round(zoomFactor * 100).toString
    if slider.value != value then slider.value = value
    write(percent, status.zoomLabel(zoomFactor))
    if wordsNow then countWords()
    else
      if counting != 0 then dom.window.clearTimeout(counting)
      counting = dom.window.setTimeout(() => countWords(), 300)

  private def countWords(): Unit =
    if counting != 0 then dom.window.clearTimeout(counting)
    counting = 0
    write(words, status.wordsLabel(status.words))

  def dispose(): Unit =
    if counting != 0 then dom.window.clearTimeout(counting)
    counting = 0
    while host.firstChild != null do host.removeChild(host.firstChild)

private[documentcontrol] object DocumentStatusBar:

  /** What the path and its button do in the editor.
    *
    * @param choose
    *   chooses a level
    * @param point
    *   shows where a level is while the pointer is on its step, none once it is gone
    * @param outline
    *   shows the whole structure or not
    */
  final case class Choosing(
      choose: StructureLevel => Unit = _ => (),
      point: Option[StructureLevel] => Unit = _ => (),
      outline: Boolean => Unit = _ => ()
  )

  // The names asked for, by tag and language: the caret mostly stays in one language.
  private val names = scala.collection.mutable.HashMap.empty[(String, String), String]

  /** A language's name in the editor's language, "Deutsch (Deutschland)" for `de-DE`, where the
    * browser knows it; else the tag.
    */
  def languageName(tag: String, in: String): String =
    names.getOrElseUpdate((tag, in), read(tag, in))

  private def read(tag: String, in: String): String =
    try
      val display = js.Dynamic.newInstance(js.Dynamic.global.Intl.DisplayNames)(
        js.Array(in),
        js.Dynamic.literal(`type` = "language")
      )
      val name = display.of(tag)
      if js.isUndefined(name) || name == null then tag else name.toString
    catch case _: Throwable => tag
