package ember.editor.html

import ember.editor.core.*

/** What an element holds in its HTML: a child of the document, or an element around several that no
  * node of the document stands for.
  */
enum HtmlChild:

  case Node(id: NodeId)

  /** An element around children.
    *
    * @param key
    *   what tells it from the other groups among the children of one node, also from those inside
    *   of another group, from one document to the next: a view keeps the element of a key while its
    *   tag stays the same
    */
  case Group(key: String, shape: HtmlShape.Element, children: Vector[HtmlChild])

object HtmlChild:

  extension (children: Vector[HtmlChild])
    /** The nodes, in order, whatever groups they stand in. */
    def nodes: Vector[NodeId] = children.flatMap {
      case HtmlChild.Node(id)              => Vector(id)
      case HtmlChild.Group(_, _, children) => children.nodes
    }

/** How a document is laid out as a page in HTML (3.6): the shapes of its nodes laid out, after
  * every description and refinement, and elements around children, such as the `section` around the
  * blocks between two section breaks.
  *
  * The views and the HTML export follow it. A copy to the clipboard does not: another program gets
  * the document's meaning, not its page ([[HtmlSupport.withoutLayout]]).
  */
trait HtmlLayout extends HtmlRefinement:

  /** The children of `parent` as its HTML holds them, each in one place at most: a child left out
    * is not shown.
    *
    * `children` are the parent's in their order. While a view is brought to a new document it may
    * be asked with fewer, or with some that are leaving, so an answer follows from what is given
    * here.
    */
  def arrange(
      parent: ElementNode,
      children: Vector[HtmlChild],
      document: DocumentRead,
      profile: RenderProfile
  ): Vector[HtmlChild]

  /** Whether the HTML of an opaque element holds what the element holds: a text box's text. Without
    * a layout none does.
    */
  def opens(node: OpaqueElementNode): Boolean = false
