package ember.editor.island.client

import ember.editor.core.*
import ember.editor.field.{MailMergeNode, MergeData}
import ember.editor.format.ThemeNode
import ember.editor.island.{PageWriting, Setup}
import ember.editor.review.{EditingRestriction, ProtectionNode}

/** What the editor puts into the head of the document for itself: the lock of the layout for an
  * author who only writes, the record whose values the merge fields show, and the site's colours
  * and fonts. The page never sees any of it, unless the author changed it: a design is the page's.
  *
  * @param site
  *   the site's colours and fonts, where the page says where they are
  */
private[client] final class PageHead(setup: Setup, site: Option[ThemeNode]):

  private var mine    = Set.empty[NodeId]
  private var brought = Option.empty[NodeId]
  private var before  = Option.empty[ThemeNode]
  private var offered = Option.empty[ThemeNode]

  private val lock = Option.when(setup.writing == PageWriting.Content)(
    ProtectionNode(ProtectionNode.fixedId, EditingRestriction.Forms, enforced = true)
  )

  private val record =
    val known = setup.fields.flatMap(field => field.value.map(field.name -> _))
    Option.when(setup.format.fields && known.nonEmpty)(
      MailMergeNode(
        MailMergeNode.fixedId,
        MergeData(known.map(_._1), Vector(known.map(_._2))),
        preview = Some(0)
      )
    )

  /** The document as the author gets it. */
  def dressed(document: Document): Either[String, Document] =
    // What the document says of these itself stays.
    val parts = (lock ++ record).toVector.filterNot(part => document.contains(part.id))
    mine = parts.map(_.id).toSet
    val offers = site.isDefined && setup.format.web.isDefined
    val based  =
      if document.headId.isEmpty && (parts.nonEmpty || offers) then
        val head = NodeIdGenerator.random("h").next(document.contains)
        brought = Some(head)
        build(document, document.nodes.toVector :+ HeadNode(head, Vector.empty), Some(head))
      else Right(document)
    for
      headed <- based
      filled <-
        if parts.isEmpty then Right(headed) else withHead(headed, _ ++ parts.map(_.id), parts)
      coloured <- site.filter(_ => offers) match
        case None       => Right(filled)
        case Some(site) =>
          // A design has colours of its own; the browser of a visitor loads the site's fonts only.
          before = ThemeNode.of(document)
          val theme = before.fold(site)(_.copy(fonts = site.fonts)).copy(id = ThemeNode.fixedId)
          offered = Some(theme)
          ThemeNode.put(filled, Some(theme)).left.map(told)
    yield coloured

  /** The document as the page gets it. */
  def bare(document: Document): Document =
    val theme = ThemeNode.of(document)
    val own   =
      if offered.isEmpty then theme
      else if theme == offered then before
      else
        theme.map(theme =>
          if offered.exists(_.fonts == theme.fonts) then
            theme.copy(fonts = before.fold(Vector.empty)(_.fonts))
          else theme
        )
    val result = for
      plain <- ThemeNode.put(document, own).left.map(told)
      left  <-
        if mine.isEmpty then Right(plain) else withHead(plain, _.filterNot(mine), Vector.empty)
      whole <- brought.filter(head => left.childrenOf(head).isEmpty) match
        case Some(head) => build(left, left.nodes.toVector.filterNot(_.id == head), None)
        case None       => Right(left)
    yield whole
    result.fold(problem => throw EditorContractViolation(problem), identity)

  /** The document with other parts in its head; one that is in it no more is gone. */
  private def withHead(
      document: Document,
      change: Vector[NodeId] => Vector[NodeId],
      added: Vector[EditorNode]
  ): Either[String, Document] = document.headId match
    case None       => Right(document)
    case Some(head) =>
      val children = document.childrenOf(head)
      val after    = change(children)
      val gone     = children.toSet -- after
      val rest     = document.nodes.toVector.filterNot(node => node.id == head || gone(node.id))
      build(document, (rest :+ HeadNode(head, after)) ++ added, Some(head))

  private def build(
      like: Document,
      nodes: Vector[EditorNode],
      head: Option[NodeId]
  ): Either[String, Document] =
    Document.build(like.schema, like.rootId, nodes, head).left.map(told)

  private def told(violations: Vector[Violation]): String =
    violations.map(_.render).mkString("; ")
