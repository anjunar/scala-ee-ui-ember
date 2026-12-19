package ember.editor.web

import ember.editor.core.*
import ember.editor.richtext.ParagraphNode
import ember.editor.section.*
import ember.editor.table.{TableInsert, TableNode, TableSize}

/** The commands of a page's bands and grids (W2.2 of the add-ins' plan, 10.1). What a band says is
  * changed as any section's setup is, with `SectionCommands.ChangePageSetup`; a band is split where
  * the caret stands with `SectionCommands.InsertSectionBreak`, and joined with the one before by
  * taking its break away.
  */
object WebCommands:

  /** A new band after the one the caret stands in, with this setup, holding an empty paragraph with
    * the caret in it.
    */
  val InsertBand: EditorCommand[FormatSet] = EditorCommand.of[FormatSet]("web.insert-band")

  /** The band the caret stands in, with everything in it. A page keeps one. */
  val DeleteBand: EditorCommand[Unit] = EditorCommand.unit("web.delete-band")

  /** Moves the band the caret stands in past the one after it, or before it. */
  val MoveBand: EditorCommand[BandMove] = EditorCommand.of[BandMove]("web.move-band")

  /** Puts a piece of another page behind the block the caret stands in, with the caret in its first
    * text; see [[WebPieces]] for where exactly. In an empty line, or a region nobody wrote in yet,
    * it goes in front of it.
    */
  val InsertPiece: EditorCommand[WebPiece] = EditorCommand.of[WebPiece]("web.insert-piece")

  /** A grid for `TableCommands.InsertFormattedTable`: so many columns of one width, without a
    * header and without lines.
    */
  def grid(columns: Int, rows: Int = 1, layout: GridLayout = GridLayout()): TableInsert =
    TableInsert(TableSize(rows, columns, header = false), FormatSet.of(layout))

  /** Whether a block is a grid: a table that arranges what it holds, and says nothing itself. */
  def isGrid(node: EditorNode): Boolean = node match
    case table: TableNode => table.format.get(GridLayout).isDefined
    case _                => false

/** Which way a band moves. */
enum BandMove:
  case Up, Down

private object WebEditing:

  def insertBand(
      scope: TransformScope,
      generator: NodeIdGenerator,
      setup: FormatSet
  ): CommandResult =
    val document = scope.document
    Sections.touchedBy(document, scope.selection).lastOption match
      case None       => CommandResult.Pass
      case Some(band) =>
        val root = document.rootId
        val at   = Sections
          .of(document)
          .lift(band.index + 1)
          .flatMap(markerOf(document, _))
          .flatMap(marker => document.indexOfChild(marker.id))
          .getOrElse(document.childrenOf(root).length)
        val ids    = generator.nextBatch(3, document.contains)
        val marker = SectionNode(ids(0), setup + SectionBreak(SectionStart.Continuous))
        handled(
          for
            _ <- scope.insert(root, at, marker)
            _ <- scope.insert(
              root,
              at + 1,
              ParagraphNode(ids(1), Vector(ids(2))),
              Vector(TextNode(ids(2), ""))
            )
            _ <- scope.select(RangeSelection.caret(Point.textBefore(ids(2), 0)))
          yield ()
        )

  def deleteBand(scope: TransformScope): CommandResult =
    val document = scope.document
    val sections = Sections.of(document)
    Sections.touchedBy(document, scope.selection).headOption match
      case Some(band) if sections.length > 1 =>
        val next = sections.lift(band.index + 1)
        // The one to stand in afterwards: the next, or the one before where there is none.
        val stay = next.orElse(sections.lift(band.index - 1)).flatMap(_.blocks.headOption)
        handled(
          for
            _ <- sequence(band.blocks)(scope.remove)
            _ <- markerOf(document, band) match
              case Some(marker) => scope.remove(marker.id)
              // The first band has no marker: the next one's goes, and what it says becomes the first one's.
              case None =>
                next.flatMap(markerOf(document, _)) match
                  case Some(marker) =>
                    sayFirst(scope, ofFirst(document, marker.setup)).flatMap(_ =>
                      scope.remove(marker.id)
                    )
                  case None => Right(())
            _ <- stay.flatMap(caretIn(scope.document, _)) match
              case Some(point) => scope.select(RangeSelection.caret(point))
              case None        => scope.clearSelection()
          yield ()
        )
      case _ => CommandResult.Pass

  def moveBand(scope: TransformScope, move: BandMove): CommandResult =
    val sections = Sections.of(scope.document)
    Sections.touchedBy(scope.document, scope.selection).headOption match
      case None       => CommandResult.Pass
      case Some(band) =>
        val upper = if move == BandMove.Up then band.index - 1 else band.index
        (sections.lift(upper), sections.lift(upper + 1)) match
          case (Some(above), Some(below)) => handled(exchange(scope, above, below))
          case _                          => CommandResult.Pass

  // Brings the lower of two neighbours before the upper one. Their nodes keep their identity, and with it their views, the
  // caret and what else refers to them. The first band has no marker, so there what the two say changes places instead.
  private def exchange(
      scope: TransformScope,
      above: Section,
      below: Section
  ): Either[UpdateError, Unit] =
    val document = scope.document
    val start    =
      markerOf(document, above)
        .map(_.id)
        .orElse(above.blocks.headOption)
        .flatMap(document.indexOfChild)
        .getOrElse(0)
    def bring(nodes: Vector[NodeId]) =
      sequence(nodes.zipWithIndex)((node, offset) =>
        scope.move(node, document.rootId, start + offset)
      )
    (markerOf(document, above), markerOf(document, below)) match
      case (Some(_), Some(marker)) => bring(marker.id +: below.blocks)
      case (None, Some(marker))    =>
        val first = FirstSectionNode.of(document).fold(FormatSet.empty)(_.setup)
        for
          _ <- bring(below.blocks :+ marker.id)
          _ <- scope.replace(
            marker.id,
            marker.copy(setup = ownOf(first) + SectionBreak(marker.start))
          )
          _ <- sayFirst(scope, ofFirst(document, marker.setup))
        yield ()
      case _ => Right(())

  // The break a band begins with; the first band begins with the page, and its section's node is in the head.
  def markerOf(document: DocumentRead, band: Section): Option[SectionNode] =
    band.node.flatMap(document.node).collect { case marker: SectionNode => marker }

  // What the first section says for the whole document stays with the first section.
  val wholeDocument: Set[PropertyId] = Set(OddEvenPages.propertyId, Hyphenation.propertyId)

  def ownOf(setup: FormatSet): FormatSet = wholeDocument.foldLeft(setup)(_ - _)

  // What a band says, as the first one says it: without a break, and with what stays with the first section.
  private def ofFirst(document: DocumentRead, setup: FormatSet): FormatSet =
    FirstSectionNode
      .of(document)
      .toVector
      .flatMap(_.setup.properties)
      .filter(property => wholeDocument(property.propertyId))
      .foldLeft(ownOf(setup) - SectionBreak.propertyId)(_ + _)

  private def sayFirst(scope: TransformScope, setup: FormatSet): Either[UpdateError, Unit] =
    val document = scope.document
    (FirstSectionNode.of(document), document.headId) match
      case (Some(first), _) => scope.replace(first.id, first.copy(setup = setup))
      case (None, Some(head)) if setup.nonEmpty =>
        scope.insert(
          head,
          document.childrenOf(head).length,
          FirstSectionNode(FirstSectionNode.fixedId, setup)
        )
      case _ => Right(())

  def caretIn(document: DocumentRead, block: NodeId): Option[Point] =
    document
      .subtreeOf(block)
      .flatMap(document.node)
      .collectFirst { case text: TextNode => Point.textBefore(text.id, 0) }

  private def sequence[A](
      values: Vector[A]
  )(step: A => Either[UpdateError, Unit]): Either[UpdateError, Unit] =
    values.foldLeft[Either[UpdateError, Unit]](Right(()))((done, value) =>
      done.flatMap(_ => step(value))
    )

  def handled(result: Either[UpdateError, Unit]): CommandResult =
    result: Unit
    CommandResult.Handled
