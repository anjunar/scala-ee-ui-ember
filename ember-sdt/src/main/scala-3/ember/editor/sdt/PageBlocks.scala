package ember.editor.sdt

import ember.editor.core.*

/** Which blocks of a page are more than text, for the rules an editor keeps it by.
  *
  * @param alone
  *   the blocks that never share a region with text: what an edit brings on the page of them is a
  *   region of its own. A block that says the same in every language is one, or one that authors
  *   move about as a whole, such as a part of an add-in
  * @param layout
  *   the blocks that arrange regions and so belong to one device, such as a grid: what an edit
  *   brings into a region of them stands between two regions, and what it brings into the rest
  *   stands in front of it, with the regions the author had before it. The break of a section
  *   always is one, and so is a [[DeviceBlock]]
  */
final class PageBlocks(
    val alone: EditorNode => Boolean = _ => false,
    val layout: EditorNode => Boolean = _ => false
):

  private[sdt] def isLayout(node: EditorNode): Boolean = node match
    case opaque: OpaqueElementNode if opaque.isBlock => true
    case other                                       => DeviceBlock.is(other) || layout(other)

  private[sdt] def isAlone(node: EditorNode): Boolean = !isLayout(node) && alone(node)

object PageBlocks:

  /** Every block is text. */
  val none: PageBlocks = new PageBlocks()
