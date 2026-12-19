package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{TextBlocks, ThemeNode}
import ember.editor.link.LinkNode
import ember.editor.section.{FirstSectionNode, TextBoxNode}

/** What the look of a node takes from another node: see [[WebIndex]].
  *
  * @param first
  *   the root, which shows the bands, with what the first one says
  * @param buttons
  *   the blocks whose links are buttons
  * @param boxes
  *   the text boxes, each with the block it is anchored in
  * @param theme
  *   what the theme says, which any node may show
  * @param everything
  *   the nodes there were when the theme last changed
  * @param links
  *   the blocks with several links, which may be buttons of two looks by their order
  * @param bands
  *   the blocks that stand in a band with colours of its own, each with the band's style
  * @param moved
  *   the blocks that last came into such a band or out of one, with what they hold
  */
final case class WebLooks(
    first: Option[(NodeId, FormatSet)],
    buttons: Map[NodeId, ButtonLinks],
    boxes: Map[NodeId, NodeId],
    theme: ThemeNode = ThemeNode.none,
    everything: Set[NodeId] = Set.empty,
    links: Map[NodeId, Vector[NodeId]] = Map.empty,
    bands: Map[NodeId, String] = Map.empty,
    moved: Set[NodeId] = Set.empty
)

/** The nodes of a web page that look different because another one changed
  * ([[Commit.invalidated]]): the bands stand among the root's children, but what the first one says
  * is in the head; a link is a button because its paragraph says so, and looks as the first or as a
  * later one; a paragraph is another element once it holds a text box; every colour and the width
  * of the page follow the theme, and within a band with colours of its own those of the band.
  * Everything else a page's layout reads is in the node itself or named by the styles' and the
  * tables' own indexes.
  */
object WebIndex extends DerivedIndex[WebLooks]:

  val name: String = "ember.web.looks"

  val initial: WebLooks = WebLooks(None, Map.empty, Map.empty)

  def compute(document: DocumentRead): WebLooks =
    val nodes = document.subtreeOf(document.rootId).toVector
    val theme = ThemeNode.in(document)
    WebLooks(
      firstOf(document),
      nodes.flatMap(buttonAt(document, _)).toMap,
      nodes.flatMap(boxAt(document, _)).toMap,
      theme,
      links = nodes.flatMap(linksAt(document, _)).toMap,
      bands = bandsOf(document, theme)
    )

  override def update(previous: WebLooks, document: DocumentRead, changes: ChangeSet): WebLooks =
    val changed = changes.changedNodes
    val buttons = (previous.buttons -- changed) ++ changed.iterator.flatMap(buttonAt(document, _))
    // A box changes its block also when an inline element around it moves; there are few of them.
    val boxes      = (previous.boxes.keySet ++ changed).iterator.flatMap(boxAt(document, _)).toMap
    val theme      = ThemeNode.in(document)
    val everything =
      if theme == previous.theme then previous.everything
      else document.subtreeOf(document.rootId).toSet
    val links = (previous.links -- changed) ++ changed.iterator.flatMap(linksAt(document, _))
    val bands = bandsOf(document, theme)
    val moved =
      if bands == previous.bands then previous.moved
      else
        differing(previous.bands, bands).iterator
          .filter(document.contains)
          .flatMap(document.subtreeOf)
          .toSet
    val next =
      WebLooks(firstOf(document), buttons, boxes, theme, everything, links, bands, moved)
    if next == previous then previous else next

  def invalidated(before: WebLooks, after: WebLooks): Set[NodeId] =
    if before eq after then Set.empty
    else if before.theme != after.theme && after.everything.nonEmpty then after.everything
    else
      val root    = if before.first == after.first then None else after.first.map(_._1)
      val buttons = differing(before.buttons, after.buttons)
      val links   = differing(before.links, after.links)
      val holders = before.boxes.values.toSet
      val now     = after.boxes.values.toSet
      val bands   = if before.bands == after.bands then Set.empty[NodeId] else after.moved
      buttons ++ links ++ (holders -- now) ++ (now -- holders) ++ bands ++ root

  private def differing[A](one: Map[NodeId, A], other: Map[NodeId, A]): Set[NodeId] =
    if one eq other then Set.empty
    else (one.keySet ++ other.keySet).filter(id => one.get(id) != other.get(id))

  private def firstOf(document: DocumentRead): Option[(NodeId, FormatSet)] =
    Some(document.rootId -> FirstSectionNode.of(document).fold(FormatSet.empty)(_.setup))

  private def buttonAt(document: DocumentRead, id: NodeId): Option[(NodeId, ButtonLinks)] =
    document
      .node(id)
      .collect { case node: FormattedNode => node }
      .flatMap(_.format.get(ButtonLinks))
      .map(id -> _)

  // A single link is the first one, whatever happens to it.
  private def linksAt(document: DocumentRead, id: NodeId): Option[(NodeId, Vector[NodeId])] =
    document.node(id).filter(TextBlocks.isTextBlock).flatMap { _ =>
      val links = linksIn(document, id)
      Option.when(links.length > 1)(id -> links)
    }

  private def bandsOf(document: DocumentRead, theme: ThemeNode): Map[NodeId, String] =
    BandDress.coloured(document, theme).map((id, style) => id -> style.id)

  /** The links of a block in their order. */
  private[web] def linksIn(document: DocumentRead, block: NodeId): Vector[NodeId] =
    document
      .childrenOf(block)
      .filter(id => document.node(id).exists(_.isInstanceOf[LinkNode]))

  private def boxAt(document: DocumentRead, id: NodeId): Option[(NodeId, NodeId)] =
    document
      .node(id)
      .collect { case box: TextBoxNode => box }
      .flatMap(_ => TextBlocks.blockOf(document, id))
      .map(id -> _)
