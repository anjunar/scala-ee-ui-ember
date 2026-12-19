package ember.editor.sdt

import ember.editor.core.*
import ember.editor.richtext.ParagraphNode

/** The empty place an editor needs to write in: in a region of blocks one paragraph without a
  * format, in a region of text one run, both without a word. It is not content.
  */
private[sdt] object Blank:

  /** What a region holds, nothing if it is blank. */
  def content(document: DocumentRead, region: RegionNode): Vector[NodeId] =
    without(document, region.kind, region.children)

  def without(document: DocumentRead, kind: RegionKind, tops: Vector[NodeId]): Vector[NodeId] =
    val blank = kind match
      case RegionKind.Inline => silent(document, tops)
      case RegionKind.Block  =>
        tops.flatMap(document.node) match
          case Vector(only: ParagraphNode) => isLine(document, only)
          case _                           => false
    if blank then Vector.empty else tops

  /** Whether this paragraph is an empty line without a format. */
  def isLine(document: DocumentRead, line: ParagraphNode): Boolean =
    line.format.isEmpty && silent(document, line.children)

  private def silent(document: DocumentRead, line: Vector[NodeId]): Boolean =
    line.flatMap(document.node).forall {
      case text: TextNode => text.text.isEmpty && text.marks.isEmpty
      case _              => false
    }

  /** The region with a place to write in, and the nodes this takes. */
  def filled(schema: Schema, region: RegionNode, name: String => NodeId): Vector[EditorNode] =
    val text = TextNode(name(s"blank-text-${region.key.value}"), "")
    region.kind match
      case RegionKind.Inline =>
        Vector(NodeNames.withChildren(schema, region, Vector(text.id)), text)
      case RegionKind.Block =>
        val paragraph = ParagraphNode(name(s"blank-${region.key.value}"), Vector(text.id))
        Vector(NodeNames.withChildren(schema, region, Vector(paragraph.id)), paragraph, text)

  /** The name of a page's first region. */
  def freeKey(taken: Set[RegionKey]): RegionKey =
    (RegionKey("text") +: LazyList.from(2).map(n => RegionKey(s"text-$n"))).find(!taken(_)).get
