package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.{NumberingDefinitionNode, NumberingSheetNode}

import scala.collection.mutable

/** The ids of a content's nodes.
  *
  * A node has one id in the content and may need another one in the page: when the layout has the
  * same, or its region stands twice. It is then called `x~1` in place of `x`. Back in the content
  * every node gets the shortest name of its kind that is free, in the order of the content, so the
  * way to the page and back changes nothing.
  */
private[sdt] object NodeNames:

  /** An id without its number: `x` for `x~1`. */
  def base(id: NodeId): String =
    var text = id.value
    var at   = text.lastIndexOf('~')
    while at > 0 && at < text.length - 1 && text.substring(at + 1).forall(isDigit) do
      text = text.substring(0, at)
      at = text.lastIndexOf('~')
    text

  private def isDigit(c: Char): Boolean = c >= '0' && c <= '9'

  /** The shortest free name of this kind. Takes it. */
  def short(base: String, taken: mutable.Set[NodeId]): NodeId =
    var id     = NodeId(base)
    var number = 1
    while !taken.add(id) do
      id = NodeId(s"$base~$number")
      number += 1
    id

  /** The short names of these nodes, one after the other. */
  def short(nodes: Iterable[NodeId], taken: mutable.Set[NodeId]): Map[NodeId, NodeId] =
    nodes.iterator.map(id => id -> short(base(id), taken)).toMap

  /** The ids of these nodes where they are free, and short names for the others. */
  def kept(nodes: Iterable[NodeId], taken: mutable.Set[NodeId]): Map[NodeId, NodeId] =
    nodes.iterator.map(id => id -> (if taken.add(id) then id else short(base(id), taken))).toMap

  def namedBy(node: EditorNode): Set[NodeId] = node match
    case reference: NodeReference => reference.namedNodes
    case _                        => Set.empty

  /** A node under its new id, with its children and what it names under theirs. */
  def renamed(
      schema: Schema,
      node: EditorNode,
      names: Map[NodeId, NodeId],
      references: Map[NodeId, NodeId]
  ): EditorNode =
    val pointing = node match
      case reference: NodeReference =>
        reference.withNamedNodes(id => references.getOrElse(id, id))
      case other => other
    val placed = pointing match
      case element: ElementNode => withChildren(schema, element, element.children.map(names))
      case other                => other
    names.get(node.id).filter(_ != node.id).fold(placed)(rekeyed(schema, placed, _))

  def rekeyed(schema: Schema, node: EditorNode, id: NodeId): EditorNode =
    def run[N <: EditorNode](kind: NodeType[N]): Option[EditorNode] =
      kind.project(node).map(kind.rekey(_, id))
    schema.descriptorFor(node).flatMap(run(_)).getOrElse(throw unknown(node))

  def withChildren(schema: Schema, node: ElementNode, children: Vector[NodeId]): ElementNode =
    if node.children == children then node
    else
      def run[N <: ElementNode](kind: ElementNodeType[N]): Option[ElementNode] =
        kind.project(node).map(kind.withChildren(_, children))
      schema
        .descriptorFor(node)
        .flatMap {
          case kind: ElementNodeType[?] => run(kind)
          case _                        => None
        }
        .getOrElse(throw unknown(node))

  // The nodes come from a document, which its schema has checked.
  private def unknown(node: EditorNode): EditorContractViolation =
    EditorContractViolation(s"The schema does not know the node `${node.id.value}`.")

/** The numbering definitions nodes name. */
private[sdt] object Numberings:

  /** The definitions of the document's head that these nodes name themselves, in the order in which
    * they first do. A definition only a style names stays with the style.
    */
  def named(document: DocumentRead, nodes: Iterable[EditorNode]): Vector[NumberingDefinitionNode] =
    nodes.iterator
      .flatMap(node => HeadReference.namedBy(node).toVector.sorted)
      .distinct
      .flatMap(document.node)
      .collect { case definition: NumberingDefinitionNode => definition }
      .toVector

  /** All the definitions of the document's head. */
  def sheetNodes(document: DocumentRead): Vector[NumberingDefinitionNode] =
    sheetOf(document).toVector
      .flatMap(_.children)
      .flatMap(document.node)
      .collect { case definition: NumberingDefinitionNode => definition }

  def sheetOf(document: DocumentRead): Option[NumberingSheetNode] =
    document.node(NumberingSheetNode.fixedId).collect { case sheet: NumberingSheetNode => sheet }
