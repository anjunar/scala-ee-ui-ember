package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{TextBlocks, ThemeNode}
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
  */
final case class WebLooks(
    first: Option[(NodeId, FormatSet)],
    buttons: Map[NodeId, ButtonLinks],
    boxes: Map[NodeId, NodeId],
    theme: ThemeNode = ThemeNode.none,
    everything: Set[NodeId] = Set.empty
)

/** The nodes of a web page that look different because another one changed
  * ([[Commit.invalidated]]): the bands stand among the root's children, but what the first one says
  * is in the head; a link is a button because its paragraph says so; a paragraph is another element
  * once it holds a text box; and every colour and the width of the page follow the theme.
  * Everything else a page's layout reads is in the node itself or named by the styles' and the
  * tables' own indexes.
  */
object WebIndex extends DerivedIndex[WebLooks]:

  val name: String = "ember.web.looks"

  val initial: WebLooks = WebLooks(None, Map.empty, Map.empty)

  def compute(document: DocumentRead): WebLooks =
    val nodes = document.subtreeOf(document.rootId).toVector
    WebLooks(
      firstOf(document),
      nodes.flatMap(buttonAt(document, _)).toMap,
      nodes.flatMap(boxAt(document, _)).toMap,
      ThemeNode.in(document)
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
    val next = WebLooks(firstOf(document), buttons, boxes, theme, everything)
    if next == previous then previous else next

  def invalidated(before: WebLooks, after: WebLooks): Set[NodeId] =
    if before eq after then Set.empty
    else if before.theme != after.theme && after.everything.nonEmpty then after.everything
    else
      val root    = if before.first == after.first then None else after.first.map(_._1)
      val buttons = (before.buttons.keySet ++ after.buttons.keySet).filter(id =>
        before.buttons.get(id) != after.buttons.get(id)
      )
      val holders = before.boxes.values.toSet
      val now     = after.boxes.values.toSet
      buttons ++ (holders -- now) ++ (now -- holders) ++ root

  private def firstOf(document: DocumentRead): Option[(NodeId, FormatSet)] =
    Some(document.rootId -> FirstSectionNode.of(document).fold(FormatSet.empty)(_.setup))

  private def buttonAt(document: DocumentRead, id: NodeId): Option[(NodeId, ButtonLinks)] =
    document
      .node(id)
      .collect { case node: FormattedNode => node }
      .flatMap(_.format.get(ButtonLinks))
      .map(id -> _)

  private def boxAt(document: DocumentRead, id: NodeId): Option[(NodeId, NodeId)] =
    document
      .node(id)
      .collect { case box: TextBoxNode => box }
      .flatMap(_ => TextBlocks.blockOf(document, id))
      .map(id -> _)
