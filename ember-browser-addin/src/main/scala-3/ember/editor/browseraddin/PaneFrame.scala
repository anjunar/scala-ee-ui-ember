package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.html.{Button, ElementComponent, TextComponent}

import scala.util.control.NonFatal

/** A pane beside the document: its heading, a button that closes it, and what the add-in shows. */
private[browseraddin] final class PaneFrame(pane: PaneType, context: PaneContext, close: String)
    extends ElementComponent:

  val tagName = "div"

  override def compose(): Unit =
    addClass("ember-part-pane__frame")
    val head = new ElementComponent:
      val tagName                  = "div"
      override def compose(): Unit =
        addClass("ember-part-pane__head")
        val title = new ElementComponent:
          val tagName                  = "h2"
          override def compose(): Unit = Runtime.mount(TextComponent(pane.title), this): Unit
        Runtime.mount(title, this)
        val button = new Button()
        Runtime.mount(button, this)
        button.label("×")
        button.buttonType("button")
        button.setAttribute("aria-label", close)
        button.setAttribute("data-pane", "close")
        button.onClickHandler(_ => context.close()): Unit
    Runtime.mount(head, this)
    val body = new ElementComponent:
      val tagName                  = "div"
      override def compose(): Unit =
        addClass("ember-part-pane__body")
        try Runtime.mount(pane.show(context), this): Unit
        catch case NonFatal(error) => environment.errors.handle(error, s"the pane `${pane.id}`")
    Runtime.mount(body, this): Unit
