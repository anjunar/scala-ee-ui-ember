package ember.editor.island.client

import com.anjunar.scalaee.property.Subscription
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.addin.Placement
import ember.editor.core.NodeId
import ember.editor.island.Names
import org.scalajs.dom

import scala.collection.mutable

/** What the parts of the document look like, as the page shows them beside this editor
  * (`PageEditor`): components of the page's, which change whenever the page changes them.
  */
private[client] final class PagePreviews(element: dom.Element):

  private val followers = mutable.LinkedHashMap.empty[PartPreview, NodeId]
  private var watched   = Option.empty[dom.Element]
  private val observer  = new dom.MutationObserver((_, _) => tell())

  // They stand beside the element from the first moment on, but a page may be built around it anew.
  private def shelf: Option[dom.Element] =
    val found = Option(element.parentNode)
      .collect { case parent: dom.Element => parent }
      .flatMap(parent =>
        (0 until parent.children.length)
          .map(parent.children(_))
          .find(_.hasAttribute(Names.Previews))
      )
    if found != watched then
      observer.disconnect()
      watched = found
      found.foreach(
        observer.observe(
          _,
          new dom.MutationObserverInit:
            childList = true
            subtree = true
            attributes = true
            characterData = true
        )
      )
    found

  /** The page's element that shows this part. */
  private def of(node: NodeId): Option[dom.Element] = shelf.flatMap(shelf =>
    (0 until shelf.children.length)
      .map(shelf.children(_))
      .find(_.getAttribute(Names.Preview) == node.value)
  )

  private def tell(): Unit = followers.foreach((follower, node) => of(node).foreach(follower.take))

  def follow(follower: PartPreview, node: NodeId): Unit =
    followers(follower) = node
    of(node).foreach(follower.take)

  def leave(follower: PartPreview): Unit = followers.remove(follower): Unit

  def close(): Unit =
    observer.disconnect()
    watched = None

/** A part at its place in the document: a copy of what the page shows of it. The part lives in the
  * page; here nobody can use it, and the settings are what an author changes.
  */
private[client] final class PartPreview(
    node: NodeId,
    title: String,
    placement: Placement,
    previews: PagePreviews
) extends ElementComponent:

  val tagName: String = placement match
    case Placement.Block  => "div"
    case Placement.Inline => "span"

  private var shown = Option.empty[dom.Element]

  override def compose(): Unit =
    addClass("ember-part-preview")
    // Until the page has shown it, which takes a moment for a new one.
    setAttribute("data-title", title)
    own(Subscription.onClose(previews.leave(this)))

  override def afterCompose(): Unit = previews.follow(this, node)

  private[client] def take(from: dom.Element): Unit =
    // Most changes are about another part.
    if !isDisposed && !shown.exists(_.isEqualNode(from)) then
      DomNodes.option(host).collect { case element: dom.Element => element }.foreach { element =>
        val copy = from.cloneNode(true).asInstanceOf[dom.Element]
        shown = Some(from.cloneNode(true).asInstanceOf[dom.Element])
        while element.firstChild != null do element.removeChild(element.firstChild)
        while copy.firstChild != null do element.appendChild(copy.firstChild): Unit
      }
