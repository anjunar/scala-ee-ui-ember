package ember.editor.control.client

import com.anjunar.scalaee.property.ReadOnlyProperty
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.dsl.DslLayer.{child, render}
import com.anjunar.scalaee.ui.html.AttributeDsl.{ariaLabel, ariaLabel_=}
import com.anjunar.scalaee.ui.html.EventDsl.on
import com.anjunar.scalaee.ui.html.ElementComponent
import com.anjunar.scalaee.ui.html.TextComponent.text
import ember.editor.control.EditorWindows

import scala.scalajs.js

/** The dialogs of the editor as modal `dialog`s of the browser: over everything the page has,
  * wherever in it the editor stands, and without the page knowing of them.
  */
private[client] object ModalWindows extends EditorWindows:

  def open(title: ReadOnlyProperty[String], fields: Int, closed: () => Unit)(
      body: AbstractComponent ?=> Unit
  )(using owner: AbstractComponent): () => Unit =
    val window  = Runtime.mount(new Modal(title, closed, body), owner)
    val element = DomNodes.raw(window.host).asInstanceOf[js.Dynamic]
    element.showModal()
    () =>
      element.close()
      Runtime.unmount(window)

  private final class Heading(title: ReadOnlyProperty[String]) extends ElementComponent:
    val tagName                  = "h2"
    override def compose(): Unit = render(this)(text(title) {})

  private final class Modal(
      title: ReadOnlyProperty[String],
      closed: () => Unit,
      body: AbstractComponent ?=> Unit
  ) extends ElementComponent:
    val tagName                  = "dialog"
    override def compose(): Unit = render(this) {
      addClass("ember-markdown-dialog")
      ariaLabel = title
      // Escape, and the gesture that goes back on a phone.
      on("cancel") { event =>
        event.preventDefault()
        closed()
      }
      child(new Heading(title)) {}
      body
    }
