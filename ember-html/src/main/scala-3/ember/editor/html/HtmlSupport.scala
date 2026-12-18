package ember.editor.html

import ember.editor.core.*

/** Registry der semantischen Beschreibungen.
  *
  * Wie [[Schema]] heterogen und ohne oeffentliches `Any`: der Typzeuge ist der Deskriptor des
  * jeweiligen Eintrags.
  */
final class HtmlSupport private (
    val entries: Vector[HtmlSemantics[?]],
    private val refinements: Vector[HtmlRefinement],
    private val layouts: Vector[HtmlLayout]
):

  private def this(entries: Vector[HtmlSemantics[?]]) = this(entries, Vector.empty, Vector.empty)

  /** Die Gestalt eines Knotens, oder `None`, wenn keine Beschreibung registriert ist. */
  def shapeOf(node: EditorNode, profile: RenderProfile): Option[HtmlShape] =
    entries.iterator.map(describe(_, node, profile)).collectFirst { case Some(shape) => shape }

  /** The shape of a node in its document ([[HtmlSemantics.shapeIn]]), or `None` without a
    * description.
    */
  def shapeIn(
      node: EditorNode,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[HtmlShape] =
    entries.iterator
      .map(describeIn(_, node, document, profile))
      .collectFirst { case Some(shape) => shape }
      .map(refine(node, document, profile, _))

  /** `shape`, a description's shape of `node`, with this support's refinements applied in order and
    * its layout after them (C-WL18): what [[shapeIn]] gives, for a view that asked one description
    * itself, as the editor's views do (D-WL200).
    */
  def refine(
      node: EditorNode,
      document: DocumentRead,
      profile: RenderProfile,
      shape: HtmlShape
  ): HtmlShape =
    (refinements.iterator ++ layouts).foldLeft(shape)((shaped, refinement) =>
      refinement.refine(node, document, profile, shaped)
    )

  /** Whether a layout may put elements around children ([[HtmlLayout]]): then whoever shows an
    * element's children asks [[arrange]].
    */
  def arranges: Boolean = layouts.nonEmpty

  /** The children of an element as its HTML holds them: each on its own without a layout. */
  def arrange(
      parent: ElementNode,
      children: Vector[NodeId],
      document: DocumentRead,
      profile: RenderProfile
  ): Vector[HtmlChild] =
    layouts.foldLeft(children.map(HtmlChild.Node(_): HtmlChild))((arranged, layout) =>
      layout.arrange(parent, arranged, document, profile)
    )

  /** Whether the HTML of an opaque element holds what the element holds ([[HtmlLayout.opens]]). */
  def opens(node: OpaqueElementNode): Boolean = layouts.exists(_.opens(node))

  def knows(node: EditorNode): Boolean = shapeOf(node, RenderProfile.Content).isDefined

  def ++(other: HtmlSupport): HtmlSupport =
    new HtmlSupport(
      entries ++ other.entries,
      refinements ++ other.refinements,
      layouts ++ other.layouts
    )

  /** This support with a refinement after its own (docs/WORD-LEVEL-PLAN.md, C-WL18). */
  def refinedBy(refinement: HtmlRefinement): HtmlSupport =
    new HtmlSupport(entries, refinements :+ refinement, layouts)

  /** This support with a page's layout after its own. */
  def laidOutBy(layout: HtmlLayout): HtmlSupport =
    new HtmlSupport(entries, refinements, layouts :+ layout)

  /** This support without a page's layout: for HTML another program reads, a copy to the clipboard
    * for one.
    */
  def withoutLayout: HtmlSupport =
    if layouts.isEmpty then this else new HtmlSupport(entries, refinements, Vector.empty)

  private def describe[N <: EditorNode](
      semantics: HtmlSemantics[N],
      node: EditorNode,
      profile: RenderProfile
  ): Option[HtmlShape] =
    semantics.nodeType.project(node).map(semantics.shapeOf(_, profile))

  private def describeIn[N <: EditorNode](
      semantics: HtmlSemantics[N],
      node: EditorNode,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[HtmlShape] =
    semantics.nodeType.project(node).map(semantics.shapeIn(_, document, profile))

object HtmlSupport:

  val empty: HtmlSupport = new HtmlSupport(Vector.empty)

  def of(entries: HtmlSemantics[?]*): HtmlSupport = new HtmlSupport(entries.toVector)
