package ember.editor.documentcontrol

import ember.editor.actions.{DocumentStructure, LevelKind, StructureLevel}
import org.scalajs.dom

import scala.scalajs.js

/** The frames that show what a document is made of ([[DocumentStructure]]).
  *
  *   - The chosen level has a frame with its name, and its parts, the cells of a grid, one without.
  *   - A step of the status bar's path the pointer is on shows where it is.
  *   - With [[DocumentStructure.outlined]] every level has one, an empty cell too, and a click on a
  *     name chooses its level.
  *
  * The frames stay the same elements from one drawing to the next, so that one can be clicked while
  * the document moves.
  */
private[documentcontrol] final class StructureLayer(
    shown: DocumentEditorView,
    structure: DocumentStructure,
    choose: StructureLevel => Unit
) extends ViewLayer(shown, "structure", "ember-structure-layer"):

  import StructureLayer.*

  private final class Frame(val level: StructureLevel):
    val edges: dom.HTMLElement = element("div", "ember-structure-frame")
    edges.setAttribute("data-level", level.kind)
    root.appendChild(edges)

    private var made                  = Option.empty[dom.HTMLElement]
    private var words                 = ""
    private var width                 = 0.0
    def name: Option[dom.HTMLElement] = made

    /** The name's width, which is read once for each name: reading it lays the page out. */
    def room: Double =
      if width == 0 then width = made.fold(0.0)(_.getBoundingClientRect().width)
      width

    def called(next: Option[StructureLevel]): Unit = next match
      case None =>
        made.foreach(root.removeChild(_))
        made = None
        words = ""
        width = 0
      case Some(level) =>
        val text = (level.title +: level.detail.toVector).mkString(" · ")
        val tag  = made.getOrElse {
          // No stop for the keyboard: it chooses levels with Escape and in the path.
          val button = element("button", "ember-structure-name")
          button.setAttribute("type", "button")
          button.setAttribute("tabindex", "-1")
          button.setAttribute("data-level", level.kind)
          button.addEventListener(
            "mousedown",
            ((event: dom.Event) => event.preventDefault()): js.Function1[dom.Event, Unit]
          )
          button.addEventListener(
            "click",
            (
                (_: dom.Event) => if available then choose(latest)
            ): js.Function1[dom.Event, Unit]
          )
          root.appendChild(button)
          made = Some(button)
          button
        }
        if words != text then
          tag.textContent = text
          tag.title = level.subject
          words = text
          width = 0

    var latest: StructureLevel = level

    def look(kind: String): Unit =
      (edges +: made.toVector).foreach(part =>
        if part.getAttribute("data-look") != kind then part.setAttribute("data-look", kind)
      )

    def remove(): Unit =
      called(None)
      root.removeChild(edges)

  private var frames = Map.empty[String, Frame]

  // The elements of the levels: a page has hundreds, and scrolling asks for all of them.
  private var elements = Map.empty[String, dom.Element]

  private def elementOf(level: StructureLevel): Option[dom.Element] =
    level.mark.flatMap { (attribute, value) =>
      elements
        .get(level.key)
        .filter(known => known.isConnected && known.getAttribute(attribute) == value)
        .orElse(Option(surface.querySelector(selector(attribute, value))))
    }

  private var pointed = Option.empty[StructureLevel]

  /** Shows where a level is, or none any more. */
  def point(level: Option[StructureLevel]): Unit =
    if pointed.map(_.key) != level.map(_.key) then
      pointed = level
      redraw()

  // What is drawn and how, each level once: what is nearer to the selection counts.
  private def wanted: Vector[(StructureLevel, Look)] =
    val chosen = structure.path.chosen.filter(_.mark.isDefined)
    val every  =
      (if structure.outlined then structure.all.map(_ -> Look.Outline) else Vector.empty) ++
        chosen.toVector.flatMap(structure.parts).map(_ -> Look.Part) ++
        pointed.map(_ -> Look.Pointed) ++
        chosen.map(_ -> Look.Chosen)
    val looks = every.map((level, look) => level.key -> look).toMap
    every.distinctBy(_._1.key).map((level, _) => level -> looks(level.key)).sortBy(_._2.ordinal)

  protected def draw(): Unit =
    if !editor.editable || session.isDisposed then clear()
    else
      val sight = visible
      cutTo(sight, NameHeight)
      val found = wanted.flatMap((level, look) => elementOf(level).map((level, look, _)))
      elements = found.map((level, _, element) => level.key -> element).toMap
      val boxes = found
        .map((level, look, element) => (level, look, boxOf(level, look, element)))
        .filter((_, _, box) =>
          box.right > sight.left && box.left < sight.right &&
            box.bottom > sight.top && box.top < sight.bottom + NameHeight
        )
      val keys = boxes.map(_._1.key).toSet
      frames.filterNot((key, _) => keys(key)).values.foreach(_.remove())
      frames = frames.filter((key, _) => keys(key))

      // All that is written, then all that is measured, then the places.
      val drawn = boxes.map { (level, look, box) =>
        val frame = frames.getOrElse(level.key, new Frame(level))
        frames += level.key -> frame
        frame.latest = level
        frame.called(Option.when(look.hasName || !isCell(level) && look == Look.Outline)(level))
        frame.look(look.name)
        place(frame.edges, box.left, box.top)
        frame.edges.style.width = s"${box.right - box.left}px"
        frame.edges.style.height = s"${box.bottom - box.top}px"
        (frame, look, box)
      }
      val rooms = drawn.map((frame, _, _) => frame.room)
      // The chosen name keeps its place, the others make way.
      drawn
        .zip(rooms)
        .sortBy((one, _) => -one._2.ordinal)
        .foldLeft(Vector.empty[ViewLayer.Box]) { case (taken, ((frame, look, box), room)) =>
          frame.name.fold(taken) { name =>
            val at = placeOf(frame.level, look, box, room, sight, taken)
            place(name, at.left, at.top)
            taken :+ at
          }
        }: Unit

  // Above its frame, a band's in the space a band mostly begins with; beside a name that is there
  // already, since the levels of a page often begin at one corner.
  private def placeOf(
      level: StructureLevel,
      look: Look,
      box: ViewLayer.Box,
      width: Double,
      sight: ViewLayer.Box,
      taken: Vector[ViewLayer.Box]
  ): ViewLayer.Box =
    val own = if level.kind == LevelKind.Band then box.top else box.top - NameHeight
    // The name of what is chosen stays in sight while its beginning is above it.
    val top =
      if look.hasName && own < sight.top && box.bottom > sight.top + NameHeight then sight.top
      else own
    def at(left: Double, top: Double) =
      ViewLayer.Box(left, top, left + width, top + NameHeight)
    def free(wanted: ViewLayer.Box): ViewLayer.Box =
      taken.find(other =>
        wanted.left < other.right && wanted.right > other.left &&
          wanted.top < other.bottom && wanted.bottom > other.top
      ) match
        case None                                                 => wanted
        case Some(other) if other.right + 2 + width < sight.right =>
          free(at(other.right + 2, wanted.top))
        // No room beside it: below, from the left again.
        case Some(other) => free(at(math.max(box.left, sight.left), other.bottom))
    free(at(math.max(box.left, sight.left), top))

  // The words of a cell begin at its edge: a strong line stands a little outside. What is empty has no height where the
  // cells beside it do not give it any.
  private def boxOf(level: StructureLevel, look: Look, element: dom.Element): ViewLayer.Box =
    val box = element.getBoundingClientRect()
    val out = if look.hasName && level.kind != LevelKind.Band then Outside else 0
    ViewLayer.Box(
      box.left - out,
      box.top - out,
      math.max(box.right, box.left + LeastSize) + out,
      math.max(box.bottom, box.top + LeastSize) + out
    )

  private def isCell(level: StructureLevel): Boolean =
    level.kind == LevelKind.Cell || level.kind == LevelKind.GridCell

  private def clear(): Unit =
    frames.values.foreach(_.remove())
    frames = Map.empty
    elements = Map.empty

  redraw()

private[documentcontrol] object StructureLayer:

  /** How a frame is drawn; of two for one level the later counts. */
  enum Look(val name: String, val hasName: Boolean):
    case Outline extends Look("outline", false)
    case Part    extends Look("part", false)
    case Pointed extends Look("pointed", true)
    case Chosen  extends Look("chosen", true)

  /** The height of a name, in pixels, as the stylesheet has it. */
  val NameHeight: Double = 18

  /** How far outside of its level the frame of the chosen one stands, in pixels. */
  val Outside: Double = 3

  /** What a frame has at least, in pixels. */
  val LeastSize: Double = 10

  def selector(attribute: String, value: String): String =
    s"""[$attribute="${value.replace("\\", "\\\\").replace("\"", "\\\"")}"]"""
