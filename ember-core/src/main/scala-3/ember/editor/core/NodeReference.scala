package ember.editor.core

/** A node that names other nodes of its document by their ids, as a cross-reference names the
  * heading it shows.
  *
  * Whoever gives the nodes of a document new ids has to change such names with them. The core does
  * not know the node that has one, so the node says which ids it names and how it looks with
  * others. [[HeadReference]] is the counterpart for nodes of the head, whose ids do not change.
  */
trait NodeReference extends EditorNode:

  /** The nodes this one names. A name nobody has names nothing. */
  def namedNodes: Set[NodeId]

  /** The same node with every name it holds given through `rename`. */
  def withNamedNodes(rename: NodeId => NodeId): EditorNode
