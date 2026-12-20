package ember.editor.sdt

import ember.editor.core.*
import ember.editor.richtext.*

/** How the commands and the rules of a page change its regions. */
private[sdt] object RegionEditing:

  // ---------------------------------------------------------------------------------------------
  // Names
  // ---------------------------------------------------------------------------------------------

  /** A name no region of the page has, had, or was joined to. */
  def freshKey(document: Document, generator: NodeIdGenerator): RegionKey =
    val taken = keysOf(document)
    Iterator
      .continually(generator.nextFor(document).value)
      .map(id =>
        s"r-${id.toLowerCase.filter(c => (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9'))}"
      )
      .map(name => RegionKey.parse(name.take(RegionKey.MaxLength)))
      .collectFirst { case Some(key) if !taken(key) => key }
      .get

  /** The name of the region a page begins with. */
  def firstKey(document: Document): RegionKey = Blank.freeKey(keysOf(document))

  def keysOf(document: DocumentRead): Set[RegionKey] =
    RegionNode.all(document).map(_.key).toSet ++
      ComposedNode
        .of(document)
        .fold(Set.empty[RegionKey])(note =>
          note.order.toSet ++ note.deleted ++ note.joined
            .flatMap(join => Vector(join.from, join.into))
        )

  def rename(scope: TransformScope, region: RegionNode, key: RegionKey): Unit =
    val named = region match
      case block: RegionBlockNode => block.copy(key = key)
      case line: RegionInlineNode => line.copy(key = key)
    scope.replace(region.id, named): Unit

  // ---------------------------------------------------------------------------------------------
  // Places
  // ---------------------------------------------------------------------------------------------

  /** Where a region stands in the rest: before the first one that comes after it in the content. */
  def restIndex(document: DocumentRead, key: RegionKey, order: Vector[RegionKey]): Int =
    val behind                    = order.drop(order.indexOf(key) + 1).toSet
    def comesAfter(child: NodeId) = document
      .subtreeOf(child)
      .flatMap(document.node)
      .collectFirst { case region: RegionNode => region.key }
      .exists(behind)
    val children = document.childrenOf(RegionRestNode.fixedId)
    if !order.contains(key) then children.length
    else
      children.indexWhere(comesAfter) match
        case -1 => children.length
        case at => at

  /** Moves a place of a region into the rest, and takes away what was around it and is empty now.
    */
  def toRest(
      scope: TransformScope,
      region: RegionNode,
      index: Int,
      generator: NodeIdGenerator
  ): Unit =
    move(scope, region, RegionRestNode.fixedId, index, generator)

  /** Moves a place between blocks, a region of text in a paragraph of its own. */
  private def move(
      scope: TransformScope,
      region: RegionNode,
      parent: NodeId,
      index: Int,
      generator: NodeIdGenerator
  ): Unit =
    val left = RegionPlaces.leftBy(scope.document, region.id)
    // Among its siblings, a place that moves back leaves a gap before its new one.
    def target(node: NodeId) =
      if scope.document.parentOf(node).contains(parent) &&
        scope.document.indexOfChild(node).exists(_ < index)
      then index - 1
      else index
    region.kind match
      case RegionKind.Block  => scope.move(region.id, parent, target(region.id)): Unit
      case RegionKind.Inline =>
        val line = ParagraphNode(generator.nextFor(scope.document), Vector.empty)
        scope.insert(parent, index, line): Unit
        scope.move(region.id, line.id, 0): Unit
    left
      .filter(id => id != region.id && scope.document.contains(id))
      .foreach(id => scope.remove(id): Unit)

  def removePlace(scope: TransformScope, place: NodeId): Unit =
    RegionPlaces.leftBy(scope.document, place).foreach(id => scope.remove(id): Unit)

  def fillBlank(scope: TransformScope, region: RegionNode, generator: NodeIdGenerator): Unit =
    val taken = scope.document.ids.to(scala.collection.mutable.Set)
    Blank.filled(
      scope.document.schema,
      region,
      _ => {
        val id = generator.next(taken)
        taken += id
        id
      }
    ) match
      case _ +: top +: inside =>
        scope.insert(region.id, 0, top, inside): Unit
        // The caret of what was here goes into it.
        val lost = scope.selection.exists {
          case range: RangeSelection => range.focus.owner == region.id
          case _                     => false
        }
        if lost then caretIn(scope, region.id)
      case _ => ()

  def caretIn(scope: TransformScope, region: NodeId): Unit =
    Flow
      .firstRunIn(scope.document, region)
      .foreach(run => scope.select(RangeSelection.caret(Point.textBefore(run, 0))): Unit)

  // ---------------------------------------------------------------------------------------------
  // The page's note
  // ---------------------------------------------------------------------------------------------

  /** Writes down what the other languages and devices have to follow. A page without a note, one
    * from a file, gets it with the order it has.
    */
  def note(
      scope: TransformScope,
      joined: Option[RegionJoin] = None,
      deleted: Option[RegionKey] = None
  ): Unit =
    val document                 = scope.document
    def more(note: ComposedNode) =
      note.copy(joined = note.joined ++ joined, deleted = (note.deleted ++ deleted).distinct)
    ComposedNode.of(document) match
      case Some(note) => scope.replace(note.id, more(note)): Unit
      case None       =>
        document.headId.foreach { head =>
          val note = ComposedNode(
            ComposedNode.fixedId,
            Regions.order(document),
            Numberings
              .sheetOf(document)
              .map(
                _.children.flatMap(ember.editor.format.NumberingDefinitionNode.definitionIdOf)
              )
          )
          scope.insert(head, document.childrenOf(head).length, more(note)): Unit
        }

  // ---------------------------------------------------------------------------------------------
  // The commands
  // ---------------------------------------------------------------------------------------------

  private def answer(done: Boolean): CommandResult =
    if done then CommandResult.Handled else CommandResult.Pass

  private def places(scope: TransformScope, key: RegionKey): Vector[RegionNode] =
    RegionNode.all(scope.document).filter(_.key == key)

  private def isPage(scope: TransformScope): Boolean =
    scope.document.contains(RegionRestNode.fixedId)

  private def focus(scope: TransformScope): Option[Point] =
    RegionNode.caretOf(scope.document, scope.selection)

  private def caretRegion(scope: TransformScope): Option[RegionNode] =
    RegionNode.atCaret(scope.document, scope.selection)

  def insert(scope: TransformScope, generator: NodeIdGenerator): CommandResult =
    if !isPage(scope) then CommandResult.Pass
    else
      val document = scope.document
      val place    = for
        point  <- focus(scope)
        start  <- Some(caretRegion(scope).fold(point.owner)(_.id))
        holder <- RegionPlaces.holderOf(document, start)
        block  <- (start +: document.ancestorsOf(start)).takeWhile(_ != holder).lastOption
        // Behind the rest there is nothing: what comes last comes last in the rest.
        if block != RegionRestNode.fixedId
        index <- document.indexOfChild(block)
      yield (holder, index + 1)
      val (holder, index) = place.getOrElse(
        RegionRestNode.fixedId -> document.childrenOf(RegionRestNode.fixedId).length
      )
      val region =
        RegionBlockNode.empty(generator.nextFor(document), freshKey(document, generator))
      scope.insert(holder, index, region): Unit
      fillBlank(scope, region, generator)
      caretIn(scope, region.id)
      CommandResult.Handled

  def place(
      scope: TransformScope,
      target: RegionTarget,
      generator: NodeIdGenerator
  ): CommandResult =
    val known = places(scope, target.key)
    answer(isPage(scope) && known.nonEmpty && takesRegions(scope.document, target.parent) && {
      val document = scope.document
      val inLine   = document.node(target.parent).exists {
        case _: (ParagraphNode | HeadingNode | InlineElementNode) => true
        case _                                                    => false
      }
      val kind  = known.head.kind
      val spare = known.find(RegionPlaces.stateOf(document, _) != RegionState.Placed)
      if inLine && kind == RegionKind.Block then false
      else
        (spare, inLine) match
          case (Some(region), true) =>
            val left = RegionPlaces.leftBy(document, region.id)
            scope.move(region.id, target.parent, target.index): Unit
            left
              .filter(id => id != region.id && scope.document.contains(id))
              .foreach(id => scope.remove(id): Unit)
          case (Some(region), false) =>
            move(scope, region, target.parent, target.index, generator)
          case (None, _) =>
            val id     = generator.nextFor(document)
            val region = known.head match
              case _: RegionBlockNode  => RegionBlockNode.empty(id, target.key)
              case _: RegionInlineNode => RegionInlineNode.empty(id, target.key)
            if inLine || kind == RegionKind.Block then
              scope.insert(target.parent, target.index, region): Unit
            else
              val line =
                ParagraphNode(generator.next(x => x == id || document.contains(x)), Vector(id))
              scope.insert(target.parent, target.index, line, Vector(region)): Unit
        true
    })

  /** Regions are flat, and what stands in the rest is nobody's decision. */
  private def takesRegions(document: DocumentRead, parent: NodeId): Boolean =
    document.contains(parent) && Flow.storyOf(document, parent) == document.rootId &&
      (parent +: document.ancestorsOf(parent)).flatMap(document.node).forall {
        case _: (RegionNode | RegionRestNode) => false
        case _                                => true
      }

  def shift(scope: TransformScope, move: RegionMove): CommandResult =
    answer(
      isPage(scope) && RegionPlaces
        .moved(scope.document, scope.selection, move)
        .exists(scope.move(_, _, _).isRight)
    )

  def release(scope: TransformScope, key: RegionKey, generator: NodeIdGenerator): CommandResult =
    val known = places(scope, key).filter(
      RegionPlaces.stateOf(scope.document, _) != RegionState.InRest
    )
    answer(isPage(scope) && known.nonEmpty && {
      val index = restIndex(scope.document, key, Regions.order(scope.document))
      toRest(scope, known.head, index, generator)
      known.tail.foreach(region => removePlace(scope, region.id))
      true
    })

  def hide(scope: TransformScope, key: RegionKey): CommandResult =
    val known = places(scope, key)
    answer(
      scope.document.headId.isDefined && known.exists(!RegionNode.isHidden(_, scope.document)) && {
        val head  = scope.document.headId.get
        val first = known.head
        val left  = RegionPlaces.leftBy(scope.document, first.id)
        if !scope.document.contains(HiddenRegionsNode.fixedId) then
          val end = scope.document.childrenOf(head).length
          scope.insert(head, end, HiddenRegionsNode.of()): Unit
        val hidden = HiddenRegionsNode.fixedId
        // What writes in it goes on at the place it leaves.
        scope.move(first.id, hidden, scope.document.childrenOf(hidden).length): Unit
        left
          .filter(id => id != first.id && scope.document.contains(id))
          .foreach(id => scope.remove(id): Unit)
        known.tail.foreach(region => removePlace(scope, region.id))
        leave(scope)
        true
      }
    )

  /** A selection in a region that is hidden now goes to the first text of the body. */
  private def leave(scope: TransformScope): Unit =
    val document = scope.document
    if focus(scope).exists(point => document.headId.contains(document.topOf(point.owner))) then
      Flow.firstRunIn(document, document.rootId) match
        case Some(run) => scope.select(RangeSelection.caret(Point.textBefore(run, 0))): Unit
        case None      => scope.clearSelection(): Unit

  def toDevice(scope: TransformScope, key: RegionKey): CommandResult =
    answer(isPage(scope) && DeviceBlocks.toDevice(new PageDraft.Edited(scope), key))

  def toContent(scope: TransformScope, block: NodeId, generator: NodeIdGenerator): CommandResult =
    val document = scope.document
    answer(isPage(scope) && RegionNode.around(document, block).isEmpty && {
      val region =
        RegionBlockNode.empty(generator.nextFor(document), freshKey(document, generator))
      DeviceBlocks.toContent(new PageDraft.Edited(scope), block, region)
    })

  def delete(scope: TransformScope, key: RegionKey): CommandResult =
    val known = places(scope, key)
    answer(known.nonEmpty && {
      note(scope, deleted = Some(key))
      known.foreach(region => removePlace(scope, region.id))
      true
    })

  /** Backspace and Delete in a region, or in a line of the layout, with nothing in it: it goes, and
    * the caret to the text beside it. A region the page had before is not gone for good by that: it
    * is asked about as any other whose place is deleted ([[ReturnedRegions]]).
    */
  def leaveBlank(scope: TransformScope, backward: Boolean): CommandResult =
    val document = scope.document
    val left     = for
      point <- scope.selection.collect {
        case range: RangeSelection if range.isCollapsed => range.focus
      }
      if isPage(scope)
      holder <- RegionPlaces.holderOf(document, point.owner)
      block  <- (point.owner +: document.ancestorsOf(point.owner)).takeWhile(_ != holder).lastOption
      if RegionPlaces.isBlank(document, block)
      siblings = document.childrenOf(holder)
      at       = siblings.indexOf(block)
      before   = siblings.lift(at - 1).flatMap(endOf(document, _))
      behind   = siblings.lift(at + 1).flatMap(startOf(document, _))
      caret <- if backward then before.orElse(behind) else behind.orElse(before)
    yield (block, caret)
    answer(left.exists { (block, caret) =>
      scope.select(RangeSelection.caret(caret)): Unit
      scope.remove(block): Unit
      true
    })

  private def startOf(document: DocumentRead, block: NodeId): Option[Point] =
    Flow.firstRunIn(document, block).map(Point.textBefore(_, 0))

  private def endOf(document: DocumentRead, block: NodeId): Option[Point] =
    Flow.lastRunIn(document, block).flatMap(document.node).collect { case text: TextNode =>
      Point.textBefore(text.id, text.text.length)
    }

  def split(scope: TransformScope, generator: NodeIdGenerator): CommandResult =
    val at = for
      point  <- focus(scope)
      region <- caretRegion(scope).collect { case region: RegionBlockNode => region }
      run    <- Flow
        .runAtOrBefore(scope.document, point)
        .orElse(
          Flow.runAtOrAfter(scope.document, point)
        )
      if scope.document.ancestorsOf(run).contains(region.id)
      block <- (run +: scope.document.ancestorsOf(run)).takeWhile(_ != region.id).lastOption
    yield (point, region, block)
    answer(at.exists { (point, region, block) =>
      val document = scope.document
      val index    = document.indexOfChild(block).get
      val atStart  = isAt(document, point, Flow.firstRunIn(document, block), _ => 0)
      val atEnd    = isAt(document, point, Flow.lastRunIn(document, block), _.length)
      val boundary =
        if atStart then index
        else if atEnd then index + 1
        else
          document.node(block) match
            case Some(_: (ParagraphNode | HeadingNode)) =>
              scope.select(RangeSelection.caret(point)): Unit
              TextEditing.insertParagraph(scope, generator): Unit
              index + 1
            case _ => index + 1
      boundary > 0 && {
        val moving = scope.document.childrenOf(region.id).drop(boundary)
        val second =
          RegionBlockNode.empty(
            generator.nextFor(scope.document),
            freshKey(scope.document, generator)
          )
        val (parent, place) =
          (scope.document.parentOf(region.id).get, scope.document.indexOfChild(region.id).get)
        scope.insert(parent, place + 1, second): Unit
        moving.zipWithIndex.foreach((id, i) => scope.move(id, second.id, i): Unit)
        if moving.isEmpty then fillBlank(scope, second, generator)
        caretIn(scope, second.id)
        true
      }
    })

  private def isAt(
      document: DocumentRead,
      point: Point,
      run: Option[NodeId],
      offset: String => Int
  ): Boolean = (point, run.flatMap(document.node)) match
    case (Point.Text(id, at, _), Some(text: TextNode)) => id == text.id && at == offset(text.text)
    case _                                             => false

  def join(scope: TransformScope): CommandResult =
    val document = scope.document
    val both     = for
      region <- caretRegion(scope).collect { case region: RegionBlockNode => region }
      parent <- document.parentOf(region.id)
      index  <- document.indexOfChild(region.id)
      behind <- document.childrenOf(parent).lift(index + 1)
      next   <- document.node(behind).collect { case next: RegionBlockNode => next }
      if next.key != region.key
    yield (region, next)
    answer(both.exists { (region, next) =>
      val content = Blank.content(document, next)
      val blanks  = region.children.diff(Blank.content(document, region))
      val inBlank =
        focus(scope).exists(point => blanks.exists(document.subtreeOf(_).contains(point.owner)))
      note(scope, joined = Some(RegionJoin(next.key, region.key)))
      content.foreach(id =>
        scope.move(id, region.id, scope.document.childrenOf(region.id).length): Unit
      )
      if content.nonEmpty then
        blanks.foreach(id => scope.remove(id): Unit)
        if inBlank then caretIn(scope, region.id)
      places(scope, next.key).foreach(place => removePlace(scope, place.id))
      true
    })
