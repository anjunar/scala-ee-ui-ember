package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.NumberingId
import ember.editor.richtext.*

/** A region: the place in a layout that shows the content of this key.
  *
  * In a layout it is empty. [[Regions.compose]] puts the content of one language into it, and
  * [[Regions.split]] takes it out again. Regions are flat: none stands in another one.
  */
sealed trait RegionNode extends FillInNode:
  def key: RegionKey
  def kind: RegionKind

object RegionNode:

  /** The regions of the body in its order, then the hidden ones. */
  def all(document: DocumentRead): Vector[RegionNode] =
    val hidden = document.node(HiddenRegionsNode.fixedId).map(_.id)
    (document.subtreeOf(document.rootId) ++ hidden.iterator.flatMap(document.subtreeOf))
      .flatMap(document.node)
      .collect { case region: RegionNode => region }
      .toVector

  /** The region a node stands in, if it does. */
  def around(document: DocumentRead, node: NodeId): Option[RegionNode] =
    document.ancestorsOf(node).iterator.flatMap(document.node).collectFirst {
      case region: RegionNode => region
    }

  /** The region the caret is in, or the moving end of a selection. */
  def atCaret(document: DocumentRead, selection: Option[Selection]): Option[RegionNode] =
    caretOf(document, selection).flatMap(point =>
      document.node(point.owner) match
        case Some(region: RegionNode) => Some(region)
        case _                        => around(document, point.owner)
    )

  private[sdt] def caretOf(document: DocumentRead, selection: Option[Selection]): Option[Point] =
    selection.flatMap {
      case range: RangeSelection => Some(range.focus)
      case nodes: NodeSelection  =>
        nodes.nodes.headOption.filter(document.contains).map(Point.childrenBefore(_, 0))
      case _ => None
    }

  /** What is the same for both kinds: no region in a region, and none outside the page's body but
    * for the hidden ones.
    */
  private[sdt] def validate(node: RegionNode, document: DocumentRead): Vector[Violation] =
    def reject(reason: String) = Vector(Violation.reject(node, reason, document))
    around(document, node.id) match
      case Some(outer) =>
        reject(s"The region `${node.key.value}` cannot stand in the region `${outer.key.value}`.")
      case None if isHidden(node, document)                           => Vector.empty
      case None if Flow.storyOf(document, node.id) != document.rootId =>
        reject(s"The region `${node.key.value}` stands in the page's body.")
      case None => Vector.empty

  /** Whether a node belongs in a line: a field is one by its marks. */
  private[sdt] def isInline(node: EditorNode): Boolean = node match
    case opaque: OpaqueElementNode           => !opaque.isBlock
    case _: (MarkedNode | InlineElementNode) => true
    case _                                   => false

  private[sdt] def isHidden(node: RegionNode, document: DocumentRead): Boolean =
    document.parentOf(node.id).contains(HiddenRegionsNode.fixedId)

/** A region of blocks. Editing does not join its first block with what stands before it, nor its
  * last one with what comes after, as with the cell of a table.
  */
final case class RegionBlockNode(id: NodeId, key: RegionKey, children: Vector[NodeId])
    extends RegionNode
    with IsolatingElementNode:
  def kind: RegionKind = RegionKind.Block

object RegionBlockNode extends ElementNodeType[RegionBlockNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.sdt.block/1")

  /** The region as it stands in a layout. */
  def empty(id: NodeId, key: RegionKey): RegionBlockNode = RegionBlockNode(id, key, Vector.empty)

  def project(node: EditorNode): Option[RegionBlockNode] = node match
    case region: RegionBlockNode => Some(region)
    case _                       => None

  def rekey(node: RegionBlockNode, id: NodeId): RegionBlockNode = node.copy(id = id)

  def withChildren(node: RegionBlockNode, children: Vector[NodeId]): RegionBlockNode =
    node.copy(children = children)

  override def validate(node: RegionBlockNode, document: DocumentRead): Vector[Violation] =
    val place = document.parentOf(node.id).flatMap(document.node) match
      case Some(_: ParagraphNode | _: HeadingNode | _: InlineElementNode) =>
        Vector(
          Violation.reject(
            node,
            s"The region `${node.key.value}` holds blocks and stands between blocks.",
            document
          )
        )
      case _ => Vector.empty
    val content = node.children.flatMap(document.node).collect {
      case child: (TextNode | BreakNode | InlineElementNode | OpaqueElementNode) =>
        Violation.NodeRejected(
          node.id,
          s"The region `${node.key.value}` holds blocks, not text.",
          document.pathTo(child.id)
        )
    }
    RegionNode.validate(node, document) ++ place ++ content

/** A region in a line of text: the layout says that there is a heading, the content what it says.
  */
final case class RegionInlineNode(id: NodeId, key: RegionKey, children: Vector[NodeId])
    extends RegionNode
    with InlineElementNode:
  def kind: RegionKind = RegionKind.Inline

object RegionInlineNode extends ElementNodeType[RegionInlineNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.sdt.inline/1")

  /** The region as it stands in a layout. */
  def empty(id: NodeId, key: RegionKey): RegionInlineNode = RegionInlineNode(id, key, Vector.empty)

  def project(node: EditorNode): Option[RegionInlineNode] = node match
    case region: RegionInlineNode => Some(region)
    case _                        => None

  def rekey(node: RegionInlineNode, id: NodeId): RegionInlineNode = node.copy(id = id)

  def withChildren(node: RegionInlineNode, children: Vector[NodeId]): RegionInlineNode =
    node.copy(children = children)

  override def validate(node: RegionInlineNode, document: DocumentRead): Vector[Violation] =
    val place = document.parentOf(node.id).flatMap(document.node) match
      case Some(_: ParagraphNode | _: HeadingNode | _: InlineElementNode | _: HiddenRegionsNode) =>
        Vector.empty
      case _ =>
        Vector(
          Violation.reject(
            node,
            s"The region `${node.key.value}` stands in a line of text, not between blocks.",
            document
          )
        )
    RegionNode.validate(node, document) ++ place ++ InlineContent.validate(node, document)

/** Where a layout shows every region it does not place itself ("the rest"), in the order of the
  * content. Each layout has exactly one, so that nothing an author writes is missing on a device
  * without somebody having decided it. Its id is fixed, hence there cannot be two.
  *
  * It is empty in a layout. In a composed page it holds a [[RegionBlockNode]] for each region of
  * blocks, and a paragraph with a [[RegionInlineNode]] for each region of text.
  */
final case class RegionRestNode(id: NodeId, children: Vector[NodeId])
    extends IsolatingElementNode
    with FrameNode

object RegionRestNode extends ElementNodeType[RegionRestNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.sdt.rest/1")

  /** The node id of the rest, in every layout. */
  val fixedId: NodeId = NodeId("ember.sdt.rest")

  /** The rest as it stands in a layout. */
  val empty: RegionRestNode = RegionRestNode(fixedId, Vector.empty)

  def project(node: EditorNode): Option[RegionRestNode] = node match
    case rest: RegionRestNode => Some(rest)
    case _                    => None

  def rekey(node: RegionRestNode, id: NodeId): RegionRestNode = node.copy(id = id)

  def withChildren(node: RegionRestNode, children: Vector[NodeId]): RegionRestNode =
    node.copy(children = children)

  override def validate(node: RegionRestNode, document: DocumentRead): Vector[Violation] =
    def reject(reason: String) = Violation.reject(node, reason, document)
    val id                     =
      if node.id == fixedId then Vector.empty
      else Vector(reject(s"A layout has one place for the rest, `${fixedId.value}`."))
    val place =
      if RegionNode.around(document, node.id).isEmpty &&
        Flow.storyOf(document, node.id) == document.rootId
      then Vector.empty
      else Vector(reject("The rest stands in the page's body, outside of its regions."))
    val line = document.parentOf(node.id).flatMap(document.node) match
      case Some(_: ParagraphNode | _: HeadingNode | _: InlineElementNode) =>
        Vector(reject("The rest stands between blocks."))
      case _ => Vector.empty
    id ++ place ++ line

/** The regions a layout leaves out on purpose: a part of the head that holds them, empty in a
  * layout, with their content in a composed page. To show one again is to move it into the body.
  */
final case class HiddenRegionsNode(id: NodeId, children: Vector[NodeId])
    extends ElementNode
    with HeadPartNode

object HiddenRegionsNode extends ElementNodeType[HiddenRegionsNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.sdt.hidden/1")

  /** The node id of the hidden regions, in every layout. */
  val fixedId: NodeId = NodeId("ember.sdt.hidden")

  /** The head part that holds these regions. */
  def of(regions: RegionNode*): HiddenRegionsNode =
    HiddenRegionsNode(fixedId, regions.iterator.map(_.id).toVector)

  def project(node: EditorNode): Option[HiddenRegionsNode] = node match
    case hidden: HiddenRegionsNode => Some(hidden)
    case _                         => None

  def rekey(node: HiddenRegionsNode, id: NodeId): HiddenRegionsNode = node.copy(id = id)

  def withChildren(node: HiddenRegionsNode, children: Vector[NodeId]): HiddenRegionsNode =
    node.copy(children = children)

  override def validate(node: HiddenRegionsNode, document: DocumentRead): Vector[Violation] =
    val id =
      if node.id == fixedId then Vector.empty
      else
        Vector(
          Violation.reject(node, s"The hidden regions' node id is `${fixedId.value}`.", document)
        )
    val content = node.children.flatMap(document.node).collect {
      case child if !child.isInstanceOf[RegionNode] =>
        Violation.NodeRejected(
          node.id,
          "The hidden regions hold regions and nothing else.",
          document.pathTo(child.id)
        )
    }
    id ++ content

/** What [[Regions.compose]] notes in the head of the page it makes, for [[Regions.split]]: what
  * cannot be seen in the page once it is edited. No layout has it, and none is stored with it.
  *
  * @param order
  *   the keys of the content, in its order
  * @param numberings
  *   the numbering definitions the layout had of its own; `None` if it had no numbering sheet
  * @param joined
  *   the regions the author joined to others
  * @param deleted
  *   the regions the author deleted
  */
final case class ComposedNode(
    id: NodeId,
    order: Vector[RegionKey],
    numberings: Option[Vector[NumberingId]],
    joined: Vector[RegionJoin] = Vector.empty,
    deleted: Vector[RegionKey] = Vector.empty
) extends HeadPartNode

object ComposedNode extends NodeType[ComposedNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.sdt.composed/1")

  /** The node id of the note, in every composed page. */
  val fixedId: NodeId = NodeId("ember.sdt.composed")

  /** The note of a page, if it has one. */
  def of(document: DocumentRead): Option[ComposedNode] =
    document.node(fixedId).collect { case note: ComposedNode => note }

  def project(node: EditorNode): Option[ComposedNode] = node match
    case composed: ComposedNode => Some(composed)
    case _                      => None

  def rekey(node: ComposedNode, id: NodeId): ComposedNode = node.copy(id = id)

  override def validate(node: ComposedNode, document: DocumentRead): Vector[Violation] =
    if node.id == fixedId then Vector.empty
    else
      Vector(
        Violation.reject(node, s"The composed page's note has the id `${fixedId.value}`.", document)
      )
