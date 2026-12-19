package ember.editor.ui

import com.anjunar.scalaee.ui.browser.{DomRoot, UiBrowser}
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime, UiEnvironment}
import org.scalajs.dom

/** An element of the page into which a view is mounted: as a tree of its own, or as a branch of a
  * component's tree that stands elsewhere.
  *
  * An editor builds its surface itself and is no component. The components in its documents are an
  * application's, though: they ask their tree for beans, for a language, for what an ancestor
  * provides. With an `owner` they find the owner's. What is mounted leaves the element when it is
  * unmounted; [[dispose]] then gives the place up. When the owner goes, the branch goes with it.
  */
final class ViewPlace private (
    element: dom.Element,
    val owner: Option[AbstractComponent],
    environment: => UiEnvironment
):

  // Made with the first component: a place that is given up unused asks nothing of its owner, which may be gone by then.
  private var slot: Option[DomRoot] = None

  private def slotOf(component: AbstractComponent): DomRoot = slot.getOrElse {
    val made = Runtime.mountDetached(new DomRoot(element), component)
    slot = Some(made)
    made
  }

  /** Mounts a component as the element's content, after what is there. */
  def mount[A <: AbstractComponent](component: A): A = owner match
    case Some(holder) => Runtime.mount(component, slotOf(holder))
    case None         => Runtime.mountRoot(component, new DomRoot(element), environment)

  /** Gives the place up, once what was mounted is unmounted. */
  def dispose(): Unit =
    slot.foreach(place => if place.isBound && !place.isDisposed then Runtime.unmount(place))

object ViewPlace:

  /** `element` as a tree of its own. */
  def apply(element: dom.Element): ViewPlace = of(element, None)

  /** `element` as a branch of `owner`'s tree, if there is one, else as a tree of its own in
    * `environment`.
    */
  def of(
      element: dom.Element,
      owner: Option[AbstractComponent],
      environment: => UiEnvironment = UiBrowser.environment()
  ): ViewPlace = new ViewPlace(element, owner, environment)
