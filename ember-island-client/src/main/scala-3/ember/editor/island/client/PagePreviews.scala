package ember.editor.island.client

import com.anjunar.scalaee.property.Subscription
import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import ember.editor.addin.Placement
import ember.editor.core.NodeId
import ember.editor.island.Names
import org.scalajs.dom

import scala.collection.mutable
import scala.scalajs.js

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
  *
  * The copy stands where the part itself would stand, with nothing around it, so that the site's
  * styles find it as they do in an editor that has the parts itself. Until the page has shown the
  * part, which takes a moment for a new one, and for one that shows nothing, its name is there.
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

  private var shown  = Option.empty[dom.Element]
  private var copies = Vector.empty[dom.Node]

  override def compose(): Unit =
    addClass("ember-part-preview")
    Runtime.mount(TextComponent(title), this): Unit
    own(Subscription.onClose {
      previews.leave(this)
      copies.foreach(PartPreview.remove)
    })

  override def afterCompose(): Unit = previews.follow(this, node)

  private[client] def take(from: dom.Element): Unit =
    // Most changes are about another part.
    if !isDisposed && !shown.exists(_.isEqualNode(from)) then
      DomNodes.option(host).foreach { name =>
        val standing = copies.headOption.getOrElse(name)
        Option(standing.parentNode).foreach { place =>
          val next = PartPreview.copiesOf(from)
          shown = Some(PartPreview.copyOf(from))
          (if next.isEmpty then Vector(name) else next)
            .foreach(place.insertBefore(_, standing))
          (name +: copies).filterNot(next.isEmpty && _ == name).foreach(PartPreview.remove)
          copies = next
        }
      }

private object PartPreview:

  // One that no program runs in: what is copied there does not come to life.
  private val quiet =
    dom.document.asInstanceOf[js.Dynamic].implementation.createHTMLDocument("")

  private def copyOf(element: dom.Element): dom.Element =
    quiet.importNode(element, true).asInstanceOf[dom.Element]

  /** What is in the element, to be shown elsewhere. What a program has put into a custom element is
    * a picture of it here, as everything is: the program would begin with an empty one of its own.
    */
  private def copiesOf(from: dom.Element): Vector[dom.Node] =
    val copy = copyOf(from)
    elements(copy).filter(_.localName.contains('-')).foreach { custom =>
      val still = quiet.createElement("div").asInstanceOf[dom.Element]
      (0 until custom.attributes.length)
        .map(custom.attributes(_))
        .foreach(attribute => still.setAttribute(attribute.name, attribute.value))
      while custom.firstChild != null do still.appendChild(custom.firstChild)
      custom.parentNode.replaceChild(still, custom)
    }
    // The page's components have comments between them.
    nodes(copy).filter(_.nodeType != dom.Node.COMMENT_NODE)

  private def nodes(of: dom.Node): Vector[dom.Node] =
    (0 until of.childNodes.length).map(of.childNodes(_)).toVector

  private def elements(of: dom.Element): Vector[dom.Element] =
    val found = of.querySelectorAll("*")
    (0 until found.length).map(found(_)).toVector

  private def remove(node: dom.Node): Unit =
    Option(node.parentNode).foreach(_.removeChild(node): Unit)
