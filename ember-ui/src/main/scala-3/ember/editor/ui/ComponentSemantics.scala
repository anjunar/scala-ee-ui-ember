package ember.editor.ui

import ember.editor.core.*
import ember.editor.html.*
import com.anjunar.scalaee.ui.component.AbstractComponent

/** A description whose node a component of its own shows: a part of an add-in, whose look is an
  * application's view and no tag with attributes.
  *
  * The HTML output without components -- an export, the clipboard, a mail -- still takes
  * [[HtmlSemantics.shapeIn]]. A view takes [[frameIn]], the element that stands for the node, and
  * puts [[componentIn]] into it. As the description is an entry of a profile's [[HtmlSupport]] like
  * any other, every view of the profile shows the component: the continuous one, the pages, a page
  * rendered on a server.
  *
  * In the editor the element is one unit for the caret (`contenteditable="false"`), and what is in
  * it is `inert`: a click selects the node and presses no button of the component, and Tab does not
  * stop in it.
  */
trait ComponentSemantics[N <: EditorNode] extends HtmlSemantics[N]:

  /** The element that stands for the node: its tag, its attributes and its presentation. The
    * support's refinements apply to it as to every shape.
    */
  def frameIn(node: N, document: DocumentRead, profile: RenderProfile): HtmlShape.Element

  /** What stands in the element, made anew with each call and not yet mounted; `None` for an empty
    * element. A component that fails while it is mounted leaves the element empty and is told to
    * the tree's error handler: one broken part does not take the page with it.
    */
  def componentIn(
      node: N,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[AbstractComponent]

  /** What an editor calls the node to a screen reader, which hears nothing of the inert inside. */
  def nameIn(node: N, document: DocumentRead): Option[String] = None

  /** Whether the component made for `before` shows `after` as well. If not, it is replaced. */
  def sameComponent(before: N, after: N): Boolean = before == after

object ComponentSemantics:

  /** The element that stands for `node` where `support` shows it with a component, its refinements
    * applied; `None` where the node has no such description.
    */
  def frameOf(
      support: HtmlSupport,
      node: EditorNode,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[HtmlShape.Element] =
    // The first description of a node is the one that counts, as in `HtmlSupport.shapeIn`.
    support.entries.find(_.nodeType.project(node).isDefined).flatMap {
      case own: ComponentSemantics[?] => frame(own, support, node, document, profile)
      case _                          => None
    }

  private def frame[N <: EditorNode](
      semantics: ComponentSemantics[N],
      support: HtmlSupport,
      node: EditorNode,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[HtmlShape.Element] =
    semantics.nodeType.project(node).map(refined(semantics, support, _, document, profile))

  private def refined[N <: EditorNode](
      semantics: ComponentSemantics[N],
      support: HtmlSupport,
      node: N,
      document: DocumentRead,
      profile: RenderProfile
  ): HtmlShape.Element =
    val frame = semantics.frameIn(node, document, profile)
    support.refine(node, document, profile, frame) match
      case element: HtmlShape.Element => element
      case _                          => frame

  private[ui] def view[N <: EditorNode](
      semantics: ComponentSemantics[N],
      support: HtmlSupport
  ): NodeView[N] = new NodeView[N]:

    val nodeType: NodeType[N] = semantics.nodeType

    // A component reads its document: the projection calls the methods that give it one.
    private def needsDocument: Nothing =
      throw EditorContractViolation("A component of a node is made with its document.")

    def create(node: N, profile: RenderProfile): AbstractComponent = needsDocument

    def update(component: AbstractComponent, node: N, profile: RenderProfile): Unit = needsDocument

    def accepts(component: AbstractComponent, node: N, profile: RenderProfile): Boolean =
      needsDocument

    override def create(
        node: N,
        document: DocumentRead,
        profile: RenderProfile
    ): AbstractComponent =
      val frame   = refined(semantics, support, node, document, profile)
      val element = new ComponentElement(frame.tag, profile == RenderProfile.Editor)
      element.setAttributes(frame.attributes)
      element.setPresentation(frame.presentation)
      element.setName(semantics.nameIn(node, document))
      element.show(node, semantics.componentIn(node, document, profile))
      element

    override def accepts(
        component: AbstractComponent,
        node: N,
        document: DocumentRead,
        profile: RenderProfile
    ): Boolean = component match
      case element: ComponentElement =>
        element.editing == (profile == RenderProfile.Editor) &&
        element.tagName == refined(semantics, support, node, document, profile).tag
      case _ => false

    override def update(
        component: AbstractComponent,
        node: N,
        document: DocumentRead,
        profile: RenderProfile
    ): Unit = component match
      case element: ComponentElement =>
        val frame = refined(semantics, support, node, document, profile)
        element.setAttributes(frame.attributes)
        element.setPresentation(frame.presentation)
        element.setName(semantics.nameIn(node, document))
        val before = element.shown.flatMap(nodeType.project)
        if before.exists(semantics.sameComponent(_, node)) then element.shows(node)
        else element.show(node, semantics.componentIn(node, document, profile))
      case _ =>
        throw EditorContractViolation(s"The view of `${node.id.value}` contradicts its `accepts`.")
