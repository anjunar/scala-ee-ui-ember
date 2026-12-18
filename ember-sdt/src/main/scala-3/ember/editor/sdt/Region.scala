package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.richtext.ParagraphNode

import scala.collection.mutable

/** The content of one region, in one language: a document of its own.
  *
  * The document of a region of blocks has these blocks under its root, that of a region of text has
  * one paragraph with the line. The document brings the numbering definitions its content names
  * directly, so that a list is the same in both layouts; everything else of a head, styles above
  * all, is the layout's.
  *
  * [[Region.of]] gives every content the same frame: the root is `root`, the head `head`, and the
  * paragraph of a line `line` and without a format. One empty paragraph without a format is no
  * content: an editor needs it to have a place for the caret.
  */
final case class Region private (key: RegionKey, kind: RegionKind, content: Document):

  /** Whether the region shows nothing: no block, or no text in its line. */
  def isEmpty: Boolean = tops.isEmpty

  /** The nodes the region has in a page: its blocks, or what stands in its line. */
  private[sdt] def tops: Vector[NodeId] = kind match
    case RegionKind.Block  => content.childrenOf(content.rootId)
    case RegionKind.Inline => content.childrenOf(Region.LineId)

  /** Everything the region has in a page. */
  private[sdt] def nodes: Vector[EditorNode] =
    tops.flatMap(content.subtreeOf).flatMap(content.node)

  private[sdt] def named(name: RegionKey): Region = new Region(name, kind, content)

object Region:

  /** The root of every region's content. */
  val RootId: NodeId = NodeId("root")

  /** The head of a content that brings numbering definitions. */
  val HeadId: NodeId = NodeId("head")

  /** The paragraph of a region of text. */
  val LineId: NodeId = NodeId("line")

  private[sdt] val reserved: Set[NodeId] = Set(RootId, HeadId, LineId, NumberingSheetNode.fixedId)

  /** The region with the body of this document as its content. A region of text takes an empty body
    * or one paragraph, whose format is the layout's to give.
    */
  def of(key: RegionKey, kind: RegionKind, content: Document): Either[SdtError, Region] =
    val blocks = content.childrenOf(content.rootId)
    val tops   = kind match
      case RegionKind.Block  => Right(Blank.without(content, kind, blocks))
      case RegionKind.Inline =>
        blocks.flatMap(content.node) match
          case Vector()                    => Right(Vector.empty)
          case Vector(line: ParagraphNode) => Right(Blank.without(content, kind, line.children))
          case _                           => Left(SdtError.NotOneLine(key))
    tops.flatMap { ids =>
      val names = NodeNames.kept(ids.flatMap(content.subtreeOf), mutable.Set.from(reserved))
      of(key, kind, content, ids, names, names)
    }

  /** One region with the content of both, the second one's behind the first one's. Regions of text
    * do not join.
    */
  private[sdt] def joined(first: Region, second: Region): Option[Region] =
    Option.when(first.kind == RegionKind.Block && second.kind == RegionKind.Block) {
      val schema   = first.content.schema
      val nodes    = second.nodes
      val names    = NodeNames.kept(nodes.map(_.id), reserved.to(mutable.Set) ++= first.content.ids)
      val moved    = nodes.map(NodeNames.renamed(schema, _, names, names))
      val own      = Numberings.sheetNodes(first.content)
      val brought  = Numberings.sheetNodes(second.content).filterNot(d => own.exists(_.id == d.id))
      val tops     = first.tops ++ second.tops.map(names)
      val document = body(schema, RegionKind.Block, tops, first.nodes ++ moved, own ++ brought)
      new Region(first.key, RegionKind.Block, unsafe(first.key, document))
    }

  /** An empty region. */
  def empty(key: RegionKey, kind: RegionKind, schema: Schema): Region =
    Region(key, kind, unsafe(key, body(schema, kind, Vector.empty, Vector.empty, Vector.empty)))

  /** The region with these nodes of a document, under new names.
    *
    * @param names
    *   the new ids of the nodes themselves
    * @param references
    *   the new ids of everything the nodes may name
    */
  private[sdt] def of(
      key: RegionKey,
      kind: RegionKind,
      source: Document,
      tops: Vector[NodeId],
      names: Map[NodeId, NodeId],
      references: Map[NodeId, NodeId]
  ): Either[SdtError, Region] =
    val nodes = tops.flatMap(source.subtreeOf).flatMap(source.node)
    nodes.collectFirst { case region @ (_: RegionNode | _: RegionRestNode) => region.id } match
      case Some(region) => Left(SdtError.RegionInRegion(key, region))
      case None         =>
        body(
          source.schema,
          kind,
          tops.map(names),
          nodes.map(NodeNames.renamed(source.schema, _, names, references)),
          Numberings.named(source, nodes)
        ).left.map(SdtError.Invalid(_)).map(new Region(key, kind, _))

  private def body(
      schema: Schema,
      kind: RegionKind,
      tops: Vector[NodeId],
      nodes: Vector[EditorNode],
      numberings: Vector[NumberingDefinitionNode]
  ): Either[Vector[Violation], Document] =
    val frame = kind match
      case RegionKind.Block  => Vector(RootNode(RootId, tops))
      case RegionKind.Inline =>
        Vector(RootNode(RootId, Vector(LineId)), ParagraphNode(LineId, tops))
    val head =
      if numberings.isEmpty then Vector.empty
      else
        Vector(
          HeadNode(HeadId, Vector(NumberingSheetNode.fixedId)),
          NumberingSheetNode.of(numberings)
        ) ++ numberings
    Document.build(
      schema,
      RootId,
      frame ++ nodes ++ head,
      Option.when(numberings.nonEmpty)(HeadId)
    )

  private def unsafe(
      key: RegionKey,
      document: Either[Vector[Violation], Document]
  ): Document =
    document.fold(
      violations =>
        throw EditorContractViolation(
          s"The region `${key.value}`: ${violations.map(_.render).mkString("; ")}"
        ),
      identity
    )
