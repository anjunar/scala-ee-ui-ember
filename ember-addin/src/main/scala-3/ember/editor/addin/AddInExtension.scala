package ember.editor.addin

import ember.editor.core.*
import ember.editor.richtext.{Flow, HeadingNode, ParagraphNode}

/** Other settings for a part that is there. */
final case class PartChange(node: NodeId, payload: PartPayload)

object PartChange:

  /** The part `node` with these settings. */
  def of[S](node: NodeId, part: PartType[S], settings: S): PartChange =
    PartChange(node, PartPayload.of(part, settings))

/** The commands of add-ins. */
object AddInCommands:

  /** Puts a part where the caret is and leaves the caret behind it; a block part stands before or
    * after the caret's block and is selected then. `PartPayload.of(part)` is a part as it starts.
    * Passes for a part this application does not know, as it cannot say where one stands.
    */
  val InsertPart: EditorCommand[PartPayload] = EditorCommand.of[PartPayload]("addin.insert-part")

  /** Gives a part other settings, as one step of the history. Passes where the node is no part of
    * that key.
    */
  val ChangePart: EditorCommand[PartChange] = EditorCommand.of[PartChange]("addin.change-part")

private[addin] object PartEditing:

  def insert(
      scope: TransformScope,
      generator: NodeIdGenerator,
      registry: AddInRegistry,
      payload: PartPayload
  ): CommandResult =
    registry.part(payload.key).map(_.placement) match
      case None                   => CommandResult.Pass
      case Some(Placement.Block)  => insertBlock(scope, generator, written(registry, payload))
      case Some(Placement.Inline) => insertInline(scope, generator, written(registry, payload))

  def change(scope: TransformScope, registry: AddInRegistry, change: PartChange): CommandResult =
    scope.document.node(change.node) match
      case Some(part: PartNode) if part.payload.key == change.payload.key =>
        val payload = written(registry, change.payload)
        if payload == part.payload then CommandResult.Handled
        else handled(scope.replace(part.id, part.withPayload(payload)))
      case _ => CommandResult.Pass

  /** The payload as the part writes it today: its version, its JSON and its words. What the part
    * cannot read stays as it is, for the commit rule to refuse.
    */
  private def written(registry: AddInRegistry, payload: PartPayload): PartPayload =
    registry.read(payload) match
      case PartReading.Known(part, settings) => PartPayload.of(part, settings)
      case _                                 => payload

  private def handled(result: Either[UpdateError, Unit]): CommandResult =
    result: Unit
    CommandResult.Handled

  // -------------------------------------------------------------------------------------------
  // Among blocks
  // -------------------------------------------------------------------------------------------

  private def insertBlock(
      scope: TransformScope,
      generator: NodeIdGenerator,
      payload: PartPayload
  ): CommandResult =
    blockPlace(scope.document, scope.selection) match
      case None                  => CommandResult.Pass
      case Some((parent, index)) =>
        val part = generator.nextFor(scope.document)
        handled(
          for
            _ <- scope.insert(parent, index, PartBlockNode(part, payload))
            _ <- lineAfter(scope, generator, parent, part)
            _ <- scope.select(NodeSelection(Set(part)))
          yield ()
        )

  /** A part must not be the last thing among its siblings: there would be no line after it to put a
    * caret on.
    */
  private def lineAfter(
      scope: TransformScope,
      generator: NodeIdGenerator,
      parent: NodeId,
      part: NodeId
  ): Either[UpdateError, Unit] =
    val siblings = scope.document.childrenOf(parent)
    if !siblings.lastOption.contains(part) then Right(())
    else
      val ids = generator.nextBatch(2, scope.document.contains)
      scope.insert(
        parent,
        siblings.length,
        ParagraphNode(ids(0), Vector(ids(1))),
        Vector(TextNode(ids(1), ""))
      )

  /** Where a block goes: before the caret's block when the caret is at its start, else after it;
    * after a selected block; between the blocks the caret stands between; at the end of the body
    * when nothing is selected.
    */
  private def blockPlace(
      document: DocumentRead,
      selection: Option[Selection]
  ): Option[(NodeId, Int)] = selection match
    case None => Some(document.rootId -> document.childrenOf(document.rootId).length)
    case Some(range: RangeSelection) => aroundPoint(document, endOf(document, range))
    case Some(nodes: NodeSelection)  =>
      nodes.normalized(document).nodes.toVector match
        case Vector(node) =>
          val block = blockOf(document, node)
          placeOf(document, block).map((parent, index) => (parent, index + 1))
        case _ => None
    case _ => None

  private def endOf(document: DocumentRead, range: RangeSelection): Point =
    if range.isCollapsed then range.focus else range.ordered(document)._2

  private def aroundPoint(document: DocumentRead, point: Point): Option[(NodeId, Int)] =
    point match
      case Point.Children(parent, index, _) if holdsBlocks(document, parent) =>
        Some(parent -> math.min(math.max(index, 0), document.childrenOf(parent).length))
      case _ =>
        val block = blockOf(document, point.owner)
        placeOf(document, block).map((parent, index) =>
          (parent, if atStart(document, block, point) then index else index + 1)
        )

  private def placeOf(document: DocumentRead, node: NodeId): Option[(NodeId, Int)] =
    document.parentOf(node).zip(document.indexOfChild(node))

  /** Whether a block can go among the children of this element: a root, a cell, a list item, not a
    * line of text.
    */
  private def holdsBlocks(document: DocumentRead, id: NodeId): Boolean =
    document.node(id).exists {
      case _: ParagraphNode | _: HeadingNode | _: InlineElementNode => false
      case element: ElementNode                                     =>
        !element.children.flatMap(document.node).exists(_.isInstanceOf[TextNode])
      case _ => false
    }

  /** The block around a node, or the node itself: the first one up whose parent holds blocks. */
  private def blockOf(document: DocumentRead, node: NodeId): NodeId =
    (Iterator.single(node) ++ document.ancestorsOf(node).iterator)
      .find(id => document.parentOf(id).exists(holdsBlocks(document, _)))
      .getOrElse(node)

  /** Whether a point stands before everything in its block. A block without text counts, so that a
    * part takes its place and the empty line stays behind it.
    */
  private def atStart(document: DocumentRead, block: NodeId, point: Point): Boolean =
    val content = Flow
      .nodes(document, block)
      .filter(id =>
        id != block && (Flow.isUnit(document, id) || document.node(id).exists {
          case text: TextNode => text.text.nonEmpty
          case _              => false
        })
      )
      .toVector
    content.isEmpty || (point match
      case Point.Text(run, 0, _) =>
        content.headOption.contains(run) || !document.node(run).exists {
          case text: TextNode => text.text.nonEmpty
          case _              => false
        } && document.childrenOf(block).headOption.contains(run)
      case Point.Children(parent, 0, _) => parent == block
      case _                            => false)

  // -------------------------------------------------------------------------------------------
  // In a line of text
  // -------------------------------------------------------------------------------------------

  private def insertInline(
      scope: TransformScope,
      generator: NodeIdGenerator,
      payload: PartPayload
  ): CommandResult =
    val document = scope.document
    val point    = scope.selection match
      case Some(range: RangeSelection) => Some(endOf(document, range))
      case Some(nodes: NodeSelection)  =>
        Option
          .when(nodes.nodes.size == 1)(nodes.nodes.head)
          .flatMap(placeOf(document, _))
          .map((parent, index) => Point.childrenBefore(parent, index + 1))
      case _ => None

    point match
      case Some(Point.Children(parent, index, _)) if holdsText(document, parent) =>
        val at = math.min(math.max(index, 0), document.childrenOf(parent).length)
        putInLine(scope, generator, payload, parent, at, marksAround(document, parent, at))
      case Some(Point.Text(run, offset, _)) =>
        val found =
          for
            text            <- document.node(run).collect { case text: TextNode => text }
            (parent, index) <- placeOf(document, run)
            if holdsText(document, parent)
          yield (text, parent, index)
        found match
          case None                        => CommandResult.Pass
          case Some((text, parent, index)) =>
            val split =
              if offset > 0 && offset < text.text.length then
                scope.splitText(run, offset, generator.nextFor(document))
              else Right(())
            if split.isLeft then CommandResult.Handled
            else
              val at = if offset == 0 && text.text.nonEmpty then index else index + 1
              putInLine(scope, generator, payload, parent, at, text.marks)
      case _ => CommandResult.Pass

  private def putInLine(
      scope: TransformScope,
      generator: NodeIdGenerator,
      payload: PartPayload,
      parent: NodeId,
      at: Int,
      marks: MarkSet
  ): CommandResult =
    val part = generator.nextFor(scope.document)
    handled(
      scope
        .insert(parent, at, PartInlineNode(part, payload, marks))
        .flatMap(_ => scope.select(RangeSelection.caret(Point.childrenBefore(parent, at + 1))))
    )

  private def holdsText(document: DocumentRead, id: NodeId): Boolean =
    document.node(id).exists {
      case _: ParagraphNode | _: HeadingNode | _: InlineElementNode => true
      case _                                                        => false
    }

  private def marksAround(document: DocumentRead, parent: NodeId, index: Int): MarkSet =
    val children = document.childrenOf(parent)
    (children.lift(index - 1).iterator ++ children.lift(index).iterator)
      .flatMap(document.node)
      .collectFirst { case text: TextNode => text.marks }
      .getOrElse(MarkSet.empty)

/** The parts of add-ins as an extension of a profile: their nodes, the commands of
  * [[AddInCommands]] and the rule that keeps their settings readable.
  *
  * A commit that writes settings the part itself cannot read is refused. The rule looks at what a
  * commit writes and nothing else: a document that came with such settings loads, shows a
  * placeholder in their place and is edited around them, and undo brings back what was there.
  */
final class AddInExtension private (registry: AddInRegistry, generator: NodeIdGenerator)
    extends Extension:

  val id: ExtensionId = AddInExtension.id

  override val dependsOn: Vector[ExtensionId] = Vector(ExtensionId("ember.rich-text"))

  private val readableSettings: PreCommitRule = PreCommitRule("addin.readable-settings") {
    candidate =>
      val changes = candidate.changes
      if changes.documentReplaced || candidate.meta.origin == Origin.History then None
      else
        (changes.created.iterator ++ changes.updated.iterator)
          .flatMap(id => candidate.document.node(id))
          .collect { case part: PartNode => part }
          .filterNot(part =>
            candidate.previous.document.node(part.id).exists {
              case before: PartNode => before.payload == part.payload
              case _                => false
            }
          )
          .map(part => registry.read(part.payload))
          .collectFirst { case PartReading.Invalid(_, error) => error }
  }

  override def contribute: ExtensionContributions =
    ExtensionContributions(
      nodeTypes = Vector(PartBlockNode, PartInlineNode),
      preCommitRules = Vector(readableSettings),
      commands = Vector(
        CommandRegistration(AddInCommands.InsertPart)((scope, payload) =>
          PartEditing.insert(scope, generator, registry, payload)
        ),
        CommandRegistration(AddInCommands.ChangePart)((scope, change) =>
          PartEditing.change(scope, registry, change)
        )
      )
    )

object AddInExtension:

  val id: ExtensionId = ExtensionId("ember.addin")

  def apply(registry: AddInRegistry, generator: NodeIdGenerator): AddInExtension =
    new AddInExtension(registry, generator)

  /** This extension and those the add-ins bring for nodes of their own. */
  def all(registry: AddInRegistry, generator: NodeIdGenerator): Vector[Extension] =
    AddInExtension(registry, generator) +: registry.addIns.flatMap(_.extensions(generator))
