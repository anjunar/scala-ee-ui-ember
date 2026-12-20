package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import ember.editor.actions.ActionText
import ember.editor.addin.{PartNode, PartPayload}
import ember.editor.core.*
import ember.editor.documentcontrol.{DocumentEditor, InspectorPanelView}
import ember.editor.ui.ViewPlace
import org.scalajs.dom

import scala.scalajs.js
import scala.util.control.NonFatal

/** The settings of one part in an inspector: its form, without OK and Cancel. What the author
  * changes is taken over at once ([[PartSettings.apply]]) and is one step of the history; what
  * keeps it from being taken over stands below the form.
  *
  * A form is any component, and tells nobody that it changed. So its settings are read after
  * whatever may have changed them: after a field was changed, after a click, and after the form
  * changed its elements, as when an upload is done. What a form says before anybody touched it is
  * never written: it may only write an old part's settings as today's code does.
  */
private[browseraddin] final class PartPanel(
    element: dom.html.Element,
    editor: DocumentEditor,
    addIns: BrowserAddIns,
    node: NodeId,
    text: ActionText
) extends InspectorPanelView:

  private val session: EditorSession  = editor.session
  private val owner: dom.HTMLDocument = element.ownerDocument.asInstanceOf[dom.HTMLDocument]
  private val window: dom.Window      = owner.defaultView

  private val body = owner.createElement("form").asInstanceOf[dom.html.Element]
  body.setAttribute("novalidate", "")
  body.className = "ember-part-panel"
  private val problems = owner.createElement("p").asInstanceOf[dom.html.Element]
  problems.className = "ember-part-panel__problems"
  problems.setAttribute("role", "alert")
  element.appendChild(body)
  element.appendChild(problems)

  /** A form in the page, for the settings the document has. */
  private final class Shown[S](val open: OpenForm[S], var payload: PartPayload):
    private val place                        = ViewPlace.of(body, editor.owner)
    private val component: AbstractComponent = open.form.component
    val settings: PartSettings[S]            =
      new PartSettings(open.part, open.form, open.change(editor, text, node, _), () => ())

    /** What it said when it was last read: the settings, or what keeps it from having any. */
    var said: Either[String, PartPayload] = Right(payload)

    def says: Either[String, PartPayload] =
      open.form.settings.map(PartPayload.of(open.part, _)).left.map(_.message)

    def mount(): Unit =
      place.mount(component): Unit
      open.form.placed()
      said = says

    def unmount(): Unit =
      if component.isBound && !component.isDisposed then Runtime.unmount(component)
      place.dispose()

  private var shown    = Option.empty[Shown[?]]
  private var touched  = false
  private var typing   = false
  private var taking   = false
  private var wanted   = false
  private var gone     = false
  private var timer    = 0
  private val observer =
    new dom.MutationObserver((_, _) => if !typing then later())

  // ---------------------------------------------------------------------------------------------
  // The form
  // ---------------------------------------------------------------------------------------------

  private def payload: Option[PartPayload] =
    if session.isDisposed then None
    else session.document.node(node).collect { case part: PartNode => part.payload }

  private def build(now: PartPayload): Unit =
    // A field that comes again keeps the focus: undo pressed in it is no reason to lose it.
    val active  = owner.activeElement
    val focused = Option
      .when(active != null && body.contains(active))(active.getAttribute("name"))
      .filter(_ != null)
    clear()
    say("")
    for
      part <- session.document.node(node).collect { case part: PartNode => part }
      open <- OpenForm.of(addIns, session, part)
    do
      try
        val made = new Shown(open, now)
        shown = Some(made)
        made.mount()
      catch
        case NonFatal(error) =>
          clear()
          say(text("not-available"))
          dom.console.error(s"The form of `${now.key}` failed: $error")
    focused.foreach(name =>
      fields.find(_.getAttribute("name") == name).foreach(_.asInstanceOf[dom.html.Element].focus())
    )

  private def clear(): Unit =
    stop()
    touched = false
    typing = false
    shown.foreach(_.unmount())
    shown = None

  def refresh(): Unit = if !gone && !taking then
    body.asInstanceOf[js.Dynamic].inert = !editor.editable
    payload.foreach(now => if !shown.exists(_.payload == now) then build(now))

  // ---------------------------------------------------------------------------------------------
  // What it says
  // ---------------------------------------------------------------------------------------------

  private def say(words: String): Unit =
    if problems.textContent != words then problems.textContent = words
    if words.isEmpty then problems.setAttribute("hidden", "")
    else problems.removeAttribute("hidden")

  private def stop(): Unit =
    if timer != 0 then window.clearTimeout(timer)
    timer = 0

  // Once the form's own handlers are done.
  private def later(): Unit = if !gone && timer == 0 then
    timer = window.setTimeout(
      () =>
        timer = 0
        if wanted then focusField(): Unit
        take()
      ,
      0
    )

  /** Reads the form, and takes over what it says now and did not say before. */
  private def take(): Unit = if !gone && !taking then
    stop()
    shown.foreach(takeFrom(_))

  private def takeFrom[S](from: Shown[S]): Unit =
    val says = from.says
    if says != from.said then
      from.said = says
      if touched then
        typing = false
        // A value that was refused may be the document's again.
        if says == Right(from.payload) then say("")
        else
          taking = true
          try
            from.settings.apply() match
              case Left(problem) => say(problem)
              case Right(_)      =>
                say("")
                payload.foreach(now => from.payload = now)
          finally taking = false

  def commit(): Unit =
    typing = false
    take()

  def isTyping: Boolean = typing

  // ---------------------------------------------------------------------------------------------
  // The focus
  // ---------------------------------------------------------------------------------------------

  private def fields: Vector[dom.Element] =
    body.querySelectorAll(PartPanel.Field).toVector.filter(_.getClientRects().length > 0)

  private def focusField(): Boolean =
    val first = fields.headOption
    first.foreach { field =>
      wanted = false
      field.asInstanceOf[dom.html.Element].focus()
    }
    first.isDefined

  def focus(): Boolean =
    // A form that loads what it offers has no field yet.
    wanted = shown.isDefined && !focusField()
    shown.isDefined

  // ---------------------------------------------------------------------------------------------
  // What may have changed it
  // ---------------------------------------------------------------------------------------------

  private def writes(target: dom.EventTarget): Boolean = target match
    case input: dom.html.Input =>
      !Set("checkbox", "radio", "color", "range", "button", "submit", "file")(input.`type`)
    case _: dom.html.TextArea => true
    case _                    => false

  private def on[E <: dom.Event](name: String)(handler: E => Unit): Unit =
    body.addEventListener(name, (event: dom.Event) => handler(event.asInstanceOf[E]))

  on[dom.Event]("input") { event =>
    touched = true
    if writes(event.target) then typing = true
  }
  on[dom.Event]("change") { _ =>
    touched = true
    typing = false
    later()
  }
  // A browser tells of a change only where the author typed it, not where a tool filled it in.
  on[dom.Event]("focusout") { _ =>
    if typing then
      typing = false
      later()
  }
  on[dom.Event]("click") { _ =>
    touched = true
    if !typing then later()
  }
  on[dom.Event]("drop") { _ => touched = true }
  on[dom.KeyboardEvent]("keydown") { event =>
    event.target match
      case input: dom.html.Input if event.key == "Enter" && !event.isComposing && writes(input) =>
        touched = true
        // Not the first button of the form.
        event.preventDefault()
        commit()
      case _ => ()
  }
  on[dom.Event]("submit") { event =>
    event.preventDefault()
    // A form of the part's may stand in a form of the page's.
    event.stopPropagation()
    commit()
  }

  observer.observe(
    body,
    new dom.MutationObserverInit:
      childList = true
      subtree = true
      attributes = true
      characterData = true
  )
  refresh()

  def dispose(): Unit = if !gone then
    observer.disconnect()
    clear()
    gone = true
    Vector(body, problems).foreach(child =>
      if child.parentNode != null then child.parentNode.removeChild(child)
    )

private[browseraddin] object PartPanel:

  /** What the focus goes to when one asks for the settings. */
  private val Field =
    "input:not([type=hidden]):not([type=file]):not(:disabled),select:not(:disabled)," +
      "textarea:not(:disabled),button:not(:disabled),[contenteditable=true]"
