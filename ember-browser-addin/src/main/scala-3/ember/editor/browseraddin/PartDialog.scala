package ember.editor.browseraddin

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{Button, ElementComponent, TextComponent}
import ember.editor.actions.ActionText
import ember.editor.addin.PartType
import ember.editor.core.EditorError
import org.scalajs.dom

import scala.scalajs.js

/** The settings of a part in a modal `dialog`: its form, what is wrong with it, OK and Cancel. It
  * looks like the editor's own dialogs (`ember-dialog`, `ember-form-dialog`).
  *
  * OK stays open while the form cannot be read, or the part finds its settings incomplete
  * (`PartType.check`).
  */
private[browseraddin] final class PartDialog[S](
    part: PartType[S],
    form: PartForm[S],
    text: ActionText,
    submit: S => Either[EditorError, Unit],
    closed: () => Unit
) extends ElementComponent:

  val tagName = "dialog"

  private val message = Property("")
  private var closing = false

  private def child(tag: String)(content: ElementComponent => Unit): Unit =
    val made = new ElementComponent:
      val tagName                  = tag
      override def compose(): Unit = content(this)
    Runtime.mount(made, this): Unit

  private def button(parent: AbstractComponent, label: String, kind: String, key: String): Button =
    val made = new Button()
    Runtime.mount(made, parent)
    made.label(label)
    made.buttonType(kind)
    made.setAttribute("data-dialog", key)
    made

  override def compose(): Unit =
    addClass("ember-dialog")
    addClass("ember-form-dialog")
    addClass("ember-part-dialog")
    setAttribute("aria-label", part.title)
    child("h2")(heading => Runtime.mount(TextComponent(part.title), heading): Unit)
    child("form") { body =>
      body.setAttribute("novalidate", "")
      Runtime.mount(form.component, body)
      val problems = new ElementComponent:
        val tagName                  = "p"
        override def compose(): Unit =
          setAttribute("role", "alert")
          addClass("ember-dialog-error")
          Runtime.mount(TextComponent.bind(message), this): Unit
      Runtime.mount(problems, body)
      val buttons = new ElementComponent:
        val tagName                  = "div"
        override def compose(): Unit =
          addClass("ember-dialog-buttons")
          button(this, text("apply"), "submit", "apply"): Unit
          button(this, text("cancel"), "button", "cancel").onClickHandler(_ => finish()): Unit
      Runtime.mount(buttons, body)
      body.onHandler("submit") { event =>
        event.preventDefault()
        // A form of the part's may stand in a form of the page's.
        event.stopPropagation()
        apply()
      }
    }
    onHandler("cancel") { event => event.preventDefault(); finish() }
    onHandler("close")(_ => finish())

  private def apply(): Unit =
    val result = for
      settings <- form.settings.left.map(_.message)
      _        <- part.check(settings).map(_.message) match
        case Vector() => Right(())
        case problems => Left(problems.mkString(" "))
      _ <- submit(settings).left.map(_.message)
    yield ()
    result.fold(message.set, _ => finish())

  private def native: Option[js.Dynamic] =
    DomNodes.option(host).map(_.asInstanceOf[js.Dynamic])

  def show(): Unit =
    native.foreach { dialog =>
      dialog.showModal()
      form.shown()
      // A form without a field to focus: the browser's choice would be its first control.
      val active = dialog.ownerDocument.activeElement.asInstanceOf[dom.Element]
      if active == null || !dialog.asInstanceOf[dom.Element].contains(active) then dialog.focus()
    }

  /** Takes the dialog off the page's top layer, before it is unmounted. */
  def hide(): Unit =
    closing = true
    if isBound && !isDisposed then
      native.foreach(dialog => if dialog.open.asInstanceOf[Boolean] then dialog.close())

  private def finish(): Unit =
    if !closing then
      closing = true
      closed()
