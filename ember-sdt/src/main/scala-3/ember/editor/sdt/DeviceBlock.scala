package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.FormatPropertyType

import scala.collection.mutable

/** The mark of a block that belongs to one device (9.2 and 9.4 of the add-ins' plan): it stands in
  * the layout by itself, in no region, and so it says the same in every language. The other device
  * has another one or none. A part of an add-in with settings for each device is such a block.
  *
  * A block without text can be one. A page's rules keep it among the blocks of the layout
  * ([[PageBlocks.layout]]): one that comes into a region divides it.
  */
final case class DeviceBlock() extends FormatProperty:
  def propertyId: PropertyId = DeviceBlock.propertyId

object DeviceBlock extends FormatPropertyType[DeviceBlock]("ember.sdt.device-block/1"):

  override def validate(
      property: DeviceBlock,
      node: FormattedNode,
      document: DocumentRead
  ): Vector[Violation] =
    if canBe(node) then Vector.empty
    else
      Vector(
        Violation.reject(node, "A block with text is content, and not one device's.", document)
      )

  /** Whether a block belongs to its device. */
  def is(node: EditorNode): Boolean = node match
    case block: FormattedNode => block.format.contains(propertyId)
    case _                    => false

  /** The blocks of a page or a layout that belong to its device, in their order. */
  def of(document: DocumentRead): Vector[FormattedNode] = document
    .subtreeOf(document.rootId)
    .iterator
    .flatMap(document.node)
    .collect { case block: FormattedNode if is(block) => block }
    .toVector

  /** The block a region consists of, if [[RegionCommands.ToDevice]] could make it one device's. */
  def in(document: DocumentRead, region: RegionNode): Option[FormattedNode] =
    region.children match
      case Vector(only) if region.kind == RegionKind.Block =>
        document.node(only).collect { case block: FormattedNode if canBe(block) => block }
      case _ => None

  private def canBe(node: FormattedNode): Boolean = node match
    case _: (ElementNode | TextNode) => false
    case _                           => true

  /** A page of another device after an author took a region's block out of the content for theirs:
    * the block stands where the region did, with settings of its own from then on. Where the region
    * is hidden there is none.
    *
    * @param page
    *   the page as [[Regions.compose]] makes it, with the region
    * @param as
    *   the id the block has on the author's page: it gets it here too, if nothing else has it, so
    *   that [[toContent]] finds both again
    */
  def toDevice(page: Document, key: RegionKey, as: NodeId): Either[OperationError, Document] =
    val draft = new PageDraft.Copy(page)
    DeviceBlocks.toDevice(draft, key, Some(as)): Unit
    draft.result

  /** A layout after an author of another device made its block `block` content again: the region
    * `key` has the place of the block with that id. A layout without one stays as it is.
    */
  def toContent(
      layout: Document,
      block: NodeId,
      key: RegionKey
  ): Either[OperationError, Document] =
    val draft = new PageDraft.Copy(layout)
    layout.node(block).filter(is).foreach { _ =>
      val region = NodeNames.short(s"region-${key.value}", mutable.Set.from(layout.ids))
      DeviceBlocks.regionFor(draft, block, RegionBlockNode.empty(region, key))
      draft(Operation.Remove(block))
    }
    draft.result

/** How a block comes out of the content and back into it. */
private[sdt] object DeviceBlocks:

  /** Puts the block of a region into the layout, at every place the region has but a hidden one.
    * The region is gone then.
    */
  def toDevice(draft: PageDraft, key: RegionKey, as: Option[NodeId] = None): Boolean =
    val places = RegionNode.all(draft.document).filter(_.key == key)
    val blocks = places.flatMap(place => DeviceBlock.in(draft.document, place).map(place -> _))
    val can    = places.nonEmpty && blocks.length == places.length
    if can then
      var name = as
      blocks.foreach { (place, block) =>
        if RegionNode.isHidden(place, draft.document) then
          RegionPlaces
            .leftBy(draft.document, place.id)
            .foreach(id => draft(Operation.Remove(id)))
        else
          val parent = draft.document.parentOf(place.id).get
          val index  = draft.document.indexOfChild(place.id).get
          val marked = block.withFormat(block.format + DeviceBlock())
          val free   = name.filter(id => id == block.id || !draft.document.contains(id))
          name = None
          free.filter(_ != block.id) match
            case Some(id) =>
              val twin = NodeNames.rekeyed(draft.document.schema, marked, id)
              draft(Operation.insertLeaf(parent, index, twin))
            case None =>
              draft(Operation.Move(block.id, parent, index))
              draft(Operation.Replace(block.id, marked))
          draft(Operation.Remove(place.id))
          if parent == RegionRestNode.fixedId then leaveRest(draft, index)
      }
    can

  /** What the rest shows up to a block of the layout is arranged now: it goes in front of the rest.
    */
  private def leaveRest(draft: PageDraft, last: Int): Unit =
    val rest = RegionRestNode.fixedId
    draft.document.childrenOf(rest).take(last + 1).foreach { child =>
      val place = draft.document.indexOfChild(rest).get
      draft(Operation.Move(child, draft.document.parentOf(rest).get, place))
    }

  /** Puts an empty region in front of a block of the layout. */
  def regionFor(draft: PageDraft, block: NodeId, region: RegionBlockNode): Unit =
    for
      parent <- draft.document.parentOf(block)
      index  <- draft.document.indexOfChild(block)
    do draft(Operation.insertLeaf(parent, index, region))

  /** Makes a block of the layout the content of a new region in its place. */
  def toContent(draft: PageDraft, block: NodeId, region: RegionBlockNode): Boolean =
    draft.document.node(block) match
      case Some(node: FormattedNode) if DeviceBlock.is(node) =>
        regionFor(draft, block, region)
        draft(Operation.Move(block, region.id, 0))
        draft(Operation.Replace(block, node.withFormat(node.format - DeviceBlock.propertyId)))
        true
      case _ => false
