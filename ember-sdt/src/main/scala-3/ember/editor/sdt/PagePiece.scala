package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.{NumberingDefinitionNode, NumberingSheetNode, StyleNode, StyleSheetNode, ThemeNode}

import scala.collection.mutable

/** What a page gives to another one (W4.3 of the add-ins' plan): the blocks of its body with their
  * regions, and what these need in the head, under ids and names the other page has free.
  *
  * What the piece leaves to its rest stands where its rest is, since a page has one rest and it is
  * the other one's. A region nobody wrote in is left out there: it is only a place to write in.
  *
  * @param blocks
  *   the piece's body, in its order
  * @param hidden
  *   the regions the piece hides
  */
final class PagePiece private (
    val blocks: Vector[NodeId],
    hidden: Vector[NodeId],
    styles: Vector[StyleNode],
    numberings: Vector[NumberingDefinitionNode],
    byId: Map[NodeId, EditorNode]
):

  /** The ids of everything the piece brings to the body. */
  def ids: Iterator[NodeId] = byId.keysIterator

  def node(id: NodeId): Option[EditorNode] = byId.get(id)

  /** A block, and everything in it, as [[Operation.Insert]] takes it. */
  def tree(block: NodeId): (EditorNode, Vector[EditorNode]) =
    def below(id: NodeId): Vector[EditorNode] = byId(id) match
      case element: ElementNode =>
        element.children.flatMap(child => byId(child) +: below(child))
      case _ => Vector.empty
    (byId(block), below(block))

  /** What puts the styles and numbering definitions the page does not have, and the hidden regions,
    * into its head. A page without a style sheet shows styles it does not know as plain text, and
    * so does it here.
    */
  def intoHead(page: DocumentRead): Vector[Operation] = page.headId.fold(Vector.empty) { head =>
    val end    = page.childrenOf(head).length
    val styled = page.node(StyleSheetNode.fixedId).toVector.flatMap { sheet =>
      val there = page.childrenOf(sheet.id).length
      styles.zipWithIndex.map((style, n) => Operation.insertLeaf(sheet.id, there + n, style))
    }
    val sheet  = Numberings.sheetOf(page)
    val number =
      if numberings.isEmpty then Vector.empty
      else
        sheet match
          case Some(sheet) =>
            numberings.zipWithIndex.map((definition, index) =>
              Operation.insertLeaf(sheet.id, sheet.children.length + index, definition)
            )
          case None =>
            Vector(Operation.Insert(head, end, NumberingSheetNode.of(numberings), numberings))
    val conceal =
      if hidden.isEmpty then Vector.empty
      else
        val there  = page.contains(HiddenRegionsNode.fixedId)
        val holder = Option.when(!there)(
          Operation.insertLeaf(
            head,
            if sheet.isEmpty then end + number.length else end,
            HiddenRegionsNode.of()
          )
        )
        val before = page.childrenOf(HiddenRegionsNode.fixedId).length
        holder.toVector ++ hidden.zipWithIndex.map { (region, index) =>
          val (node, inside) = tree(region)
          Operation.Insert(HiddenRegionsNode.fixedId, before + index, node, inside)
        }
    styled ++ number ++ conceal
  }

object PagePiece:

  /** The piece as it fits into a page.
    *
    * @param piece
    *   a page as [[Regions.compose]] puts it together, of the same profile
    * @param keys
    *   the names its regions get; the others keep theirs
    */
  def of(piece: Document, page: DocumentRead, keys: Map[RegionKey, RegionKey]): PagePiece =
    val left = piece
      .childrenOf(RegionRestNode.fixedId)
      .filterNot(RegionPlaces.isBlank(piece, _))
    def children(id: NodeId): Vector[NodeId] = piece
      .childrenOf(id)
      .flatMap(child => if child == RegionRestNode.fixedId then left else Vector(child))
    def below(id: NodeId): Vector[NodeId] = id +: children(id).flatMap(below)

    val blocks = children(piece.rootId)
    val hidden = piece.childrenOf(HiddenRegionsNode.fixedId)
    val ids    = (blocks ++ hidden).flatMap(below)
    val names  = NodeNames.kept(ids, mutable.Set.from(page.ids) ++= reserved)
    val nodes  = ids.flatMap(piece.node).map { node =>
      val whole = node match
        case element: ElementNode =>
          NodeNames.withChildren(piece.schema, element, children(element.id))
        case other => other
      NodeNames.renamed(piece.schema, whole, names, names) match
        case region: RegionBlockNode =>
          region.copy(key = keys.getOrElse(region.key, region.key))
        case region: RegionInlineNode =>
          region.copy(key = keys.getOrElse(region.key, region.key))
        case other => other
    }
    // Of one name the page's counts, as where a content comes to its layout.
    val missing = named(piece, ids.flatMap(piece.node)).filterNot(it => page.contains(it.id))
    new PagePiece(
      blocks.map(names),
      hidden.map(names),
      missing.collect { case style: StyleNode => style },
      missing.collect { case definition: NumberingDefinitionNode => definition },
      nodes.iterator.map(node => node.id -> node).toMap
    )

  /** The names regions get on a page they come to: their own where the page has and had none of
    * that name, else with a number behind it. On every device and in every language they are the
    * same, so they are asked for once.
    */
  def names(page: DocumentRead, regions: Vector[RegionKey]): Map[RegionKey, RegionKey] =
    val taken = RegionEditing.keysOf(page).to(mutable.Set)
    regions.distinct.map { key =>
      val base = key.value.replaceFirst("-\\d+$", "")
      val name = Iterator
        .from(2)
        .map(number => s"-$number")
        .map(number => RegionKey(base.take(RegionKey.MaxLength - number.length) + number))
      val free = (Iterator(key) ++ name).find(!taken(_)).get
      taken += free
      key -> free
    }.toMap

  /** A page that is made to be put into others, without what these have themselves: the styles and
    * the numbering definitions it does not name, and its theme. It is the same piece, and a small
    * one.
    */
  def slim(page: Document): Either[OperationError, Document] =
    val used = named(
      page,
      (page.subtreeOf(page.rootId) ++ page.subtreeOf(HiddenRegionsNode.fixedId))
        .flatMap(page.node)
        .toVector
    ).map(_.id).toSet
    page.headId.toVector
      .flatMap(page.subtreeOf)
      .flatMap(page.node)
      .collect {
        case style: StyleNode                    => style.id
        case definition: NumberingDefinitionNode => definition.id
        case theme: ThemeNode                    => theme.id
      }
      .filterNot(used)
      .foldLeft[Either[OperationError, Document]](Right(page))((slimmer, id) =>
        slimmer.flatMap(_.applyOperation(Operation.Remove(id)).map(_.document))
      )

  // The definitions of the head these nodes name, and those that they name in turn.
  private def named(piece: Document, nodes: Vector[EditorNode]): Vector[EditorNode] =
    val found                                  = mutable.LinkedHashMap.empty[NodeId, EditorNode]
    def follow(from: Vector[EditorNode]): Unit =
      val more = from
        .flatMap(node => HeadReference.namedBy(node).toVector.sorted)
        .distinct
        .filterNot(found.contains)
        .flatMap(piece.node)
      if more.nonEmpty then
        more.foreach(node => found += node.id -> node)
        follow(more)
    follow(nodes)
    found.valuesIterator.toVector

  private val reserved =
    Set(NumberingSheetNode.fixedId, ComposedNode.fixedId, HiddenRegionsNode.fixedId)
