package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.richtext.ParagraphNode

import scala.collection.mutable

/** A page from its layout and its content, and back.
  *
  * The layout is a document with empty regions and one place for the rest; there is one for each
  * kind of device. The content is the regions of one language, in the order in which a reader gets
  * them where no layout says otherwise. The two functions undo each other:
  *
  * {{{
  * Regions.compose(layout, content).flatMap(Regions.split) == Right((layout, content))
  * }}}
  *
  * This holds for content as [[split]] gives it, whose ids are [[normalized]], with one exception:
  * where the layout has another numbering definition of the same name than the content, the page
  * has the layout's, and so has the content from then on.
  */
object Regions:

  /** The page to edit: every region of the content is in it, the hidden ones in its head. A region
    * without content has an empty paragraph or an empty text to write in, and a page without any
    * region gets a first one in its rest; neither is content until somebody writes there.
    */
  def compose(layout: Document, content: Vector[Region]): Either[SdtError, Document] =
    build(layout, content, editing = true)

  /** The page to show: without the hidden regions, without the empty lines that are in a layout for
    * its author to write in, and without what [[split]] needs.
    */
  def display(layout: Document, content: Vector[Region]): Either[SdtError, Document] =
    build(withoutLines(layout), content, editing = false)

  /** The layout and the content of a page.
    *
    *   - A region that was in the content keeps its place there. A new one comes after the region
    *     before it on the page.
    *   - Regions of the rest that changed their order on the page change it in the content.
    *   - A region that is nowhere on the page any more is not in the content any more.
    *   - A region the layout places and the content does not have stays out of the content while it
    *     is empty.
    *
    * Text outside of the regions is refused, as it would belong to no language. An editor with the
    * module's rules has none ([[SdtExtension]]).
    */
  def split(page: Document): Either[SdtError, (Document, Vector[Region])] =
    for
      rest <- restOf(page)
      _    <- inRegions(page, rest)
      _    <- noFreeText(page)
      places = RegionNode.all(page)
      content <- contentOf(page, places)
      layout  <- layoutOf(page, rest, places)
    yield (layout, content)

  /** What the author of a page did to its regions that the other languages and the other devices
    * have to follow.
    */
  def changes(page: Document): RegionChanges =
    ComposedNode.of(page).fold(RegionChanges.none) { note =>
      val here   = RegionNode.all(page).map(_.key).toSet
      val joined = note.joined.filterNot(join => here(join.from))
      val others = joined.map(_.from).toSet
      RegionChanges(
        joined,
        (note.order ++ note.deleted).distinct.filterNot(key => here(key) || others(key))
      )
    }

  /** The keys of a page's content, in its order. */
  def order(page: Document): Vector[RegionKey] = orderOf(page, RegionNode.all(page))

  /** The text of a layout or a page that stands in no region. */
  def freeText(document: DocumentRead): Vector[NodeId] =
    val found                   = Vector.newBuilder[NodeId]
    def visit(id: NodeId): Unit = document.node(id) match
      case Some(_: RegionNode)                        => ()
      case Some(text: TextNode) if text.text.nonEmpty => found += id
      case Some(element: ElementNode)                 => element.children.foreach(visit)
      case _                                          => ()
    visit(document.rootId)
    found.result()

  private def noFreeText(document: Document): Either[SdtError, Unit] =
    val found = freeText(document)
    if found.isEmpty then Right(()) else Left(SdtError.FreeText(found))

  /** The content with ids that are short and different in all its regions, as [[split]] gives it. A
    * node that names another one names it still: one of its own region if this has the id, else the
    * first in the content's order.
    */
  def normalized(content: Vector[Region]): Vector[Region] =
    val taken     = mutable.Set.from(Region.reserved)
    val names     = content.map(region => NodeNames.short(region.nodes.map(_.id), taken))
    val elsewhere = firstNames(names)
    content.zip(names).map { (region, names) =>
      Region
        .of(region.key, region.kind, region.content, region.tops, names, elsewhere ++ names)
        .fold(error => throw EditorContractViolation(error.render), identity)
    }

  // Where an id is in several regions, the first one's counts.
  private def firstNames(names: Vector[Map[NodeId, NodeId]]): Map[NodeId, NodeId] =
    names.foldRight(Map.empty[NodeId, NodeId])((next, others) => others ++ next)

  // ---------------------------------------------------------------------------------------------
  // Compose
  // ---------------------------------------------------------------------------------------------

  private def build(
      layout: Document,
      content: Vector[Region],
      editing: Boolean
  ): Either[SdtError, Document] =
    for
      head <- layout.headId.flatMap(layout.node).toRight(SdtError.NoHead)
      rest <- restOf(layout)
      places = RegionNode.all(layout)
      _       <- isLayout(layout, rest, places)
      _       <- noFreeText(layout)
      regions <- byKey(content)
      _       <- sameKinds(places, regions)
      page    <- fill(
        layout,
        head,
        rest,
        places.filter(place => editing || !RegionNode.isHidden(place, layout)),
        content.filterNot(region => places.exists(_.key == region.key)),
        content,
        editing
      )
    yield page

  // A cell keeps one, as it has to have a block.
  private def withoutLines(layout: Document): Document =
    val lines = layout
      .subtreeOf(layout.rootId)
      .flatMap(layout.node)
      .collect { case line: ParagraphNode if Blank.isLine(layout, line) => line.id }
      .toVector
      .groupBy(layout.parentOf)
      .toVector
      .collect {
        case (Some(holder), lines) if RegionPlaces.isHolder(layout, holder) =>
          if lines.length == layout.childrenOf(holder).length then lines.tail else lines
      }
      .flatten
    layout.applyAll(lines.map(Operation.Remove(_))).fold(_ => layout, _.document)

  private def restOf(document: Document): Either[SdtError, RegionRestNode] =
    document
      .node(RegionRestNode.fixedId)
      .collect { case rest: RegionRestNode => rest }
      .toRight(SdtError.NoRest)

  private def isLayout(
      layout: Document,
      rest: RegionRestNode,
      places: Vector[RegionNode]
  ): Either[SdtError, Unit] =
    (rest +: places)
      .collectFirst { case element if element.children.nonEmpty => element.id }
      .orElse(layout.node(ComposedNode.fixedId).map(_.id))
      .map(SdtError.NotALayout(_))
      .toLeft(())

  private def byKey(content: Vector[Region]): Either[SdtError, Map[RegionKey, Region]] =
    val regions = content.map(region => region.key -> region).toMap
    if regions.size == content.size then Right(regions)
    else
      val twice = content.map(_.key).groupBy(identity).collect {
        case (key, places) if places.size > 1 => key
      }
      Left(SdtError.DuplicateRegion(twice.min))

  private def sameKinds(
      places: Vector[RegionNode],
      regions: Map[RegionKey, Region]
  ): Either[SdtError, Unit] =
    places
      .flatMap(place => regions.get(place.key).map(place -> _))
      .collectFirst {
        case (place, region) if place.kind != region.kind =>
          SdtError.OtherKind(place.key, place.kind, region.kind)
      }
      .toLeft(())

  // A region's content at one place of the page.
  private final case class Filling(region: Region, names: Map[NodeId, NodeId])

  private def fill(
      layout: Document,
      head: EditorNode,
      rest: RegionRestNode,
      places: Vector[RegionNode],
      unplaced: Vector[Region],
      content: Vector[Region],
      editing: Boolean
  ): Either[SdtError, Document] =
    val regions = content.map(region => region.key -> region).toMap
    val shown   = places.flatMap(place => regions.get(place.key).map(place -> _))
    val used    = (shown.map(_._2) ++ unplaced).distinct
    // An id somebody names and nobody has stays free: no node may come to it by accident.
    val known   = used.iterator.flatMap(_.nodes).map(_.id).toSet ++ layout.ids
    val missing = used.iterator.flatMap(namedIn).filterNot(known)
    val sheet   = Numberings.sheetOf(layout)
    val brought = broughtTo(layout, used)
    val taken   = mutable.Set.from(
      layout.ids ++ missing ++ brought.iterator.map(_.id) ++
        Iterator(NumberingSheetNode.fixedId, ComposedNode.fixedId)
    )

    // The rest's own nodes first, so that their ids depend on the keys alone.
    val frames = unplaced.map { region =>
      val place = NodeNames.short(s"region-${region.key.value}", taken)
      region.kind match
        case RegionKind.Block  => (region, RegionBlockNode.empty(place, region.key), None)
        case RegionKind.Inline =>
          val line = NodeNames.short(s"line-${region.key.value}", taken)
          (
            region,
            RegionInlineNode.empty(place, region.key),
            Some(ParagraphNode(line, Vector(place)))
          )
    }

    val fillings: Vector[(RegionNode, Filling)] =
      (shown ++ frames.map((region, place, _) => place -> region)).map { (place, region) =>
        place -> Filling(region, NodeNames.kept(region.nodes.map(_.id), taken))
      }
    // Where a region stands twice, the others name the nodes of its first place.
    val elsewhere = firstNames(
      content.flatMap(region => fillings.map(_._2).find(_.region.key == region.key)).map(_.names)
    )

    // A page with no region that can be seen has nowhere to begin.
    val first =
      Option.when(editing && !places.exists(!RegionNode.isHidden(_, layout)) && frames.isEmpty) {
        RegionBlockNode.empty(
          NodeNames.short("region-text", taken),
          Blank.freeKey((layout.nodes.collect { case region: RegionNode => region.key }).toSet)
        )
      }

    val filled =
      fillings.filterNot(_._2.region.isEmpty).flatMap { case (place, Filling(region, names)) =>
        val references = elsewhere ++ names
        NodeNames.withChildren(layout.schema, place, region.tops.map(names)) +:
          region.nodes.map(NodeNames.renamed(layout.schema, _, names, references))
      }
    val blanks =
      if !editing then Vector.empty
      else
        val full = filled.iterator.map(_.id).toSet
        (places.filterNot(RegionNode.isHidden(_, layout)) ++ frames.map(_._2) ++ first)
          .filterNot(place => full(place.id))
          .flatMap(Blank.filled(layout.schema, _, NodeNames.short(_, taken)))
    val lines    = frames.flatMap(_._3)
    val children =
      frames.map((_, place, line) => line.fold(place.id)(_.id)) ++ first.map(_.id)
    // Without an editor's blanks, the rest's empty regions are only their places.
    val bare = frames.map(_._2).filterNot(place => (filled ++ blanks).exists(_.id == place.id))

    val note = Option.when(editing)(
      ComposedNode(
        ComposedNode.fixedId,
        content.map(_.key),
        sheet.map(_.children.flatMap(NumberingDefinitionNode.definitionIdOf))
      )
    )
    val numbering = Option.when(brought.nonEmpty)(
      NumberingSheetNode(
        NumberingSheetNode.fixedId,
        sheet.fold(Vector.empty)(_.children) ++ brought.map(_.id)
      )
    )
    val hidden = Option
      .when(!editing)(layout.node(HiddenRegionsNode.fixedId))
      .flatten
      .iterator
      .flatMap(node => layout.subtreeOf(node.id))
      .toSet
    val parts = layout.childrenOf(head.id).filterNot(hidden) ++
      numbering.filter(_ => sheet.isEmpty).map(_.id) ++ note.map(_.id)

    val changed = filled ++ blanks ++ bare ++ lines ++ brought ++ numbering ++ note :+
      rest.copy(children = children) :+
      HeadNode(head.id, parts)
    val replaced = changed.iterator.map(_.id).toSet
    Document
      .build(
        layout.schema,
        layout.rootId,
        layout.nodes.filterNot(node => replaced(node.id) || hidden(node.id)).toVector ++ changed,
        Some(head.id)
      )
      .left
      .map(SdtError.Invalid(_))

  private def namedIn(region: Region): Iterator[NodeId] =
    region.nodes.iterator.flatMap(NodeNames.namedBy)

  // The definitions the content needs and the layout does not have: by name, the layout's counts.
  private def broughtTo(
      layout: Document,
      regions: Vector[Region]
  ): Vector[NumberingDefinitionNode] =
    regions
      .flatMap(region => Numberings.sheetOf(region.content).map(region.content -> _))
      .flatMap((content, sheet) => sheet.children.flatMap(content.node))
      .collect { case definition: NumberingDefinitionNode => definition }
      .distinctBy(_.id)
      .filterNot(definition => layout.contains(definition.id))

  // ---------------------------------------------------------------------------------------------
  // Split
  // ---------------------------------------------------------------------------------------------

  // The rest holds regions, those of text in a paragraph of their own, and nothing else.
  private def inRegions(page: Document, rest: RegionRestNode): Either[SdtError, Unit] =
    val free = rest.children.flatMap(page.node).collect {
      case node if regionIn(page, node).isEmpty => node.id
    }
    if free.isEmpty then Right(()) else Left(SdtError.NotInARegion(free))

  private def regionIn(page: Document, child: EditorNode): Option[RegionNode] = child match
    case region: RegionBlockNode => Some(region)
    case line: ParagraphNode     =>
      line.children.flatMap(page.node) match
        case Vector(region: RegionInlineNode) => Some(region)
        case _                                => None
    case _ => None

  private def contentOf(
      page: Document,
      places: Vector[RegionNode]
  ): Either[SdtError, Vector[Region]] =
    val byKey = places.groupBy(_.key)
    val order = orderOf(page, places)
    val taken = mutable.Set.from(Region.reserved)
    val names = order.map { key =>
      key -> NodeNames.short(Blank.content(page, byKey(key).head).flatMap(page.subtreeOf), taken)
    }.toMap
    // At its other places a region has the same nodes under other ids.
    def elements(place: RegionNode) =
      Shape.elements(page, Blank.content(page, place).flatMap(page.subtreeOf))
    val others = for
      key <- order
      first = elements(byKey(key).head).map(names(key))
      place <- byKey(key).drop(1)
      pair  <- elements(place).zip(first)
    yield pair
    val references = names.values.foldLeft(others.toMap)(_ ++ _)
    val read       = order.map { key =>
      val place = byKey(key).head
      Region.of(key, place.kind, page, Blank.content(page, place), names(key), references)
    }
    for
      _       <- sameContent(page, byKey)
      regions <- read.collectFirst { case Left(error) => error }.toLeft(read.flatMap(_.toOption))
    yield regions

  private def sameContent(
      page: Document,
      byKey: Map[RegionKey, Vector[RegionNode]]
  ): Either[SdtError, Unit] =
    byKey
      .collect {
        case (key, places)
            if places.length > 1 &&
              places.map(place => place.kind -> Shape.of(page, place)).distinct.length > 1 =>
          key
      }
      .minOption
      .map(SdtError.DifferentContent(_))
      .toLeft(())

  private def restKeys(page: Document): Vector[RegionKey] =
    page
      .childrenOf(RegionRestNode.fixedId)
      .flatMap(page.node)
      .flatMap(regionIn(page, _))
      .map(_.key)

  // The keys of the content, in its order.
  private def orderOf(page: Document, places: Vector[RegionNode]): Vector[RegionKey] =
    val onPage = places.map(_.key).distinct
    val before = ComposedNode.of(page).fold(Vector.empty)(_.order)
    val kept   = before.filter(onPage.contains)
    // The regions of the rest share their places in the order, in the sequence they have now.
    val moving   = restKeys(page).filter(kept.contains).distinct
    val sequence = moving.iterator
    val old      = kept.map(key => if moving.contains(key) then sequence.next() else key)
    val filled   = places.iterator.filter(Blank.content(page, _).nonEmpty).map(_.key).toSet
    val news     = onPage.filter(key => filled(key) && !old.contains(key))
    news.foldLeft(old) { (order, key) =>
      onPage.take(onPage.indexOf(key)).reverseIterator.find(order.contains) match
        case None              => key +: order
        case Some(predecessor) => order.patch(order.indexOf(predecessor) + 1, Vector(key), 0)
    }

  private def layoutOf(
      page: Document,
      rest: RegionRestNode,
      places: Vector[RegionNode]
  ): Either[SdtError, Document] =
    val content = places.iterator.flatMap(_.children).flatMap(page.subtreeOf).toSet
    val inRest  = rest.children.iterator.flatMap(page.subtreeOf).toSet
    val note    = ComposedNode.of(page)
    val own     = page.nodes
      .filterNot(node => content(node.id) || inRest(node.id) || note.exists(_.id == node.id))
      .toVector

    // A definition is the layout's if it had it or names it. Without a note it had them all.
    val sheet     = Numberings.sheetOf(page)
    val named     = Numberings.named(page, own.filterNot(_.isInstanceOf[NumberingDefinitionNode]))
    val numbering = sheet.map { sheet =>
      val had = note.fold(sheet.children)(
        _.numberings.getOrElse(Vector.empty).map(NumberingDefinitionNode.nodeIdOf)
      )
      sheet.copy(children =
        sheet.children.filter(id => had.contains(id) || named.exists(_.id == id))
      )
    }
    val noSheet = numbering.exists(_.children.isEmpty) && note.exists(_.numberings.isEmpty)
    val dropped = sheet.iterator.flatMap(_.children).toSet -- numbering.iterator.flatMap(_.children)
    val gone    = dropped ++ note.map(_.id) ++
      Option.when(noSheet)(NumberingSheetNode.fixedId)

    val nodes = own.filterNot(node => gone(node.id)).map {
      case _: RegionRestNode  => RegionRestNode.empty
      case region: RegionNode =>
        NodeNames.withChildren(page.schema, region, Vector.empty)
      case _: NumberingSheetNode => numbering.get
      case head: HeadNode        => head.copy(children = head.children.filterNot(gone))
      case other                 => other
    }
    Document.build(page.schema, page.rootId, nodes, page.headId).left.map(SdtError.Invalid(_))
