package ember.editor.web

import ember.editor.core.*
import ember.editor.sdt.*
import ember.editor.section.*

/** A piece of a page on its way into another one.
  *
  * @param page
  *   a page with the bands of the piece and nothing else, as [[Regions.compose]] puts it together
  * @param keys
  *   the names its regions get ([[PagePiece.names]]); the others keep theirs
  */
final case class WebPiece(page: Document, keys: Map[RegionKey, RegionKey] = Map.empty)

/** Pieces of pages, made to be put into others (W4.3 of the add-ins' plan, 10.4): some bands with
  * their regions. A page has a layout for each device, and a piece has one for each as well: an
  * author puts it into the one ([[WebCommands.InsertPiece]]), and [[into]] puts it at the same
  * place of the others.
  *
  * A piece is bands, so it stands between bands:
  *
  *   - A band that looks as the one with the rest does is the page's plain text. It is divided
  *     where the piece comes, and what is behind it goes on as it was.
  *   - Any other band has been arranged as one thing. It stays whole, and the piece comes after it.
  *   - Where the place is in the rest, all that stands there before it is arranged from now on, on
  *     this device: it goes in front of the piece.
  */
object WebPieces:

  /** The page with the piece behind the last of these regions that it shows, or at its beginning
    * where it shows none of them.
    */
  def into(
      page: Document,
      piece: WebPiece,
      behind: Vector[RegionKey]
  ): Either[OperationError, Document] =
    val shown = RegionNode.all(page).filterNot(RegionPlaces.stateOf(page, _) == RegionState.Hidden)
    val at    = behind.reverseIterator
      .flatMap(key => shown.find(_.key == key))
      .nextOption()
      .fold[PiecePlace](PiecePlace.Beginning)(region => PiecePlace.Behind(region.id))
    val draft = new PageDraft.Copy(page)
    PieceEditing.put(draft, piece, at): Unit
    draft.result

  /** The bands a selection touches, as a piece: the page without its others, with their regions in
    * the places they have, and none in the rest. Of the page's styles it has those it names.
    */
  def bandsAt(page: Document, selection: Option[Selection]): Either[OperationError, Document] =
    val touched = Sections.touchedBy(page, selection).map(_.index).toSet
    val keys    = Sections
      .of(page)
      .filter(band => touched(band.index))
      .flatMap(_.blocks)
      .flatMap(PieceEditing.regionsIn(page, _))
    PieceEditing.only(page, touched, keys.toSet)

  /** What another layout makes of these regions, as a piece: the bands that show one of them,
    * without the blocks that show only others.
    */
  def bandsOf(page: Document, keys: Set[RegionKey]): Either[OperationError, Document] =
    val showing = Sections
      .of(page)
      .filter(_.blocks.exists(PieceEditing.regionsIn(page, _).exists(keys)))
      .map(_.index)
    PieceEditing.only(page, showing.toSet, keys)

/** Where a piece goes. */
private enum PiecePlace:
  case Beginning, End

  /** Behind the block of the body this node stands in. */
  case Behind(node: NodeId)

  /** At the place of an empty line, or in front of it. */
  case At(node: NodeId)

/** A page on its way to another state: in a transaction of an editor, or by itself. */
private trait PageDraft:
  def document: Document
  def apply(operation: Operation): Unit

private object PageDraft:

  final class Copy(start: Document) extends PageDraft:
    private var reached: Either[OperationError, Document] = Right(start)

    def document: Document = reached.getOrElse(start)

    def result: Either[OperationError, Document] = reached

    def apply(operation: Operation): Unit =
      reached = reached.flatMap(_.applyOperation(operation).map(_.document))

  /** An operation that fails fails the transaction. */
  final class Edited(scope: TransformScope) extends PageDraft:
    def document: Document                = scope.document
    def apply(operation: Operation): Unit = scope.apply(operation): Unit

private object PieceEditing:

  def insert(scope: TransformScope, piece: WebPiece): CommandResult =
    val document = scope.document
    val caret    = scope.selection.flatMap {
      case range: RangeSelection => Some(range.focus.owner)
      case nodes: NodeSelection  => nodes.nodes.headOption
      case _                     => None
    }
    val at = caret.flatMap(blockOf(document, _)).fold(PiecePlace.End) { block =>
      if RegionPlaces.isBlank(document, block) then PiecePlace.At(block)
      else PiecePlace.Behind(block)
    }
    val added = put(new PageDraft.Edited(scope), piece, at)
    if added.isEmpty then CommandResult.Pass
    else
      added.iterator
        .flatMap(WebEditing.caretIn(scope.document, _))
        .nextOption()
        .foreach(point => scope.select(RangeSelection.caret(point)): Unit)
      CommandResult.Handled

  /** Puts the piece into the page and says which blocks it brought. */
  def put(draft: PageDraft, piece: WebPiece, at: PiecePlace): Vector[NodeId] =
    val own   = PagePiece.of(piece.page, draft.document, piece.keys)
    val bands = bandsOf(own, lookOfFirst(piece.page))
    if bands.nonEmpty then
      own.intoHead(draft.document).foreach(draft(_))
      place(draft, own, bands, indexFor(draft, at))
    bands.flatMap(_.blocks)

  // ---------------------------------------------------------------------------------------------
  // Where
  // ---------------------------------------------------------------------------------------------

  private val rest = RegionRestNode.fixedId

  /** The block of the body a node stands in, or that of the rest: what has its place by itself. */
  private def blockOf(document: DocumentRead, node: NodeId): Option[NodeId] =
    val path = node +: document.ancestorsOf(node)
    if !path.contains(document.rootId) then None
    else
      val top = path.takeWhile(_ != document.rootId).lastOption
      if top.contains(rest) then path.takeWhile(_ != rest).lastOption.orElse(top) else top

  /** The index among the body's blocks the piece gets, with what comes before it out of the rest.
    */
  private def indexFor(draft: PageDraft, at: PiecePlace): Int =
    val document = draft.document
    val root     = document.rootId
    at match
      case PiecePlace.Beginning    => 0
      case PiecePlace.End          => document.childrenOf(root).length
      case PiecePlace.At(node)     => indexAt(draft, node, behind = false)
      case PiecePlace.Behind(node) => indexAt(draft, node, behind = true)

  private def indexAt(draft: PageDraft, node: NodeId, behind: Boolean): Int =
    val document = draft.document
    val root     = document.rootId
    val step     = if behind then 1 else 0
    blockOf(document, node) match
      case None => document.childrenOf(root).length
      case Some(block) if document.parentOf(block).contains(rest) =>
        val children = document.childrenOf(rest)
        children
          .take(children.indexOf(block) + step)
          .foreach(child =>
            draft(Operation.Move(child, root, draft.document.childrenOf(root).indexOf(rest)))
          )
        draft.document.childrenOf(root).indexOf(rest)
      case Some(block) =>
        val children = document.childrenOf(root)
        val index    = children.indexOf(block)
        if isPlain(document, index) then index + step
        else
          children.indexWhere(isMarker(document, _), index) match
            case -1  => children.length
            case end => end

  private def isMarker(document: DocumentRead, id: NodeId): Boolean =
    document.node(id).exists(_.isInstanceOf[SectionNode])

  /** Whether the band of this block looks as the one with the rest does. */
  private def isPlain(document: DocumentRead, index: Int): Boolean =
    val root = document.rootId
    (rest +: document.ancestorsOf(rest))
      .takeWhile(_ != root)
      .lastOption
      .map(document.childrenOf(root).indexOf(_))
      .exists(text => lookAt(document, text) == lookAt(document, index))

  // ---------------------------------------------------------------------------------------------
  // Bands
  // ---------------------------------------------------------------------------------------------

  private final case class Band(look: FormatSet, blocks: Vector[NodeId])

  /** What a band says of itself. */
  private def lookOf(setup: FormatSet): FormatSet =
    WebEditing.ownOf(setup) - SectionBreak.propertyId

  private def lookOfFirst(document: DocumentRead): FormatSet =
    FirstSectionNode.of(document).fold(FormatSet.empty)(first => lookOf(first.setup))

  /** What the band of the block at this index says. */
  private def lookAt(document: DocumentRead, index: Int): FormatSet =
    document
      .childrenOf(document.rootId)
      .take(index + 1)
      .reverseIterator
      .flatMap(document.node)
      .collectFirst { case marker: SectionNode => lookOf(marker.setup) }
      .getOrElse(lookOfFirst(document))

  /** The bands of a piece, without those that have nothing in them. */
  private def bandsOf(piece: PagePiece, first: FormatSet): Vector[Band] =
    piece.blocks
      .foldLeft(Vector(Band(first, Vector.empty))) { (bands, block) =>
        piece.node(block) match
          case Some(marker: SectionNode) => bands :+ Band(lookOf(marker.setup), Vector.empty)
          case _                         =>
            bands.init :+ bands.last.copy(blocks = bands.last.blocks :+ block)
      }
      .filter(_.blocks.nonEmpty)

  private def place(draft: PageDraft, piece: PagePiece, bands: Vector[Band], index: Int): Unit =
    val document = draft.document
    val root     = document.rootId
    val children = document.childrenOf(root)
    // In front of everything in a band is behind the band before it.
    val start  = if index > 0 && isMarker(document, children(index - 1)) then index - 1 else index
    val goesOn = children.lift(start).exists(!isMarker(document, _))
    val own    = lookAt(document, start)
    val taken  = scala.collection.mutable.Set.from(document.ids ++ piece.ids)
    var at     = start

    def marker(look: FormatSet): Unit =
      val id    = Iterator.from(1).map(n => NodeId(s"band-$n")).find(taken.add).get
      val setup = look + SectionBreak(SectionStart.Continuous)
      draft(Operation.insertLeaf(root, at, SectionNode(id, setup)))
      at += 1

    bands.zipWithIndex.foreach { (band, n) =>
      // The page's first band has no marker: what it says is in the head.
      if n > 0 || start > 0 then marker(band.look)
      band.blocks.foreach { block =>
        val (node, inside) = piece.tree(block)
        draft(Operation.Insert(root, at, node, inside))
        at += 1
      }
    }
    if goesOn then marker(own)
    if start == 0 then sayFirst(draft, bands.head.look)

  /** What the first band says; what the first section says for the whole document stays. */
  private def sayFirst(draft: PageDraft, look: FormatSet): Unit =
    val document = draft.document
    val first    = FirstSectionNode.of(document)
    val setup    = first.toVector
      .flatMap(_.setup.properties)
      .filter(property => WebEditing.wholeDocument(property.propertyId))
      .foldLeft(look)(_ + _)
    (first, document.headId) match
      case (Some(first), _) =>
        draft(Operation.Replace(first.id, first.copy(setup = setup)))
      case (None, Some(head)) if setup.nonEmpty =>
        val end = document.childrenOf(head).length
        draft(
          Operation.insertLeaf(head, end, FirstSectionNode(FirstSectionNode.fixedId, setup))
        )
      case _ => ()

  // ---------------------------------------------------------------------------------------------
  // Taking a piece
  // ---------------------------------------------------------------------------------------------

  def regionsIn(document: DocumentRead, block: NodeId): Vector[RegionKey] = document
    .subtreeOf(block)
    .flatMap(document.node)
    .collect { case region: RegionNode => region.key }
    .toVector

  /** The page with these bands and these regions only, and an empty rest at its end. */
  def only(
      page: Document,
      bands: Set[Int],
      keys: Set[RegionKey]
  ): Either[OperationError, Document] =
    val draft  = new PageDraft.Copy(page)
    val kept   = Sections.of(page).filter(band => bands(band.index))
    val blocks = kept.flatMap(_.blocks)
    val root   = page.rootId
    val look   = kept.headOption
      .flatMap(_.blocks.headOption)
      .map(block => lookAt(page, page.childrenOf(root).indexOf(block)))
    val stranger = blocks.filter { block =>
      val regions = regionsIn(page, block)
      block != rest && regions.nonEmpty && !regions.exists(keys)
    }.toSet

    // What the bands have in the rest is arranged in the piece.
    if blocks.contains(rest) then
      page
        .childrenOf(rest)
        .filter(child => !RegionPlaces.isBlank(page, child) && regionsIn(page, child).exists(keys))
        .foreach(child =>
          draft(Operation.Move(child, root, draft.document.childrenOf(root).indexOf(rest)))
        )
    val stays = blocks.filterNot(stranger).toSet ++
      kept.drop(1).flatMap(_.node) ++
      page.childrenOf(rest).filter(child => draft.document.parentOf(child).contains(root)) - rest
    draft.document
      .childrenOf(root)
      .filterNot(stays)
      .foreach(block => draft(Operation.Remove(block)))
    sayFirst(draft, look.getOrElse(FormatSet.empty))

    // Regions that stand beside those of the piece, and those the page hides.
    val others = RegionNode.all(draft.document).map(_.key).filterNot(keys).distinct
    val left   = RegionChanges(Vector.empty, others).inLayout(draft.document)
    draft.result
      .flatMap { _ =>
        if left.contains(rest) then Right(left)
        else
          left
            .applyOperation(
              Operation.insertLeaf(root, left.childrenOf(root).length, RegionRestNode.empty)
            )
            .map(_.document)
      }
      .flatMap(PagePiece.slim)
