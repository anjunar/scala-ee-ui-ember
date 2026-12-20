package ember.editor.sdt

import ember.editor.core.*
import ember.editor.image.ImageNode
import ember.editor.richtext.{Flow, HeadingNode, IsolatingElementNode, ParagraphNode}

/** One region that became part of another: everything of `from` stands at the end of `into`. */
final case class RegionJoin(from: RegionKey, into: RegionKey)

/** What the author of a page did to its regions that concerns more than this page: the other
  * languages have these regions too, and the other devices place them.
  *
  * A page shows one language on one device. Whoever saves it applies the changes to the content of
  * the other languages and to the other layouts, so that a region an author deletes is gone
  * everywhere, and one they join to another is joined everywhere. A region that is new or split off
  * needs nothing: the other layouts show it in their rest, and in the other languages it is missing
  * until it is translated.
  *
  * @param joined
  *   the regions that became part of others, in the order in which they did
  * @param deleted
  *   the regions that are gone with their content
  */
final case class RegionChanges(joined: Vector[RegionJoin], deleted: Vector[RegionKey]):

  def isEmpty: Boolean = joined.isEmpty && deleted.isEmpty

  /** The content of another language after these changes. */
  def inContent(content: Vector[Region]): Vector[Region] =
    val merged = joined.foldLeft(content) { (regions, join) =>
      val from = regions.indexWhere(_.key == join.from)
      val into = regions.indexWhere(_.key == join.into)
      if from < 0 || join.from == join.into then regions
      else if into < 0 then regions.updated(from, regions(from).named(join.into))
      else
        Region.joined(regions(into), regions(from)) match
          case Some(both) => regions.updated(into, both).patch(from, Nil, 1)
          // Blocks and a line do not join: the language keeps both.
          case None => regions
    }
    val left = merged.filterNot(region => deleted.contains(region.key))
    if left == content then content else Regions.normalized(left)

  /** The layout of another device after these changes: without the places of the regions that are
    * gone. What a joined region had there is now where the other one is.
    */
  def inLayout(layout: Document): Document =
    val gone = deleted.toSet ++ joined.map(_.from)
    RegionNode
      .all(layout)
      .filter(region => gone(region.key))
      .foldLeft(layout)((document, region) =>
        RegionPlaces
          .leftBy(document, region.id)
          .flatMap(id => document.applyAll(Vector(Operation.Remove(id))).toOption)
          .fold(document)(_.document)
      )

object RegionChanges:

  val none: RegionChanges = RegionChanges(Vector.empty, Vector.empty)

/** Where a region is on a page or in a layout. */
enum RegionState:

  /** The layout places it. */
  case Placed

  /** The layout says nothing of it: it stands in the rest. */
  case InRest

  /** The layout leaves it out on purpose. */
  case Hidden

/** A region of a page with the places it has there.
  *
  * @param places
  *   the region's nodes, several if it stands more than once
  */
final case class RegionPlaces(
    key: RegionKey,
    kind: RegionKind,
    state: RegionState,
    places: Vector[NodeId]
):

  /** What the region says, as its name for an author: its heading if it begins with one, else its
    * first words, at most `length` characters. Empty for an empty region.
    */
  def words(page: DocumentRead, length: Int = 40): String =
    places.headOption.fold("") { place =>
      val heading = page
        .childrenOf(place)
        .iterator
        .map(block => page.node(block) -> wordsIn(page, block, length))
        .collectFirst { case (node, said) if said.nonEmpty => (node, said) }
        .collect { case (Some(_: HeadingNode), said) => said }
      heading.getOrElse(wordsIn(page, place, length))
    }

  private def wordsIn(page: DocumentRead, within: NodeId, length: Int): String =
    val all = page
      .subtreeOf(within)
      .iterator
      .flatMap(page.node)
      .flatMap {
        case text: TextNode      => text.text.split("\\s+").iterator
        case node: DescribedNode => node.alternativeText.split("\\s+").iterator
        case image: ImageNode    => image.alt.split("\\s+").iterator
        case _                   => Iterator.empty
      }
      .filter(_.nonEmpty)
    val shown = new StringBuilder
    var whole = true
    while whole && all.hasNext do
      val word = all.next()
      if shown.length + word.length + 1 > length && shown.nonEmpty then whole = false
      else
        if shown.nonEmpty then shown.append(' ')
        shown.append(word)
    if whole && shown.length <= length then shown.toString else s"${shown.toString.take(length)}…"

object RegionPlaces:

  /** Every region of a page, in the order of the content: an overview for its author. */
  def of(page: Document): Vector[RegionPlaces] =
    val regions = RegionNode.all(page)
    val byKey   = regions.groupBy(_.key)
    val ordered = Regions.order(page)
    (ordered ++ regions.map(_.key)).distinct.flatMap { key =>
      byKey.get(key).map { places =>
        val states = places.map(stateOf(page, _))
        val state  =
          if states.contains(RegionState.Placed) then RegionState.Placed
          else if states.contains(RegionState.Hidden) then RegionState.Hidden
          else RegionState.InRest
        RegionPlaces(key, places.head.kind, state, places.map(_.id))
      }
    }

  def stateOf(page: DocumentRead, region: RegionNode): RegionState =
    if RegionNode.isHidden(region, page) then RegionState.Hidden
    else if inRest(page, region.id) then RegionState.InRest
    else RegionState.Placed

  /** Whether a block of a page is only a place to write in, where nobody has written yet: an empty
    * region, or an empty line of the layout.
    */
  def isBlank(page: DocumentRead, block: NodeId): Boolean =
    page.node(block).exists {
      case region: RegionNode  => Blank.content(page, region).isEmpty
      case line: ParagraphNode =>
        Blank.isLine(page, line) || line.children
          .flatMap(page.node)
          .match
            case Vector(region: RegionInlineNode) => Blank.content(page, region).isEmpty
            case _                                => false
      case _ => false
    }

  /** The block the caret's region stands in, its parent, and its index after the move; `None` where
    * there is no region, or no neighbour to change places with. The rest is none: it comes last.
    */
  private[sdt] def moved(
      page: DocumentRead,
      selection: Option[Selection],
      move: RegionMove
  ): Option[(NodeId, NodeId, Int)] =
    for
      region <- RegionNode.atCaret(page, selection)
      if stateOf(page, region) == RegionState.Placed
      holder <- holderOf(page, region.id)
      block  <- (region.id +: page.ancestorsOf(region.id)).takeWhile(_ != holder).lastOption
      index  <- page.indexOfChild(block)
      target = if move == RegionMove.Up then index - 1 else index + 1
      neighbour <- page.childrenOf(holder).lift(target)
      if neighbour != RegionRestNode.fixedId
    yield (block, holder, target)

  private[sdt] def inRest(page: DocumentRead, node: NodeId): Boolean =
    page.ancestorsOf(node).contains(RegionRestNode.fixedId)

  /** What goes with a place that goes: the place itself, or the line and whatever else there is
    * around it that would stay behind with nothing in it. `None` if the place is not there.
    */
  private[sdt] def leftBy(document: DocumentRead, place: NodeId): Option[NodeId] =
    Option.when(document.contains(place)) {
      var top    = place
      var parent = document.parentOf(top)
      while parent.exists(id => document.childrenOf(id) == Vector(top) && goesWith(document, id)) do
        top = parent.get
        parent = document.parentOf(top)
      top
    }

  // A cell stays where its content goes, and the body always does.
  private def goesWith(document: DocumentRead, container: NodeId): Boolean =
    document.node(container).exists {
      case _: HiddenRegionsNode    => true
      case _: IsolatingElementNode => false
      case _: HeadNode             => false
      case _                       => container != document.rootId
    }

  /** The element of the page whose blocks an author arranges around `node`: the body, a cell, or
    * the rest. Not a region, and not the text of a note.
    */
  private[sdt] def holderOf(document: DocumentRead, node: NodeId): Option[NodeId] =
    document.ancestorsOf(node).find(isHolder(document, _))

  private[sdt] def isHolder(document: DocumentRead, id: NodeId): Boolean =
    id == document.rootId || document.node(id).exists {
      case _: RegionNode           => false
      case _: IsolatingElementNode =>
        !Flow.isOpaque(document, id) && Flow.storyOf(document, id) == document.rootId
      case _ => false
    }
