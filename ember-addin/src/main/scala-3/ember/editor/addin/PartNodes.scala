package ember.editor.addin

import ember.editor.core.*
import ember.editor.richtext.{HeadingNode, ParagraphNode}

/** A part of an add-in in the document. An atom: the content around it treats it as one unit, and
  * its inside is the add-in's.
  *
  * All parts of all add-ins are these two node types, one for a block and one in a line of text. A
  * document with a part therefore loads wherever this module is, with or without the add-in.
  */
sealed trait PartNode extends AtomNode with DescribedNode:
  def payload: PartPayload

  /** The same part with another payload. */
  def withPayload(payload: PartPayload): PartNode

  final def alternativeText: String = payload.alt

object PartNode:

  /** Every part of the document, in its order: those of the body, of its notes and of the head's
    * stories.
    */
  def all(document: DocumentRead): Vector[PartNode] =
    (document.subtreeOf(document.rootId).iterator ++
      document.headId.iterator.flatMap(document.subtreeOf))
      .flatMap(document.node)
      .collect { case part: PartNode => part }
      .toVector

  /** The part a selection names, if it names one part and nothing else. */
  def selected(document: DocumentRead, selection: Option[Selection]): Option[PartNode] =
    selection.flatMap {
      case nodes: NodeSelection if nodes.nodes.size == 1 =>
        document.node(nodes.nodes.head).collect { case part: PartNode => part }
      case _ => None
    }

/** A part that stands as a block. */
final case class PartBlockNode(
    id: NodeId,
    payload: PartPayload,
    format: FormatSet = FormatSet.empty
) extends PartNode
    with FormattedNode:

  override def isBlock: Boolean = true

  def withPayload(payload: PartPayload): PartBlockNode = copy(payload = payload)
  def withFormat(format: FormatSet): PartBlockNode     = copy(format = format)

object PartBlockNode extends NodeType[PartBlockNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.addin.block/1")

  def project(node: EditorNode): Option[PartBlockNode] = node match
    case part: PartBlockNode => Some(part)
    case _                   => None

  def rekey(node: PartBlockNode, id: NodeId): PartBlockNode = node.copy(id = id)

  /** A block stands among blocks, never in a line of text. */
  override def validate(node: PartBlockNode, document: DocumentRead): Vector[Violation] =
    document.parentOf(node.id).flatMap(document.node) match
      case Some(_: ParagraphNode | _: HeadingNode | _: InlineElementNode) =>
        Vector(
          Violation.reject(
            node,
            s"The part `${node.payload.key}` stands between blocks, not in a line of text.",
            document
          )
        )
      case _ => Vector.empty

/** A part in a line of text. */
final case class PartInlineNode(
    id: NodeId,
    payload: PartPayload,
    marks: MarkSet = MarkSet.empty
) extends PartNode
    with MarkedNode:

  def withPayload(payload: PartPayload): PartInlineNode = copy(payload = payload)
  def withMarks(marks: MarkSet): PartInlineNode         = copy(marks = marks)

object PartInlineNode extends NodeType[PartInlineNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.addin.inline/1")

  def project(node: EditorNode): Option[PartInlineNode] = node match
    case part: PartInlineNode => Some(part)
    case _                    => None

  def rekey(node: PartInlineNode, id: NodeId): PartInlineNode = node.copy(id = id)

  /** A part of a line stands in a line of text, never among the root's blocks. */
  override def validate(node: PartInlineNode, document: DocumentRead): Vector[Violation] =
    if document.parentOf(node.id).contains(document.rootId) then
      Vector(
        Violation.reject(
          node,
          s"The part `${node.payload.key}` stands in a line of text, not between blocks.",
          document
        )
      )
    else Vector.empty
