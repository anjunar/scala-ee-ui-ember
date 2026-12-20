package ember.editor.sdt

import ember.editor.core.*

/** Where a region goes: among the children of `parent`, in front of the one at `index`. A region of
  * blocks stands between blocks, one of text in a line; between blocks it gets a paragraph.
  */
final case class RegionTarget(key: RegionKey, parent: NodeId, index: Int)

object RegionTarget:

  /** The place behind the block with the caret, or behind the region that has it; in front of the
    * rest where the caret is in there, since the layout places nothing in the rest.
    */
  def behind(page: DocumentRead, selection: Option[Selection], key: RegionKey): RegionTarget =
    val found = for
      point <- RegionNode.caretOf(page, selection)
      start = RegionNode.atCaret(page, selection).fold(point.owner)(_.id)
      holder <- RegionPlaces.holderOf(page, start)
      block  <- (start +: page.ancestorsOf(start)).takeWhile(_ != holder).lastOption
      index  <- page.indexOfChild(block)
      if holder != RegionRestNode.fixedId && block != RegionRestNode.fixedId
    yield RegionTarget(key, holder, index + 1)
    found
      .orElse(
        for
          holder <- page.parentOf(RegionRestNode.fixedId)
          index  <- page.indexOfChild(RegionRestNode.fixedId)
        yield RegionTarget(key, holder, index)
      )
      .getOrElse(RegionTarget(key, page.rootId, page.childrenOf(page.rootId).length))

/** Which way a region moves. */
enum RegionMove:
  case Up, Down

object RegionMove:

  /** Whether the region with the caret has a place to go to in this direction. */
  def isPossible(page: DocumentRead, selection: Option[Selection], move: RegionMove): Boolean =
    RegionPlaces.moved(page, selection, move).isDefined

/** What an author does with the regions of a page. All of it but [[Delete]] and [[Join]] arranges
  * this device and leaves the content as it is.
  */
object RegionCommands:

  /** A new region of blocks behind the one with the caret, or behind the caret's block. The caret
    * goes into it.
    */
  val Insert: EditorCommand[Unit] = EditorCommand.unit("sdt.insert-region")

  /** Places a region of the page here. One that stood in the rest or was hidden does no longer; one
    * that has a place gets a second one, with the same content. Not in another region, nor in the
    * rest.
    */
  val Place: EditorCommand[RegionTarget] = EditorCommand.of[RegionTarget]("sdt.place-region")

  /** Moves the caret's region one place up or down on this device: the block it stands in changes
    * places with its neighbour. Passes in the rest, which shows its regions in the order of the
    * content ([[RegionMove.isPossible]]).
    */
  val Move: EditorCommand[RegionMove] = EditorCommand.of[RegionMove]("sdt.move-region")

  /** Takes a region's places out of the layout: it is shown in the rest. */
  val Release: EditorCommand[RegionKey] = EditorCommand.of[RegionKey]("sdt.release-region")

  /** Leaves a region out of this layout. [[Release]] and [[Place]] show it again. */
  val Hide: EditorCommand[RegionKey] = EditorCommand.of[RegionKey]("sdt.hide-region")

  /** Divides the caret's region of blocks at the caret. What is behind it is a new region, which
    * the other devices show in the same place of the text.
    */
  val Split: EditorCommand[Unit] = EditorCommand.unit("sdt.split-region")

  /** Joins the region behind the caret's one to it: the content of both is one region on every
    * device and in every language ([[RegionChanges]]).
    */
  val Join: EditorCommand[Unit] = EditorCommand.unit("sdt.join-regions")

  /** Makes the block a region consists of one of this layout ([[DeviceBlock]]): it stands where the
    * region did and says the same in every language. The region is gone, with the other languages'
    * content of it, and from the other devices: [[DeviceBlock.toDevice]] gives them a block of
    * their own. Passes where the region has text or several blocks.
    */
  val ToDevice: EditorCommand[RegionKey] = EditorCommand.of[RegionKey]("sdt.region-to-device")

  /** Makes a block of this layout content: it is in a region of its own from now on, for every
    * device. [[DeviceBlock.toContent]] does the same where another device had it, too.
    */
  val ToContent: EditorCommand[NodeId] = EditorCommand.of[NodeId]("sdt.block-to-content")

  /** Deletes a region with its content, for every device and every language ([[RegionChanges]]). An
    * editor asks before: no other edit deletes a region, its place may go but the region stays.
    */
  val Delete: EditorCommand[RegionKey] = EditorCommand.of[RegionKey]("sdt.delete-region")

  /** Brings the page in order. Every edit does that by itself but the ones of an input method,
    * whose text stays where it is until it is finished: to dispatch before a page is split.
    */
  val Settle: EditorCommand[Unit] = EditorCommand.unit("sdt.settle")

/** The regions whose place went with the last edit, and that stand in the rest since: what an
  * author deleted on the page without deleting it for all devices and languages. An editor may ask
  * whether that was meant. Pasting such a region again moves it.
  */
final case class ReturnedRegions(keys: Vector[RegionKey], private[sdt] val fresh: Boolean)

object ReturnedRegions extends StateField[ReturnedRegions]:

  val none: ReturnedRegions = ReturnedRegions(Vector.empty, fresh = false)

  val name: String             = "sdt.returned-regions"
  val initial: ReturnedRegions = none

  override val onHistoryRestore: HistoryRestorePolicy = HistoryRestorePolicy.Recompute

  // Until the next change of the document.
  override def reduce(
      current: ReturnedRegions,
      candidate: CommitCandidate
  ): Either[EditorError, ReturnedRegions] =
    Right(
      if current.fresh then current.copy(fresh = false)
      else if candidate.documentChanged then none
      else current
    )

  /** The regions the last change of the session's document sent to the rest. */
  def in(session: EditorSession): Vector[RegionKey] = session.state.fields(ReturnedRegions).keys
