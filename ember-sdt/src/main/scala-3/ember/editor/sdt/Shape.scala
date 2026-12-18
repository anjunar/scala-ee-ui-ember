package ember.editor.sdt

import ember.editor.core.*

/** What a region shows, apart from how its nodes are called: two places of one region have the same
  * shape. Neighbouring runs that look the same count as one, and empty ones not at all.
  */
private[sdt] object Shape:

  private val Nobody = NodeId("ember.sdt.nobody")

  def of(document: DocumentRead, region: RegionNode): Vector[Any] =
    val out     = Vector.newBuilder[Any]
    val text    = new StringBuilder
    var marks   = MarkSet.empty
    def flush() =
      if text.nonEmpty then
        out += (marks -> text.result())
        text.clear()
    def visit(id: NodeId): Unit = document.node(id).foreach {
      case run: TextNode =>
        if run.text.nonEmpty then
          if run.marks != marks then flush()
          marks = run.marks
          text ++= run.text: Unit
      case node =>
        flush()
        out += alone(document, node)
        document.childrenOf(id).foreach(visit)
        flush()
        out += "end"
    }
    Blank.content(document, region).foreach(visit)
    flush()
    out.result()

  /** A node without its name and its children. What it names is told by where that stands. */
  def alone(document: DocumentRead, node: EditorNode): EditorNode =
    val schema   = document.schema
    val pointing = node match
      case reference: NodeReference => reference.withNamedNodes(standing(document, _))
      case other                    => other
    val bare = pointing match
      case element: ElementNode => NodeNames.withChildren(schema, element, Vector.empty)
      case other                => other
    NodeNames.rekeyed(schema, bare, Nobody)

  // The same node of a region has another name at each of the region's places.
  private def standing(document: DocumentRead, id: NodeId): NodeId =
    RegionNode.around(document, id).filter(_ => document.contains(id)) match
      case Some(region) =>
        val nodes = elements(document, region.children.flatMap(document.subtreeOf))
        NodeId(s"${region.key.value}/${nodes.indexOf(id)}")
      case None => id

  /** The nodes without the runs, of which there may be more or fewer for the same text. */
  def elements(document: DocumentRead, ids: Vector[NodeId]): Vector[NodeId] =
    ids.filterNot(id => document.node(id).exists(_.isInstanceOf[TextNode]))

/** Makes one place of a region show what another one does, with as few changes as it takes: nodes
  * that are the same stay, so that a view keeps what it shows of them.
  */
private[sdt] final class Mirror(scope: TransformScope, source: RegionNode, target: RegionNode):

  private val document = scope.document
  private val schema   = document.schema
  private val taken    = document.ids.to(scala.collection.mutable.Set)
  private val names    = scala.collection.mutable.HashMap.empty[NodeId, NodeId]
  private val kept     = scala.collection.mutable.HashSet.empty[NodeId]

  def copy(): Unit =
    pair(source.children, target.children)
    place(source.id, target.id)

  private def alike(left: NodeId, right: NodeId): Boolean =
    (document.node(left), document.node(right)) match
      case (Some(a), Some(b)) =>
        Shape.alone(document, a) == Shape.alone(document, b) && {
          val (as, bs) = (document.childrenOf(left), document.childrenOf(right))
          as.length == bs.length && as.zip(bs).forall(alike(_, _))
        }
      case _ => false

  private def sameKind(left: NodeId, right: NodeId): Boolean =
    (document.node(left), document.node(right)) match
      case (Some(a), Some(b)) => a.getClass == b.getClass
      case _                  => false

  // Which node of the target stands for which one of the source: first what is the same at both
  // ends, then what is of the same kind between them.
  private def pair(sources: Vector[NodeId], targets: Vector[NodeId]): Unit =
    val before       = sources.zip(targets).takeWhile(alike(_, _)).length
    val (left, over) = (sources.drop(before), targets.drop(before))
    val behind       = left.reverse.zip(over.reverse).takeWhile(alike(_, _)).length
    def both(a: Vector[NodeId], b: Vector[NodeId]): Unit = a.zip(b).foreach { (from, to) =>
      names(from) = to
      kept += to
      pair(document.childrenOf(from), document.childrenOf(to))
    }
    both(sources.take(before), targets.take(before))
    both(left.takeRight(behind), over.takeRight(behind))
    val (open, rest) = (left.dropRight(behind), over.dropRight(behind))
    val same         = open.zip(rest).takeWhile(sameKind(_, _)).length
    both(open.take(same), rest.take(same))
    open.drop(same).flatMap(document.subtreeOf).foreach { id =>
      names(id) = NodeNames.short(NodeNames.base(id), taken)
    }

  private def renamed(id: NodeId): EditorNode =
    NodeNames.renamed(schema, document.node(id).get, names.toMap, names.toMap)

  // The other rules look at what changed. They would make of the copy what they did not make of
  // the source, a table that came without its columns for one, and the two would never be the same.
  private def touch(id: NodeId): Unit =
    if !scope.changes.changedNodes(id) then
      scope.document.node(id).foreach(node => scope.replace(id, node): Unit)

  private def place(from: NodeId, to: NodeId): Unit =
    scope.document.childrenOf(to).filterNot(kept).foreach { id =>
      touch(from)
      scope.remove(id): Unit
    }
    document.childrenOf(from).zipWithIndex.foreach { (id, index) =>
      val name = names(id)
      if !kept(name) then
        touch(from)
        document.subtreeOf(id).foreach(touch)
        val inside = document.subtreeOf(id).drop(1).map(renamed).toVector
        scope.insert(to, index, renamed(id), inside): Unit
      else
        val wanted = renamed(id) match
          case element: ElementNode =>
            NodeNames.withChildren(schema, element, scope.document.childrenOf(name))
          case other => other
        if !scope.document.node(name).contains(wanted) then
          touch(id)
          scope.replace(name, wanted): Unit
        place(id, name)
    }
