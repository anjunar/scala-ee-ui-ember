package ember.editor.format

import ember.editor.core.*
import ember.editor.richtext.*

/** Makes the body of a document samples of its styles (3.6): what one formats on a sample its style
  * says. For the editor of a design, where nobody writes a text and everybody changes styles with
  * the tools they know from writing.
  *
  *   - What a block or any of its words has of its own goes into the block's paragraph style, the
  *     moment it is there, whatever put it there. The numbering of a block stays its own.
  *   - A caret in a sample stands for the whole of it: there is no next word to format.
  *   - What is taken away is taken from the style: the sample shows what the style is based on.
  *   - No sample changes its style. Choosing one goes to its sample.
  *   - A new style ([[StyleSamples.AddStyle]]) comes with a sample of its own, behind the one it
  *     was made from; one that goes ([[StyleSamples.RemoveStyle]]) takes its samples along.
  *
  * All of it is one step with the change itself, for undo as well.
  */
final class StyleSamples private (generator: NodeIdGenerator, resolver: MarkResolver)
    extends Extension:

  val id: ExtensionId = StyleSamples.id

  override val dependsOn: Vector[ExtensionId] = Vector(FormatExtension.id)

  override def contribute: ExtensionContributions =
    ExtensionContributions(
      transforms = Vector(StyleSamples.IntoStyle),
      commands = Vector(
        CommandRegistration(
          RichText.ToggleMark,
          CommandPriority.High,
          (scope, mark) =>
            onSample(scope)(RangeFormatting.toggleMark(scope, generator, mark, resolver))
        ),
        CommandRegistration(
          FormatCommands.SetMark,
          CommandPriority.High,
          (scope, mark) => onSample(scope)(FormatCommands.setMark(scope, generator, mark))
        ),
        CommandRegistration(
          FormatCommands.ClearMark,
          CommandPriority.High,
          (scope, mark) =>
            onStyles(scope)(format => format.copy(marks = format.marks - mark - MarkOff.idOf(mark)))
        ),
        CommandRegistration(
          FormatCommands.ClearBlockFormat,
          CommandPriority.High,
          (scope, property) =>
            onStyles(scope)(format => format.copy(block = format.block - property))
        ),
        CommandRegistration(
          FormatCommands.ClearDirectFormatting,
          CommandPriority.High,
          (scope, _) => onStyles(scope)(_ => StyleFormat.empty)
        ),
        CommandRegistration(
          FormatCommands.ApplyStyle,
          CommandPriority.High,
          (scope, style) => StyleSamples.goTo(scope, style)
        ),
        CommandRegistration(StyleSamples.AddStyle)((scope, created) =>
          StyleSamples.add(scope, generator, created): Unit
          CommandResult.Handled
        ),
        CommandRegistration(StyleSamples.RemoveStyle)((scope, style) =>
          StyleSamples.remove(scope, style): Unit
          CommandResult.Handled
        )
      )
    )

  private def onSample(scope: TransformScope)(format: => Either[UpdateError, Unit]): CommandResult =
    scope.selection match
      case Some(range: RangeSelection) if range.isCollapsed =>
        TextBlocks
          .blocksIn(scope.document, Some(range))
          .headOption
          .flatMap(StyleSamples.whole(scope.document, _))
          .foreach(all => scope.select(all): Unit)
      case _ => ()
    format: Unit
    CommandResult.Handled

  private def onStyles(scope: TransformScope)(rewrite: StyleFormat => StyleFormat): CommandResult =
    val sheet = StyleSheet.of(scope.document)
    TextBlocks
      .blocksIn(scope.document, scope.selection)
      .flatMap(scope.document.node)
      .flatMap(ParagraphStyles.of(_, sheet))
      .distinct
      .flatMap(sheet.style)
      .foreach(style =>
        FormatCommands.modifyStyle(scope, style.copy(format = rewrite(style.format))): Unit
      )
    CommandResult.Handled

object StyleSamples:

  val id: ExtensionId = ExtensionId("ember.style-samples")

  /** @param resolver
    *   the profile's, which says what a sample has from its styles
    */
  def apply(
      generator: NodeIdGenerator,
      resolver: MarkResolver = FormatMarkResolver()
  ): StyleSamples = new StyleSamples(generator, resolver)

  /** Adds a paragraph style based on that of the sample at the selection, and looking like it, with
    * a sample of its own that says its name. Nothing happens if the sheet has the key already.
    */
  val AddStyle: EditorCommand[NewStyle] = EditorCommand.of[NewStyle]("format.add-style")

  /** Takes a paragraph style away with its samples. What was based on it is based on what it was
    * based on. The sheet's default style stays, and so does the style of the last sample.
    */
  val RemoveStyle: EditorCommand[StyleId] = EditorCommand.of[StyleId]("format.remove-style")

  /** A document with the head of `source` and these samples as its body, each a style of the source
    * and the words that show it.
    */
  def document(
      source: Document,
      samples: Vector[(StyleId, String)],
      generator: NodeIdGenerator
  ): Either[Vector[Violation], Document] =
    val sheet  = StyleSheet.of(source)
    val ids    = generator.nextBatch(samples.size * 2, source.contains).grouped(2)
    val blocks = samples.map((style, words) => sample(style, words, sheet, ids.next()))
    val body   = blocks.flatMap((block, run) => Vector(block, run))
    val head   = source.headId.toVector.flatMap(source.subtreeOf).flatMap(source.node)
    Document.build(
      source.schema,
      source.rootId,
      (RootNode(source.rootId, blocks.map(_._1.id)) +: body) ++ head,
      source.headId
    )

  private def sample(
      style: StyleId,
      words: String,
      sheet: StyleSheet,
      ids: Vector[NodeId]
  ): (EditorNode, TextNode) =
    val run = TextNode(ids(1), words)
    ParagraphStyles.block(
      ids(0),
      Vector(run.id),
      FormatSet.empty,
      Some(style),
      sheet
    ) -> run

  /** The first block of the body in a style. */
  def sampleOf(document: DocumentRead, style: StyleId): Option[NodeId] =
    val sheet = StyleSheet.of(document)
    document
      .subtreeOf(document.rootId)
      .find(id =>
        document
          .node(id)
          .exists(node =>
            TextBlocks.isTextBlock(node) && ParagraphStyles.of(node, sheet).contains(style)
          )
      )

  /** All text of a block, if it has some. */
  private def whole(document: DocumentRead, block: NodeId): Option[RangeSelection] =
    for
      first <- Flow.firstRunIn(document, block)
      last  <- Flow.lastRunIn(document, block)
      size  <- document.node(last).collect { case run: TextNode => run.text.length }
    yield RangeSelection(Point.textBefore(first, 0), Point.textBefore(last, size))

  // The block of the body a block stands in, or is: what a sample stands beside.
  private def topmost(document: DocumentRead, block: NodeId): NodeId =
    document.parentOf(block) match
      case Some(parent) if parent != document.rootId => topmost(document, parent)
      case _                                         => block

  private def add(
      scope: TransformScope,
      generator: NodeIdGenerator,
      created: NewStyle
  ): Either[UpdateError, Unit] =
    val document = scope.document
    val sheet    = StyleSheet.of(document)
    TextBlocks.blocksIn(document, scope.selection).lastOption match
      case Some(at) if !sheet.contains(created.styleId) && document.headId.isDefined =>
        val style = StyleNode.of(
          created.styleId,
          StyleKind.Paragraph,
          name = created.name,
          basedOn = document.node(at).flatMap(ParagraphStyles.of(_, sheet)),
          next = Some(created.styleId),
          gallery = true
        )
        for
          _ <- FormatCommands.modifyStyle(scope, style)
          (block, run) = sample(
            created.styleId,
            style.displayName,
            StyleSheet.of(scope.document),
            generator.nextBatch(2, document.contains)
          )
          index = document.childrenOf(document.rootId).indexOf(topmost(document, at))
          _ <- scope.insert(document.rootId, index + 1, block, Vector(run))
        yield goTo(scope, created.styleId): Unit
      case _ => Right(())

  private def remove(scope: TransformScope, style: StyleId): Either[UpdateError, Unit] =
    val document = scope.document
    val sheet    = StyleSheet.of(document)
    val samples  = document
      .childrenOf(document.rootId)
      .filter(id =>
        document
          .node(id)
          .exists(node =>
            TextBlocks.isTextBlock(node) && ParagraphStyles.of(node, sheet).contains(style)
          )
      )
    val rest = document.childrenOf(document.rootId).filterNot(samples.contains)
    sheet.style(style) match
      case Some(gone) if gone.kind == StyleKind.Paragraph && !gone.isDefault && rest.nonEmpty =>
        def heir(named: Option[StyleId]) = if named.contains(style) then gone.basedOn else named
        def all(steps: Vector[() => Either[UpdateError, Unit]]): Either[UpdateError, Unit] =
          steps.foldLeft[Either[UpdateError, Unit]](Right(()))((done, step) =>
            done.flatMap(_ => step())
          )
        val before = samples.headOption
          .map(document.childrenOf(document.rootId).indexOf)
          .fold(rest.last)(index => rest(math.max(0, math.min(index, rest.size) - 1)))
        for
          _ <- all(
            sheet.styles
              .filter(other => other.styleId != style)
              .filter(other => other.basedOn.contains(style) || other.next.contains(style))
              .map(other =>
                () =>
                  FormatCommands.modifyStyle(
                    scope,
                    other.copy(basedOn = heir(other.basedOn), next = heir(other.next))
                  )
              )
          )
          _ <- Right(whole(document, before).foreach(all => scope.select(all): Unit))
          _ <- all(samples.map(id => () => scope.remove(id)))
          _ <- scope.remove(gone.id)
        yield ()
      case _ => Right(())

  private def goTo(scope: TransformScope, style: StyleId): CommandResult =
    sampleOf(scope.document, style)
      .flatMap(whole(scope.document, _))
      .foreach(all => scope.select(all): Unit)
    CommandResult.Handled

  /** Every node: a block and the words in it are looked at alike. Never part of a schema. */
  private object AnyNode extends NodeType[EditorNode]:
    val typeId: NodeTypeId                              = NodeTypeId("ember.format.any/1")
    def project(node: EditorNode): Option[EditorNode]   = Some(node)
    def rekey(node: EditorNode, id: NodeId): EditorNode = node

  private object IntoStyle extends Transform[EditorNode]:

    val name: String                   = "format.samples"
    val nodeType: NodeType[EditorNode] = AnyNode

    override val phase: TransformPhase = TransformPhase.Late

    // A state from the history is as it was when it was made.
    def transform(node: EditorNode, scope: TransformScope): Unit =
      if !scope.changes.documentReplaced then
        val document = scope.document
        TextBlocks
          .blockOf(document, node.id)
          .filter(block => document.topOf(block) == document.rootId)
          .flatMap(document.node)
          .foreach {
            case block: (ParagraphNode | HeadingNode) => fold(block, scope)
            case _                                    => ()
          }

    private def fold(block: ParagraphNode | HeadingNode, scope: TransformScope): Unit =
      val document = scope.document
      val sheet    = StyleSheet.of(document)
      val types    = FormatCommands.typesOf(document)
      val kept     = Vector(ParagraphStyle.propertyId, Numbering.propertyId)
      val own      = FormatCommands.formatOf(block)
      val said     = kept.foldLeft(own)(_ - _)
      val runs     = Flow
        .runs(document, block.id)
        .flatMap(document.node)
        .collect { case run: TextNode => run }
        .toVector
      def stays(mark: TextMark) =
        mark.markId == CharacterStyle.markId || FormatCommands.isAnnotation(types, mark)
      val marks = runs
        .map(run => MarkSet.from(run.marks.marks.filterNot(stays)))
        .foldLeft(MarkSet.empty)(MarkLayers.overlay)
      if !said.isEmpty || !marks.isEmpty then
        ParagraphStyles.of(block, sheet).flatMap(sheet.style).foreach { style =>
          val format = style.format.copy(
            block = style.format.block.overlaid(said),
            marks = MarkLayers.overlay(style.format.marks, marks)
          )
          FormatCommands.modifyStyle(scope, style.copy(format = format)): Unit
          runs.foreach { run =>
            val left = MarkSet.from(run.marks.marks.filter(stays))
            if left != run.marks then scope.replace(run.id, run.copy(marks = left)): Unit
          }
          val rest = FormatSet.from(kept.flatMap(id => own.properties.find(_.propertyId == id)))
          if rest != own then scope.replace(block.id, FormatCommands.withFormat(block, rest)): Unit
        }
