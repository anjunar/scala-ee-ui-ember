package ember.editor.core

/** A node that says in words what it stands for.
  *
  * An output that can write such a node writes the node. One that cannot, Markdown or OpenDocument
  * for a node of an add-in, writes these words in its place and reports a loss, so that a reader
  * still learns what was there.
  */
trait DescribedNode extends EditorNode:

  /** The words, in plain text. Empty when there is nothing to say. */
  def alternativeText: String
