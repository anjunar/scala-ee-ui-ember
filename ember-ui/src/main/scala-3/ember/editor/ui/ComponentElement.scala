package ember.editor.ui

import ember.editor.core.EditorNode
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.ElementComponent

import scala.util.control.NonFatal

/** The element that stands for a node a component shows ([[ComponentSemantics]]), and the component
  * in it.
  *
  * @param editing
  *   whether the node is shown in an editor: there the element is one unit for the caret, and its
  *   inside is inert
  */
final class ComponentElement private[ui] (tagName: String, val editing: Boolean)
    extends SemanticElement(tagName):

  private var node                 = Option.empty[EditorNode]
  private var wanted               = Option.empty[AbstractComponent]
  private var inside               = Option.empty[AbstractComponent]
  private var holder: ComponentBox = null

  /** The component in the element; `None` where it is empty or its component failed. */
  def component: Option[AbstractComponent] = inside

  /** The node the component was made for, or brought to. */
  private[ui] def shown: Option[EditorNode] = node

  /** The component stays and shows `next`. */
  private[ui] def shows(next: EditorNode): Unit = node = Some(next)

  /** Puts another component into the element, in place of the one there. */
  private[ui] def show(next: EditorNode, made: Option[AbstractComponent]): Unit =
    node = Some(next)
    wanted = made
    if isBound then put()

  private var name = Option.empty[String]

  /** The element's name for a screen reader, in an editor. */
  private[ui] def setName(next: Option[String]): Unit =
    if next != name then
      name = next
      if isBound then writeName()

  private def writeName(): Unit =
    if editing then
      name match
        case Some(words) =>
          host.setAttribute("role", "group")
          host.setAttribute("aria-label", words)
        case None =>
          host.removeAttribute("role")
          host.removeAttribute("aria-label")

  override def compose(): Unit =
    super.compose()
    if editing then
      host.setAttribute("contenteditable", "false")
      if name.isDefined then writeName()
      holder = Runtime.mount(new ComponentBox(tagName), this)
    put()

  private def put(): Unit =
    inside.foreach(old => if old.isBound && !old.isDisposed then Runtime.unmount(old))
    inside = None
    wanted.foreach { made =>
      val place = if holder == null then this else holder
      try inside = Some(Runtime.mount(made, place))
      catch
        case NonFatal(error) =>
          environment.errors.handle(error, s"the component of `${node.fold("")(_.id.value)}`")
    }
    wanted = None

/** The box between an editor's element and the component in it: what it holds is shown and answers
  * no click, no key and no Tab.
  */
private final class ComponentBox(val tagName: String) extends ElementComponent:
  override def compose(): Unit = host.setAttribute("inert", "")
