package ember.editor.fxaddin

import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.document.ProfileAddition
import ember.editor.fx.*
import ember.editor.fxdocumentcontrol.FxNodeViewAddition
import javafx.geometry.{Insets, Pos}
import javafx.scene.Node
import javafx.scene.control.Label
import javafx.scene.layout.{Border, BorderStroke, BorderStrokeStyle, BorderWidths, CornerRadii, StackPane}

/** How a part looks in the JavaFX editor, for an add-in that has more to show there than its
  * placeholder.
  *
  * @tparam S
  *   the settings of the part
  */
trait FxPartView[S]:

  def part: PartType[S]

  /** The part with these settings, as a node made anew. A part in a line gets the style of the text
    * around it and one as a block the plain style.
    */
  def show(settings: S, style: FxTextStyle, context: FxViewContext): Node

/** The add-ins of an application in the JavaFX editor: what its documents know ([[profile]]) and
  * how its parts look.
  *
  * {{{
  * val addIns = FxAddIns(AddInRegistry(shop, blog))
  *
  * FxDocumentEditorOptions(
  *   profile = new DocumentProfile(additions = Vector(addIns.profile)),
  *   additions = Vector(addIns)
  * )
  * }}}
  *
  * A part is an atom here as everywhere: it is selected, copied, moved and deleted like a picture,
  * and its settings stay as they are. Without a view of its own it is a dashed frame with the
  * part's name and its words, which is also how a part shows that is unknown, switched off or has
  * settings that cannot be read.
  */
final class FxAddIns private (
    val registry: AddInRegistry,
    val filter: AddInFilter,
    byKey: Map[PartKey, FxPartView[?]]
) extends FxNodeViewAddition:

  /** The add-ins in a document profile: their nodes, the commands, their JSON and their words as
    * HTML.
    */
  val profile: ProfileAddition = ProfileAddition(
    "addins",
    AddInExtension.all(registry, _),
    AddInJson.of(registry),
    AddInHtml.of(registry)
  )

  val views: FxViewSupport =
    FxViewSupport(blocks = Seq(new FxPartBlock(this)), inlines = Seq(new FxPartInLine(this)))

  private[fxaddin] def show(payload: PartPayload, style: FxTextStyle, context: FxViewContext) =
    val node = byKey
      .get(payload.key)
      .filter(view => registry.addInOf(payload.key).exists(filter.offers(_, view.part)))
      .flatMap(shownBy(_, payload, style, context))
      .getOrElse(placeholder(payload, style, context))
    if node.getAccessibleText == null then
      node.setAccessibleText(AddInHtml.label(registry, payload))
    node

  private def shownBy[S](
      view: FxPartView[S],
      payload: PartPayload,
      style: FxTextStyle,
      context: FxViewContext
  ): Option[Node] =
    PartReading.settingsOf(view.part, payload).toOption.map(view.show(_, style, context))

  private def placeholder(
      payload: PartPayload,
      style: FxTextStyle,
      context: FxViewContext
  ): Node =
    val label = new Label(AddInHtml.label(registry, payload))
    FxLabels.color(label, context.theme.mutedColor)
    label.setFont(context.theme.font(style))
    label.setBorder(
      new Border(
        new BorderStroke(
          context.theme.mutedColor,
          BorderStrokeStyle.DASHED,
          new CornerRadii(2),
          BorderWidths.DEFAULT
        )
      )
    )
    label.setPadding(new Insets(0, 4, 0, 4))
    label

object FxAddIns:

  /** The add-ins of an application with the views they have for JavaFX. `filter` says which parts
    * it offers now.
    *
    * Two views of one part and a view of a part no add-in has are mistakes of the application and
    * throw.
    */
  def of(
      registry: AddInRegistry,
      views: Iterable[FxPartView[?]] = Vector.empty,
      filter: AddInFilter = AddInFilter.all
  ): FxAddIns =
    val keys     = views.toVector.map(_.part.key)
    val problems =
      keys.diff(keys.distinct).distinct.map(key => s"the part `$key` has two views") ++
        keys.distinct
          .filter(registry.part(_).isEmpty)
          .map(key => s"there is a view of `$key`, which no add-in has")
    if problems.nonEmpty then
      throw EditorContractViolation(
        problems.mkString("The add-ins do not fit together: ", ", ", ".")
      )
    new FxAddIns(registry, filter, views.map(view => view.part.key -> view).toMap)

  def apply(registry: AddInRegistry, views: FxPartView[?]*): FxAddIns = of(registry, views)

/** A part as a block, across its column. */
private final class FxPartBlock(addIns: FxAddIns) extends FxNodeView[PartBlockNode]:

  val nodeType: NodeType[PartBlockNode] = PartBlockNode

  def create(node: PartBlockNode, context: FxViewContext): FxView =
    val pane = new FxPartPane
    pane.setAlignment(Pos.CENTER_LEFT)
    pane.setPadding(new Insets(4, 0, 4, 0))
    show(pane, node, context)
    new FxLeafView(node.id, pane)

  def accepts(view: FxView, node: PartBlockNode): Boolean = paneOf(view).isDefined

  def update(view: FxView, node: PartBlockNode, context: FxViewContext): Unit =
    paneOf(view).filter(_.shown != node.payload).foreach(show(_, node, context))

  private def paneOf(view: FxView): Option[FxPartPane] = view match
    case leaf: FxLeafView =>
      leaf.node match
        case pane: FxPartPane => Some(pane)
        case _                => None
    case _ => None

  private def show(pane: FxPartPane, node: PartBlockNode, context: FxViewContext): Unit =
    pane.getChildren.setAll(addIns.show(node.payload, FxTextStyle.plain, context))
    pane.shown = node.payload

/** The place of a block part; it knows what it shows, so that a change of the block around it does
  * not make the part anew.
  */
private final class FxPartPane extends StackPane:
  var shown: PartPayload | Null = null

/** A part in a line of text. */
private final class FxPartInLine(addIns: FxAddIns) extends FxInlineView[PartInlineNode]:

  val nodeType: NodeType[PartInlineNode] = PartInlineNode

  override def atom(node: PartInlineNode, style: FxTextStyle, context: FxViewContext): FxInline =
    FxInline.Embedded(addIns.show(node.payload, style, context))
