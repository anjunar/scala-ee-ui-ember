package ember.editor.control.client

import ember.editor.control.EditorIsland.View
import ember.editor.core.*

/** Where the author is in a text, for another editor over the same one: in a page that is built
  * again, or after the page has said that the editor is another.
  *
  * The nodes of a document that was read from Markdown have other ids each time, so a place is
  * named by the way to it: `0.2:t5` is before the sixth letter of the third child of the first
  * block.
  */
private[client] final case class AuthorsPlace(
    view: View,
    cursor: Option[(String, String)] = None
):

  def write: String =
    (view.key +: cursor.toVector.flatMap((from, to) => Vector(from, to))).mkString(" ")

  /** Where that is in the Markdown itself. */
  def inSource: Option[(Int, Int)] =
    for
      (from, to) <- cursor if view == View.Source
      start      <- from.toIntOption
      end        <- to.toIntOption
    yield (start, end)

  /** What is selected there, if the document has such a place. */
  def in(document: DocumentRead): Option[Selection] =
    for
      (from, to) <- cursor if view != View.Source
      selection  <-
        if to == AuthorsPlace.Whole then
          AuthorsPlace.node(document, from).map(id => NodeSelection(Set(id)))
        else
          for
            anchor <- AuthorsPlace.point(document, from)
            focus  <- AuthorsPlace.point(document, to)
          yield RangeSelection(anchor, focus)
    yield selection

private[client] object AuthorsPlace:

  /** Stands for the end of a selection that is a node, such as a picture. */
  private val Whole = "*"

  def read(from: String): Option[AuthorsPlace] = from.split(' ').toList match
    case key :: rest =>
      View.read(key).map { view =>
        AuthorsPlace(view, rest match { case List(from, to) => Some((from, to)); case _ => None })
      }
    case Nil => None

  def inSource(start: Int, end: Int): AuthorsPlace =
    AuthorsPlace(View.Source, Some((start.toString, end.toString)))

  /** The way to what is selected. */
  def of(document: DocumentRead, selection: Option[Selection]): Option[(String, String)] =
    selection.flatMap {
      case range: RangeSelection =>
        way(document, range.anchor).zip(way(document, range.focus))
      case NodeSelection(nodes) if nodes.size == 1 => way(document, nodes.head).map(_ -> Whole)
      case _                                       => None
    }

  private def way(document: DocumentRead, node: NodeId): Option[String] =
    def up(node: NodeId, below: List[Int]): Option[List[Int]] =
      if node == document.rootId then Some(below)
      else
        for
          parent <- document.parentOf(node)
          index  <- document.indexOfChild(node)
          way    <- up(parent, index :: below)
        yield way
    up(node, Nil).map(_.mkString("."))

  private def way(document: DocumentRead, point: Point): Option[String] =
    val kind = point match
      case _: Point.Text     => "t"
      case _: Point.Children => "c"
    way(document, point.owner).map(way => s"$way:$kind${point.offset}")

  private def node(document: DocumentRead, way: String): Option[NodeId] =
    way.split('.').filter(_.nonEmpty).foldLeft(Option(document.rootId)) { (found, step) =>
      for
        id    <- found
        index <- step.toIntOption
        child <- document
          .node(id)
          .collect { case element: ElementNode => element.children }
          .flatMap(_.lift(index))
      yield child
    }

  private def point(document: DocumentRead, from: String): Option[Point] =
    from.split(":", 2) match
      case Array(way, at) =>
        for
          id     <- node(document, way)
          offset <- at.drop(1).toIntOption
          point  <- at.take(1) match
            case "t" => Some(Point.textBefore(id, offset))
            case "c" => Some(Point.childrenBefore(id, offset))
            case _   => None
          if point.validateIn(document).isEmpty
        yield point
      case _ => None
