package ember.editor.toolbar

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.html.{Button, ElementComponent, TextComponent}
import ember.editor.core.*
import org.scalajs.dom

/** A [[DialogForm]] as a native modal `dialog`: a fieldset per section, a text box (with its
  * suggestions), a list or a check box per field, the error of the last Apply, Apply and Cancel. A
  * check box of a mixed selection starts undecided (`indeterminate`) and stays so until it is
  * clicked. Tab stays inside the dialog; Escape and Cancel close it.
  */
final class FormDialog(form: DialogForm, closed: () => Unit) extends ElementComponent:
  val tagName         = "dialog"
  private val error   = Property("")
  private val fields  = new FormFields(form.sections)
  private var closing = false

  override def compose(): Unit =
    addClass("ember-dialog")
    addClass("ember-form-dialog")
    setAttribute("aria-label", form.title)
    val heading = new ElementComponent:
      val tagName                  = "h2"
      override def compose(): Unit = Runtime.mount(TextComponent(form.title), this)
    Runtime.mount(heading, this)
    val body = new ElementComponent:
      val tagName                  = "form"
      override def compose(): Unit =
        fields.mountInto(this)
        val status = new ElementComponent:
          val tagName                  = "p"
          override def compose(): Unit =
            setAttribute("role", if form.actions.isEmpty then "alert" else "status")
            addClass("ember-dialog-error")
            Runtime.mount(TextComponent.bind(error), this)
        Runtime.mount(status, this)
        val buttons = new ElementComponent:
          val tagName                  = "div"
          override def compose(): Unit =
            addClass("ember-dialog-buttons")
            if form.actions.isEmpty then
              val apply = new Button()
              Runtime.mount(apply, this)
              apply.label(form.apply)
              apply.buttonType("submit")
              apply.setAttribute("data-dialog", "apply")
            form.actions.foreach { action =>
              val button = new Button()
              Runtime.mount(button, this)
              button.label(action.label)
              button.buttonType(if action.default then "submit" else "button")
              button.setAttribute("data-dialog", action.key)
              if !action.default then button.onClickHandler(_ => run(action))
            }
            val cancel = new Button()
            Runtime.mount(cancel, this)
            cancel.label(form.cancel)
            cancel.buttonType("button")
            cancel.setAttribute("data-dialog", "cancel")
            cancel.onClickHandler(_ => finish())
        Runtime.mount(buttons, this)
        onHandler("submit") { event =>
          event.preventDefault()
          // The editor may stand in a form of the page's.
          event.stopPropagation()
          form.defaultAction match
            case Some(action) => run(action)
            case None         =>
              form.submit(fields.values).fold(problem => error.set(problem.message), _ => finish())
        }
    Runtime.mount(body, this)
    onHandler("cancel") { event => event.preventDefault(); finish() }
    onHandler("close")(_ => finish())
    onHandler("keydown") { event =>
      val key = event.raw.asInstanceOf[dom.KeyboardEvent]
      if key.key == "Escape" && !form.modal then
        event.preventDefault()
        finish()
      else if form.modal && key.key == "Tab" && !key.altKey && !key.ctrlKey && !key.metaKey then
        val element = DomNodes.raw(host).asInstanceOf[dom.HTMLElement]
        val stops   = element.querySelectorAll(
          "input:not([disabled]), select:not([disabled]), textarea:not([disabled]), " +
            "button:not([disabled])"
        )
        if stops.length > 0 then
          val first  = stops(0).asInstanceOf[dom.HTMLElement]
          val last   = stops(stops.length - 1).asInstanceOf[dom.HTMLElement]
          val active = element.ownerDocument.activeElement
          if key.shiftKey && active == first then
            event.preventDefault()
            last.focus()
          else if !key.shiftKey && active == last then
            event.preventDefault()
            first.focus()
    }

  /** Shows the dialog, modally unless the form says otherwise, and puts the focus on its first
    * field.
    */
  def show(): Unit =
    val element = DomNodes.raw(host)
    if form.modal then element.asInstanceOf[scala.scalajs.js.Dynamic].showModal()
    else element.asInstanceOf[scala.scalajs.js.Dynamic].show()
    fields.shown(element.asInstanceOf[dom.HTMLElement])
    fields.focus()

  /** Closes the dialog, as Cancel does. */
  def close(): Unit = finish()

  // An action of a dialog that stays open: its answer, or its error, in the message line.
  private def run(action: FormAction): Unit =
    error.set(action.run(fields.values).fold(_.message, identity))

  /** The message the dialog shows: the error of the last Apply, or the answer of the last action.
    */
  def message: String = error.get

  private def finish(): Unit = if !closing then
    closing = true
    form.closed()
    closed()
