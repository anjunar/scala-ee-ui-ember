package ember.editor.ui

import com.anjunar.scalaee.ui.component.AbstractComponent
import ember.editor.core.*
import ember.editor.html.*

import scala.collection.mutable

/** The views of an element's children, keyed on their nodes: what the projection orders, fills and
  * empties. The groups of one projection are all plain or all arranged.
  */
private[ui] sealed trait ChildGroup:

  /** The component the element's view holds. */
  def component: AbstractComponent

  def setItems(nodes: Vector[EditorNode]): Unit

  def componentFor(id: NodeId): Option[AbstractComponent]

  /** Moves a node's view into another group, which keeps it. */
  def transferTo(id: NodeId, destination: ChildGroup, index: Int): Unit

/** The children as the element's own. */
private[ui] final class PlainChildren(
    initial: Vector[EditorNode],
    create: EditorNode => AbstractComponent,
    update: (AbstractComponent, EditorNode) => Unit
) extends ChildGroup:

  private val children =
    new KeyedChildren[NodeId, EditorNode, AbstractComponent](initial, _.id, create, update)

  def component: AbstractComponent = children

  def setItems(nodes: Vector[EditorNode]): Unit = children.setItems(nodes)

  def componentFor(id: NodeId): Option[AbstractComponent] = children.componentFor(id)

  def transferTo(id: NodeId, destination: ChildGroup, index: Int): Unit = destination match
    case other: PlainChildren => children.transferTo(id, other.children, index)
    case _ => throw EditorContractViolation("A view moves between groups of one kind.")

/** What a list of [[ArrangedChildren]] holds: a node, or an element around some. */
private enum ArrangedItem:
  case Shown(node: EditorNode)
  case Around(group: HtmlChild.Group)

  /** What tells the items of one node apart, also those in other elements: a list of
    * [[ArrangedChildren]] is found by it. An element of another tag is another element.
    */
  def key: String = this match
    case Shown(node)   => ArrangedItem.keyOf(node.id)
    case Around(group) =>
      s"group ${(group.shape.tag +: group.shape.inner).mkString(">")} ${group.key}"

private object ArrangedItem:
  def keyOf(id: NodeId): String = s"node ${id.value}"

/** The children with elements around some of them, as a page's layout says ([[HtmlLayout]], 3.6).
  *
  * Each element holds its children in a [[KeyedChildren]] of its own, and so a node that comes to
  * stand in another element keeps its view: the view moves from the one list to the other. A new
  * element is mounted empty before anything moves into it, and one that nothing is left for goes
  * last.
  */
private[ui] final class ArrangedChildren(
    initial: Vector[EditorNode],
    layout: Vector[EditorNode] => Vector[HtmlChild],
    create: EditorNode => AbstractComponent,
    update: (AbstractComponent, EditorNode) => Unit
) extends ChildGroup:

  private type Level = KeyedChildren[String, ArrangedItem, AbstractComponent]

  // The list of each element by the element's key, the parent's own first, and what each holds.
  private val levels = mutable.LinkedHashMap.empty[String, Level]
  private val held   = mutable.HashMap.empty[String, Vector[ArrangedItem]]

  // What is shown, and until the first view is mounted the nodes of it, so that each element is built with its children.
  private var shown                             = arrange(initial)
  private var building: Map[NodeId, EditorNode] = byId(initial)
  private val top: Level = level(ArrangedChildren.Top, items(shown, building))

  def component: AbstractComponent = top

  def componentFor(id: NodeId): Option[AbstractComponent] =
    val key = ArrangedItem.keyOf(id)
    levels.valuesIterator.flatMap(_.componentFor(key)).nextOption()

  def setItems(nodes: Vector[EditorNode]): Unit = bring(nodes, arrange(nodes))

  /** Brings the elements up to date where they stand or look otherwise than shown. */
  def arrangeAgain(nodes: Vector[EditorNode]): Unit =
    val wanted = arrange(nodes)
    if wanted != shown then bring(nodes, wanted)

  def transferTo(id: NodeId, destination: ChildGroup, index: Int): Unit = destination match
    case other: ArrangedChildren =>
      val key = ArrangedItem.keyOf(id)
      holderOf(key).foreach { from =>
        val room = other.held(ArrangedChildren.Top).length
        levels(from).transferTo(key, other.top, math.min(index, room))
        val (moved, rest) = held(from).partition(_.key == key)
        held.update(from, rest)
        other.held.update(ArrangedChildren.Top, other.held(ArrangedChildren.Top) ++ moved)
      }
    case _ => throw EditorContractViolation("A view moves between groups of one kind.")

  private def arrange(nodes: Vector[EditorNode]): Vector[HtmlChild] =
    val children                                      = layout(nodes)
    def keys(held: Vector[HtmlChild]): Vector[String] = held.flatMap {
      case group: HtmlChild.Group => ArrangedItem.Around(group).key +: keys(group.children)
      case _: HtmlChild.Node      => Vector.empty
    }
    val named = keys(children)
    if named.distinct.length != named.length then
      throw EditorContractViolation(
        named
          .diff(named.distinct)
          .distinct
          .mkString(
            "The layout has several elements of one key among the children of a node: ",
            ", ",
            "."
          )
      )
    children

  private def byId(nodes: Vector[EditorNode]) = nodes.map(node => node.id -> node).toMap

  private def items(
      children: Vector[HtmlChild],
      nodes: Map[NodeId, EditorNode]
  ): Vector[ArrangedItem] =
    children.flatMap {
      case HtmlChild.Node(id)     => nodes.get(id).map(ArrangedItem.Shown(_))
      case group: HtmlChild.Group => Some(ArrangedItem.Around(group))
    }

  private def holderOf(key: String): Option[String] =
    levels.iterator.collectFirst { case (level, list) if list.componentFor(key).isDefined => level }

  private def level(key: String, values: Vector[ArrangedItem]): Level =
    val made: Level = new KeyedChildren(values, _.key, build, refresh)
    levels.update(key, made)
    held.update(key, values)
    made

  private def build(item: ArrangedItem): AbstractComponent = item match
    case ArrangedItem.Shown(node)   => create(node)
    case ArrangedItem.Around(group) =>
      val element = new ContainerElement(group.shape.tag)
      element.setInner(group.shape.inner)
      look(element, group)
      element.attach(
        level(item.key, if building.isEmpty then Vector.empty else items(group.children, building))
      )
      element

  private def refresh(component: AbstractComponent, item: ArrangedItem): Unit =
    (component, item) match
      case (_, ArrangedItem.Shown(node))                           => update(component, node)
      case (element: ContainerElement, ArrangedItem.Around(group)) => look(element, group)
      case _                                                       => ()

  private def look(element: ContainerElement, group: HtmlChild.Group): Unit =
    element.setAttributes(group.shape.attributes)
    element.setPresentation(group.shape.presentation)

  private def bring(nodes: Vector[EditorNode], wanted: Vector[HtmlChild]): Unit =
    val known = byId(nodes)
    shown = wanted
    if !top.isBound then
      building = known
      held.update(ArrangedChildren.Top, items(wanted, known))
      top.setItems(items(wanted, known))
    else
      building = Map.empty

      // What each list is to hold, a list before those below it.
      val targets = mutable.LinkedHashMap.empty[String, Vector[ArrangedItem]]
      def plan(key: String, children: Vector[HtmlChild]): Unit =
        val list = items(children, known)
        targets.update(key, list)
        list.foreach {
          case item @ ArrangedItem.Around(group) => plan(item.key, group.children)
          case _                                 => ()
        }
      plan(ArrangedChildren.Top, wanted)

      targets.foreach { (key, list) =>
        val fresh = list.filter {
          case item: ArrangedItem.Around => !levels.contains(item.key)
          case _                         => false
        }
        if fresh.nonEmpty then put(key, held(key) ++ fresh)
      }
      targets.foreach { (key, list) =>
        list.foreach { item =>
          holderOf(item.key).filter(_ != key).foreach { from =>
            levels(from).transferTo(item.key, levels(key), held(key).length)
            val (moved, rest) = held(from).partition(_.key == item.key)
            held.update(from, rest)
            held.update(key, held(key) ++ moved)
          }
        }
      }
      targets.foreach(put)
      levels.keysIterator.filterNot(targets.contains).toVector.foreach { key =>
        levels.remove(key)
        held.remove(key)
      }

  private def put(key: String, list: Vector[ArrangedItem]): Unit =
    levels(key).setItems(list)
    held.update(key, list)

private object ArrangedChildren:

  /** The key of the parent's own list. */
  val Top: String = ""
