package ember.editor.sdt

import ember.editor.core.*
import ember.editor.richtext.*

/** Keeps a page one while it is edited, whatever edited it: typing, a paste, a command of another
  * module. It runs with every change of a document that has the rest, so of a page or a layout:
  *
  *   - Text is content. Text in no region gets one: its block and the new ones beside it become a
  *     region, or the words join the region that stands in their line.
  *   - The page has the rest, and there every region stands on its own.
  *   - A region whose place goes with what was around it stays: it moves to the rest. Only
  *     [[RegionCommands.Delete]] and [[RegionCommands.Join]] take one off the page.
  *   - A region placed elsewhere does not stand in the rest as well.
  *   - Two places of one region show the same. What an edit made of a copy or a part of a region is
  *     a region of its own.
  *   - Regions are flat. What comes into a region loses the region it was in.
  *   - A block that stands alone ([[PageBlocks.alone]]) is a region of its own, and the text it
  *     comes between is two.
  *   - A block of the layout ([[PageBlocks.layout]]) stands in no region, nor in the rest.
  *   - Every region has a place for the caret.
  */
private[sdt] final class PageRules(
    generator: NodeIdGenerator,
    blocks: PageBlocks = PageBlocks.none
) extends Transform[EditorNode]:

  val name: String                   = "sdt.page"
  val nodeType: NodeType[EditorNode] = PageRules.AnyNode

  // After most of the rules for single nodes, whose work it would see half done.
  override val phase: TransformPhase = TransformPhase.Late

  // What these rules left as it is. They look at the page, not at a node, and are asked for every
  // node that changed: the second time there is nothing to do.
  @volatile private var settled = Option.empty[(Document, Document)]

  // Which place the others follow, for as long as one edit is worked on: while the rules of other
  // modules are at it, now the one place looks like the edited one and now the other.
  @volatile private var leading = Option.empty[(Document, Map[RegionKey, NodeId])]

  def transform(node: EditorNode, scope: TransformScope): Unit =
    def seen = settled.exists((from, to) => (from eq scope.previous) && (to eq scope.document))
    if !seen then
      val leaders  = leading.collect { case (from, map) if from eq scope.previous => map }
      val settling = new Settling(scope, generator, leaders.getOrElse(Map.empty), blocks)
      // A state from the history, or one set from outside, is as it was when it was published: what
      // it does not have is not lost. Only the rules of other modules may have changed a part of it.
      if scope.changes.documentReplaced then settling.mirror() else settling.run()
      leading = Some(scope.previous -> settling.leaders)
      settled = Some(scope.previous -> scope.document)

private[sdt] object PageRules:

  /** Every node: the rules are for the page, whatever changed on it. Never part of a schema. */
  object AnyNode extends NodeType[EditorNode]:
    val typeId: NodeTypeId                              = NodeTypeId("ember.sdt.any/1")
    def project(node: EditorNode): Option[EditorNode]   = Some(node)
    def rekey(node: EditorNode, id: NodeId): EditorNode = node

/** One run of the rules over a draft. An operation that fails fails the transaction, so nothing
  * here looks at the answers.
  */
private[sdt] final class Settling(
    scope: TransformScope,
    generator: NodeIdGenerator,
    known: Map[RegionKey, NodeId] = Map.empty,
    blocks: PageBlocks = PageBlocks.none
):

  /** The place of a region that the others were made to follow. */
  var leaders: Map[RegionKey, NodeId] = known

  private val before             = scope.previous
  private def document: Document = scope.document

  // While an input method writes, the node it writes into stays where it is.
  private val composing = scope.meta.tags.contains(TransactionMeta.CompositionTag)

  def run(): Unit =
    if before.contains(RegionRestNode.fixedId) || document.contains(RegionRestNode.fixedId) then
      keepRest()
      flatten()
      if !composing then
        giveLines()
        standAlone()
        encloseText()
        divide()
        // What a block of the layout says left the region with it.
        encloseText()
        layoutLeavesRest()
        restStands()
      nameCopies()
      keepRegions()
      dropSpares()
      mirror()
      giveCarets()
      tidyHead()

  // ---------------------------------------------------------------------------------------------
  // The rest
  // ---------------------------------------------------------------------------------------------

  private def keepRest(): Unit =
    if !document.contains(RegionRestNode.fixedId) then
      val end = document.childrenOf(document.rootId).length
      scope.insert(document.rootId, end, RegionRestNode.empty): Unit
    // It stands between the regions, also when somebody drags it into one.
    RegionNode.around(document, RegionRestNode.fixedId).foreach { region =>
      RegionPlaces.holderOf(document, region.id).foreach { holder =>
        val block = (region.id +: document.ancestorsOf(region.id)).takeWhile(_ != holder).last
        scope.move(RegionRestNode.fixedId, holder, document.indexOfChild(block).get + 1): Unit
      }
    }
    // A pasted one has another id.
    bodyNodes
      .collect { case rest: RegionRestNode if rest.id != RegionRestNode.fixedId => rest.id }
      .foreach(unwrap)

  /** The rest holds regions of blocks, and paragraphs with one region of text. */
  private def restStands(): Unit =
    val rest = RegionRestNode.fixedId
    document.childrenOf(rest).foreach { child =>
      if document.parentOf(child).contains(rest) then
        document.node(child) match
          case Some(_: RegionBlockNode)                                => ()
          case Some(line: ParagraphNode) if onlyRegion(line).isDefined =>
            // Its format would be the layout's, and the rest has none.
            if line.format.nonEmpty then
              scope.replace(line.id, ParagraphNode(line.id, line.children)): Unit
          case _ =>
            regionsIn(child) match
              case Vector() => intoRegion(rest, child)
              case regions  =>
                regions.foreach { region =>
                  moveToRest(region, document.indexOfChild(child).get)
                }
                // It goes with its last region if there is nothing else in it.
                if document.contains(child) then
                  if holdsNothing(child) then scope.remove(child): Unit
                  else intoRegion(rest, child)
    }

  private def onlyRegion(line: ElementNode): Option[RegionInlineNode] =
    line.children.flatMap(document.node) match
      case Vector(region: RegionInlineNode) => Some(region)
      case _                                => None

  private def moveToRest(region: RegionNode, index: Int): Unit =
    RegionEditing.toRest(scope, region, index, generator)

  // ---------------------------------------------------------------------------------------------
  // Text is content
  // ---------------------------------------------------------------------------------------------

  /** What belongs in a line and stands between blocks, where a paragraph was deleted, gets one. */
  private def giveLines(): Unit =
    scope.changes.changedNodes.toVector
      .filter(id =>
        document.node(id).exists {
          case _: RegionBlockNode => true
          case _                  =>
            RegionPlaces.isHolder(document, id) && RegionNode.around(document, id).isEmpty
        }
      )
      .foreach { holder =>
        document.childrenOf(holder).filter(isInline).foreach { piece =>
          val line = ParagraphNode(generator.nextFor(document), Vector.empty)
          scope.insert(holder, document.indexOfChild(piece).get, line): Unit
          scope.move(piece, line.id, 0): Unit
        }
      }

  private def isFree(node: NodeId): Boolean =
    document.contains(node) && RegionNode.around(document, node).isEmpty

  private def encloseText(): Unit =
    Regions.freeText(document).foreach(id => if isFree(id) then enclose(id))

  private def enclose(text: NodeId): Unit =
    RegionPlaces.holderOf(document, text).foreach { holder =>
      val block = (text +: document.ancestorsOf(text)).takeWhile(_ != holder).last
      if regionsIn(block).isEmpty then intoRegion(holder, block) else intoLine(text)
    }

  /** The block and its new neighbours with text become one region: a paste of three paragraphs is
    * one piece of content. In the rest everything beside the regions does.
    */
  private def intoRegion(holder: NodeId, block: NodeId): Unit =
    val siblings = document.childrenOf(holder)
    val at       = siblings.indexOf(block)
    val inRest   = holder == RegionRestNode.fixedId

    def joins(id: NodeId) = id != RegionRestNode.fixedId && !isLayout(id) &&
      regionsIn(id).isEmpty && !document.subtreeOf(id).exists(_ == RegionRestNode.fixedId)
    def wanted(id: NodeId)  = inRest || hasText(id)
    def between(id: NodeId) = scope.changes.created(id) || holdsNothing(id)
    // Up to the last one with text that is reached over new or empty blocks.
    def reach(from: Iterator[NodeId]): Int =
      var length = 0
      var seen   = 0
      val near   = from.takeWhile(id => joins(id) && (wanted(id) || between(id)))
      near.foreach { id =>
        seen += 1
        if wanted(id) then length = seen
      }
      length

    val start  = at - reach(siblings.take(at).reverseIterator)
    val end    = at + 1 + reach(siblings.drop(at + 1).iterator)
    val region = RegionBlockNode.empty(generator.nextFor(document), freshKey())
    scope.insert(holder, start, region): Unit
    siblings.slice(start, end).zipWithIndex.foreach((id, i) => scope.move(id, region.id, i): Unit)

  /** Words beside a region of their line become part of it, those of a line without one a region of
    * text.
    */
  private def intoLine(text: NodeId): Unit =
    // The text of a note goes with the note.
    val around = document.ancestorsOf(text)
    val start  = around.filter(Flow.isOpaque(document, _)).lastOption.getOrElse(text)
    val line   = document.ancestorsOf(start).find(id => !isInline(id))
    val path   = (start +: document.ancestorsOf(start)).takeWhile(id => !line.contains(id))
    val near   = path.find { id =>
      document
        .parentOf(id)
        .exists(parent =>
          document
            .childrenOf(parent)
            .exists(sibling => document.node(sibling).exists(_.isInstanceOf[RegionInlineNode]))
        )
    }
    near match
      case Some(piece) =>
        val siblings           = document.childrenOf(document.parentOf(piece).get)
        val at                 = siblings.indexOf(piece)
        def region(id: NodeId) =
          document.node(id).exists(_.isInstanceOf[RegionInlineNode])
        siblings.take(at).findLast(region) match
          case Some(left) => scope.move(piece, left, document.childrenOf(left).length): Unit
          case None       =>
            siblings.drop(at + 1).find(region).foreach(right => scope.move(piece, right, 0): Unit)
      case None =>
        line.foreach { line =>
          val holds  = document.childrenOf(line)
          val region = RegionInlineNode.empty(generator.nextFor(document), freshKey())
          // Another region may stand deeper in the line, in a link: then only this piece.
          val whole  = regionsIn(line).isEmpty
          val pieces = if whole then holds else Vector(path.last)
          scope.insert(line, holds.indexOf(pieces.head), region): Unit
          pieces.zipWithIndex.foreach((id, i) => scope.move(id, region.id, i): Unit)
        }

  // ---------------------------------------------------------------------------------------------
  // Regions are flat
  // ---------------------------------------------------------------------------------------------

  private def flatten(): Unit =
    RegionNode.all(document).foreach { region =>
      RegionNode.around(document, region.id).foreach { outer =>
        // One that was on the page before is now part of the other one, for good.
        val moved = before.contains(region.id) && outer.key != region.key &&
          !RegionNode.all(document).exists(o => o.key == region.key && o.id != region.id)
        if moved then RegionEditing.note(scope, joined = Some(RegionJoin(region.key, outer.key)))
        if Blank.content(document, region).isEmpty && region.kind == RegionKind.Block then
          scope.remove(region.id): Unit
        else unwrap(region.id)
      }
    }

  private def unwrap(id: NodeId): Unit =
    for
      parent <- document.parentOf(id)
      index  <- document.indexOfChild(id)
    do
      document
        .childrenOf(id)
        .zipWithIndex
        .foreach((child, i) => scope.move(child, parent, index + i): Unit)
      scope.remove(id): Unit

  // ---------------------------------------------------------------------------------------------
  // Blocks that are no text
  // ---------------------------------------------------------------------------------------------

  /** A block that stands alone gets a region of its own where an edit put it among the blocks of
    * the page.
    */
  private def standAlone(): Unit =
    val made = scope.changes.created
    bodyNodes
      .filter(node => made(node.id) && blocks.isAlone(node) && regionsIn(node.id).isEmpty)
      .map(_.id)
      .filter(id => isFree(id) && document.parentOf(id).exists(RegionPlaces.isHolder(document, _)))
      .foreach { block =>
        val holder = document.parentOf(block).get
        val region = RegionBlockNode.empty(generator.nextFor(document), freshKey())
        scope.insert(holder, document.indexOfChild(block).get, region): Unit
        scope.move(block, region.id, 0): Unit
      }

  /** Where one was brought into a region, the region is divided. Its first text keeps its name, and
    * with it what the other languages say there. A block of the layout stands between the two.
    */
  private def divide(): Unit =
    val changed = scope.changes.changedNodes
    RegionNode
      .all(document)
      .filter(region => changed(region.id) && !RegionNode.isHidden(region, document))
      .filter(region =>
        region.children.exists(isLayout) ||
          (region.children.length > 1 && region.children.exists(isAlone))
      )
      .foreach(dividedAt)

  private def isAlone(id: NodeId): Boolean = document.node(id).exists(blocks.isAlone)

  private def isLayout(id: NodeId): Boolean = document.node(id).exists(blocks.isLayout)

  private def dividedAt(region: RegionNode): Unit =
    def isText(id: NodeId) = !isAlone(id) && !isLayout(id)
    val pieces = region.children.foldLeft(Vector.empty[Vector[NodeId]]) { (pieces, child) =>
      pieces.lastOption match
        case Some(piece) if isText(child) && isText(piece.last) =>
          pieces.init :+ (piece :+ child)
        case _ => pieces :+ Vector(child)
    }
    def text(piece: Vector[NodeId])   = isText(piece.head)
    def layout(piece: Vector[NodeId]) = isLayout(piece.head)
    val caret                         = scope.selection.collect { case range: RangeSelection =>
      range.focus.owner
    }
    // An empty line beside such a block was there to write in it: it stays for who does, and where
    // there is none behind the block.
    val stays = pieces.zipWithIndex
      .filter { (piece, index) =>
        !text(piece) || !piece.forall(holdsNothing) ||
        caret.exists(owner => piece.exists(document.subtreeOf(_).contains(owner))) ||
        (index == pieces.length - 1 && !linesFollow(region.id))
      }
      .map(_._1)
    pieces.diff(stays).flatten.foreach(id => scope.remove(id): Unit)
    // The region keeps a piece, or goes behind them all, empty: a block of the layout is none.
    val own = stays.indexWhere(piece => text(piece) && !piece.forall(holdsNothing)) match
      case -1 =>
        stays.indexWhere(piece => !layout(piece)) match
          case -1    => stays.length
          case index => index
      case index => index
    val holder = document.parentOf(region.id).get
    stays.zipWithIndex.foreach { (piece, index) =>
      if index != own then
        val at    = document.indexOfChild(region.id).get
        val place = if index < own then at else at + index - own
        if layout(piece) then scope.move(piece.head, holder, place): Unit
        else
          val made = RegionBlockNode.empty(generator.nextFor(document), freshKey())
          scope.insert(holder, place, made): Unit
          piece.zipWithIndex.foreach((id, i) => scope.move(id, made.id, i): Unit)
    }

  /** The rest holds what nobody arranged. Who puts a block of the layout into it arranges what
    * stands before it, too: all of that goes in front of the rest, on this device.
    */
  private def layoutLeavesRest(): Unit =
    val rest     = RegionRestNode.fixedId
    val children = document.childrenOf(rest)
    children.take(children.lastIndexWhere(isLayout) + 1).foreach { child =>
      scope.move(child, document.parentOf(rest).get, document.indexOfChild(rest).get): Unit
    }

  /** Whether the next place behind a region has a line for the caret. */
  private def linesFollow(region: NodeId): Boolean =
    document
      .parentOf(region)
      .flatMap(holder => document.childrenOf(holder).lift(document.indexOfChild(region).get + 1))
      .exists(next =>
        next != RegionRestNode.fixedId && !isAlone(next) && !isLayout(next) &&
          regionsIn(next).headOption.forall(other => other.children.headOption.exists(!isAlone(_)))
      )

  // ---------------------------------------------------------------------------------------------
  // Names
  // ---------------------------------------------------------------------------------------------

  /** A new place of a region shows what the region showed before this edit, and so does the old
    * one. Everything else an edit makes of a region, the second half of a line for one, gets a name
    * of its own. So does a copy in the rest, where a region cannot stand twice, unless the region
    * was cut before: then this is where it goes.
    */
  private def nameCopies(): Unit =
    val made = scope.changes.created
    if made.exists(id => document.node(id).exists(_.isInstanceOf[RegionNode])) then
      val old      = RegionNode.all(before).groupBy(_.key)
      val returned = scope.field(ReturnedRegions).keys.toSet
      var known    = Map.empty[RegionKey, RegionNode]
      RegionNode.all(document).filter(region => made(region.id)).foreach { region =>
        val others = RegionNode.all(document).filter(o => o.key == region.key && o.id != region.id)
        val same   =
          if region.children.isEmpty then true // a place for the mirror to fill
          else
            old.get(region.key).map(_.head) match
              case Some(was) =>
                was.kind == region.kind && {
                  val shape = Shape.of(before, was)
                  Shape.of(document, region) == shape &&
                  others.filterNot(o => made(o.id)).forall(o => Shape.of(document, o) == shape)
                }
              case None =>
                known
                  .get(region.key)
                  .forall(first =>
                    first.kind == region.kind &&
                      Shape.of(document, first) == Shape.of(document, region)
                  )
        val again = RegionPlaces.inRest(document, region.id) &&
          others.exists(o => !made(o.id)) && !returned(region.key)
        if same && !again then known = known.updatedWith(region.key)(_.orElse(Some(region)))
        else RegionEditing.rename(scope, region, freshKey())
      }

  private def freshKey(): RegionKey = RegionEditing.freshKey(document, generator)

  // ---------------------------------------------------------------------------------------------
  // Nothing is lost
  // ---------------------------------------------------------------------------------------------

  private def keepRegions(): Unit =
    if scope.changes.removed.exists(id => before.node(id).exists(_.isInstanceOf[RegionNode])) then
      val here  = RegionNode.all(document).map(_.key).toSet
      val notes = ComposedNode.of(document)
      val gone  = notes.fold(Set.empty[RegionKey])(n => n.deleted.toSet ++ n.joined.map(_.from))
      val order = notes.fold(Vector.empty)(_.order)
      val lost  = RegionNode
        .all(before)
        .filterNot(region => here(region.key) || gone(region.key))
        .distinctBy(_.key)
        .filter { region =>
          val content = Blank.content(before, region)
          // What an edit moved elsewhere is not lost, nor is a region nobody wrote in.
          !content.flatMap(before.subtreeOf).exists(document.contains) &&
          (content.nonEmpty || order.contains(region.key))
        }
      lost.foreach(bringBack)
      if lost.nonEmpty then
        scope.setField(ReturnedRegions, ReturnedRegions(lost.map(_.key), fresh = true))

  private def bringBack(region: RegionNode): Unit =
    val nodes = before.subtreeOf(region.id).flatMap(before.node).toVector
    val taken = document.ids.to(scala.collection.mutable.Set)
    val names = NodeNames.kept(nodes.map(_.id), taken)
    val moved = nodes.map(NodeNames.renamed(document.schema, _, names, names))
    val index = RegionEditing.restIndex(document, region.key, Regions.order(before))
    region.kind match
      case RegionKind.Block =>
        scope.insert(RegionRestNode.fixedId, index, moved.head, moved.tail): Unit
      case RegionKind.Inline =>
        val line = ParagraphNode(
          NodeNames.short(s"line-${region.key.value}", taken),
          Vector(moved.head.id)
        )
        scope.insert(RegionRestNode.fixedId, index, line, moved): Unit

  /** What the layout places does not stand in the rest, nor among the hidden ones. */
  private def dropSpares(): Unit =
    val regions = RegionNode.all(document)
    val placed  = regions
      .filter(RegionPlaces.stateOf(document, _) == RegionState.Placed)
      .map(_.key)
      .toSet
    val hidden = regions.filter(RegionNode.isHidden(_, document)).map(_.key).toSet
    regions.groupBy(_.key).foreach { (key, places) =>
      val inRest = places
        .filter(RegionPlaces.stateOf(document, _) == RegionState.InRest)
        .sortBy(region => !scope.changes.created(region.id))
      val spare = if placed(key) || hidden(key) then inRest else inRest.drop(1)
      val shown =
        if placed(key) then places.filter(RegionNode.isHidden(_, document)) else Vector.empty
      (spare ++ shown).foreach(region => RegionEditing.removePlace(scope, region.id))
    }

  // ---------------------------------------------------------------------------------------------
  // One region, several places
  // ---------------------------------------------------------------------------------------------

  def mirror(): Unit =
    val twice = RegionNode.all(document).groupBy(_.key).values.filter(_.length > 1).toVector
    twice.foreach { places =>
      val key    = places.head.key
      val shapes = places.map(Shape.of(document, _))
      if shapes.distinct.length > 1 then
        val changed = places.zip(shapes).filter { (place, shape) =>
          before.node(place.id).exists {
            case was: RegionNode => Shape.of(before, was) != shape
            case _               => false
          }
        }
        val focus  = scope.selection.collect { case range: RangeSelection => range.focus.owner }
        val inside = focus.flatMap(RegionNode.around(document, _)).map(_.id)
        val source = places
          .find(place => leaders.get(key).contains(place.id))
          .orElse(changed.map(_._1).find(place => inside.contains(place.id)))
          .orElse(changed.headOption.map(_._1))
          .orElse(places.zip(shapes).find(_._2.nonEmpty).map(_._1))
          .getOrElse(places.head)
        leaders += key -> source.id
        places.filterNot(_.id == source.id).foreach { target =>
          new Mirror(
            scope,
            source,
            document.node(target.id).collect { case r: RegionNode => r }.get
          )
            .copy()
        }
    }

  // ---------------------------------------------------------------------------------------------
  // A place for the caret
  // ---------------------------------------------------------------------------------------------

  private def giveCarets(): Unit =
    val shown = RegionNode.all(document).filterNot(RegionNode.isHidden(_, document))
    if shown.isEmpty then
      scope.insert(
        RegionRestNode.fixedId,
        document.childrenOf(RegionRestNode.fixedId).length,
        RegionBlockNode.empty(generator.nextFor(document), RegionEditing.firstKey(document))
      ): Unit
    RegionNode
      .all(document)
      .filter(region => region.children.isEmpty && !RegionNode.isHidden(region, document))
      .foreach(region => RegionEditing.fillBlank(scope, region, generator))

  private def tidyHead(): Unit =
    document.node(HiddenRegionsNode.fixedId).foreach {
      case hidden: HiddenRegionsNode if hidden.children.isEmpty => scope.remove(hidden.id): Unit
      case _                                                    => ()
    }
    ComposedNode.of(document).foreach { note =>
      val here  = RegionNode.all(document).map(_.key).toSet
      val wants = note.copy(
        joined = note.joined.filterNot(join => here(join.from)),
        deleted = note.deleted.filterNot(here)
      )
      if wants != note then scope.replace(note.id, wants): Unit
    }

  // ---------------------------------------------------------------------------------------------

  private def bodyNodes: Vector[EditorNode] =
    document.subtreeOf(document.rootId).flatMap(document.node).toVector

  /** The regions of this subtree, without those in a region. */
  private def regionsIn(top: NodeId): Vector[RegionNode] =
    val found                   = Vector.newBuilder[RegionNode]
    def visit(id: NodeId): Unit = document.node(id) match
      case Some(region: RegionNode)   => found += region
      case Some(element: ElementNode) => element.children.foreach(visit)
      case _                          => ()
    visit(top)
    found.result()

  private def isInline(id: NodeId): Boolean = document.node(id).exists(RegionNode.isInline)

  private def hasText(top: NodeId): Boolean =
    document.subtreeOf(top).flatMap(document.node).exists {
      case text: TextNode => text.text.nonEmpty
      case _              => false
    }

  private def holdsNothing(top: NodeId): Boolean =
    document.subtreeOf(top).flatMap(document.node).forall {
      case text: TextNode => text.text.isEmpty
      case _: ElementNode => true
      case _              => false
    }
