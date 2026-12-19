package ember.editor.web

import ember.editor.core.*
import ember.editor.document.DocumentProfile
import ember.editor.format.*
import ember.editor.history.History
import ember.editor.html.{HtmlExport, HtmlFragment}
import ember.editor.image.{ImageNode, MediaReference, MediaUrlPolicy, PositivePixels}
import ember.editor.link.{LinkNode, LinkTarget, LinkUrlPolicy}
import ember.editor.richtext.*
import ember.editor.section.*
import ember.editor.table.{TableCellNode, TableNode, TableRowNode}
import org.scalatest.Assertions.fail

/** A page of the web profile and a session of it.
  *
  * {{{
  * root
  *   [first band: dark, a picture behind it, 60 % of the window, its content in the middle]
  *   h      "Willkommen"
  *   cta    a paragraph whose link is a button
  *   [m1: the main band]
  *   grid   three columns, the middle one twice as wide
  *   p      a paragraph with a text box beside its text
  *   [m2: the footer band, as wide as the window]
  *   foot   "Impressum"
  * }}}
  */
object WebTestKit:

  val options: WebOptions = WebOptions(
    content = Length.pixels(960),
    side = Length.pixels(16),
    pictures = picture =>
      if picture.src.value != "/media/pic.jpg" then Vector.empty
      else Vector(1200, 400).map(width => PictureSize(media(s"/media/pic-$width.webp"), width))
  )

  val profile: DocumentProfile =
    new DocumentProfile(additions = Vector(WebProfile.addition(options)))

  val root: NodeId = NodeId("root")

  def media(path: String) = MediaUrlPolicy.default.unsafe(path)

  def px(value: Int): Length = Length.pixels(value)

  def ids(names: String*): Vector[NodeId] = names.map(NodeId(_)).toVector

  def words(name: String, text: String, marks: MarkSet = MarkSet.empty): TextNode =
    TextNode(NodeId(name), text, marks)

  def paragraph(
      name: String,
      text: String,
      format: FormatSet = FormatSet.empty
  ): Vector[EditorNode] =
    Vector(ParagraphNode(NodeId(name), ids(s"$name-t"), format), words(s"$name-t", text))

  def heading(
      name: String,
      text: String,
      level: HeadingLevel,
      format: FormatSet = FormatSet.empty
  ): Vector[EditorNode] =
    Vector(HeadingNode(NodeId(name), ids(s"$name-t"), level, format), words(s"$name-t", text))

  def cell(name: String, text: String, format: FormatSet = FormatSet.empty): Vector[EditorNode] =
    TableCellNode(NodeId(name), ids(s"$name-p"), header = false, format = format) +: paragraph(
      s"$name-p",
      text
    )

  val dark: Color.Rgb  = Color.rgb(0x102030)
  val light: Color.Rgb = Color.rgb(0xffffff)

  val hero: FormatSet = FormatSet.of(
    BandBackground(
      fill = Some(dark),
      gradient = Some(BandGradient(dark, light, 90)),
      picture = Some(
        BandPicture(MediaReference(media("/media/hero.jpg"), None), PictureFocus.Top, dimmed = 40)
      )
    ),
    BandHeight(BandMeasure.Window(60)),
    BandPadding(top = px(32), bottom = px(48)),
    BandAlignment(BandAlign.Center),
    BandRole(BandPart.Header)
  )

  val mainBand: FormatSet =
    FormatSet.of(
      SectionBreak(SectionStart.Continuous),
      BandRole(BandPart.Main),
      BandPadding(px(64), px(64), px(40), px(40))
    )

  val footer: FormatSet = FormatSet.of(
    SectionBreak(SectionStart.Continuous),
    BandRole(BandPart.Footer),
    BandWidth.full,
    BandSticky(BandEdge.Bottom),
    BandHeight(BandMeasure.Fixed(px(80)))
  )

  val button: ButtonLinks = ButtonLinks(Some(Color.rgb(0x0055aa)), light)

  val page: Vector[EditorNode] =
    Vector(RootNode(root, ids("h", "cta", "m1", "grid", "p", "m2", "foot"))) ++
      heading("h", "Willkommen", HeadingLevel.H1) ++
      Vector(
        ParagraphNode(
          NodeId("cta"),
          ids("cta-t", "link"),
          FormatSet.of(Alignment(Align.Center), button)
        ),
        words("cta-t", "Gleich "),
        LinkNode(
          NodeId("link"),
          ids("link-t"),
          LinkTarget(LinkUrlPolicy.default.unsafe("/kontakt"))
        ),
        words("link-t", "schreiben", MarkSet.of(StandardMarks.Underline)),
        SectionNode(NodeId("m1"), mainBand),
        TableNode(
          NodeId("grid"),
          ids("r0"),
          header = false,
          format = FormatSet
            .of(GridLayout(px(30), px(20)), ColumnWidths(Vector(px(100), px(200), px(100))))
        ),
        TableRowNode(NodeId("r0"), ids("c0", "c1", "c2"))
      ) ++ cell("c0", "Eins") ++
      cell(
        "c1",
        "Zwei",
        FormatSet.of(CellShading(Color.rgb(0xeeeeee)), Corners(px(8)), Shadow(ShadowDepth.Low))
      ) ++
      cell("c2", "Drei", FormatSet.of(CellVerticalAlignment(VerticalAlign.Center))) ++
      Vector(
        ParagraphNode(NodeId("p"), ids("p-t", "box", "pic")),
        words("p-t", "Daneben steht ein Kasten."),
        TextBoxNode(
          NodeId("box"),
          px(240),
          px(90),
          ids("b"),
          FormatSet.of(
            Floating(
              horizontal = FloatAxis(FloatFrom.Column, align = Some(FloatAlign.End)),
              wrap = FloatWrap.Square
            )
          )
        )
      ) ++ paragraph("b", "Im Kasten") ++
      Vector(
        ImageNode(
          NodeId("pic"),
          MediaReference(media("/media/pic.jpg"), None),
          "Ein Bild",
          width = PositivePixels.parse(600),
          height = PositivePixels.parse(400),
          format = FormatSet.of(Corners(px(12)))
        ),
        SectionNode(NodeId("m2"), footer)
      ) ++ paragraph("foot", "Impressum")

  def resolved(history: History, generator: NodeIdGenerator): ResolvedExtensions =
    ExtensionResolver
      .resolve(profile.extensions(generator) :+ history)
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  val schema: Schema = resolved(new History(), NodeIdGenerator.sequential("s")).schema

  /** A document of these nodes, the first of them its root, with the default template and what its
    * first band says.
    */
  def document(
      nodes: Vector[EditorNode] = page,
      first: FormatSet = hero,
      schema: Schema = schema
  ): Document =
    val setup =
      Option.when(first.nonEmpty)(FirstSectionNode(FirstSectionNode.fixedId, first)).toVector
    val template = DefaultTemplate.nodes
    val parts    = (template ++ setup).collect { case part: HeadPartNode => part.id }
    Document
      .build(
        schema,
        root,
        (HeadNode(NodeId("head"), parts) +: nodes) ++ template ++ setup,
        Some(NodeId("head"))
      )
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)

  def session(nodes: Vector[EditorNode] = page, first: FormatSet = hero): EditorSession =
    val extensions = resolved(new History(), NodeIdGenerator.sequential("g"))
    EditorSession
      .create(
        document(nodes, first, extensions.schema),
        extensions,
        extensions.sessionConfig(errorSink = error => fail(error.render))
      )
      .fold(error => fail(error.toString), identity)

  def html(of: DocumentRead = document()): String =
    HtmlExport.render(of, profile.html).getOrElse(fail("a node without a shape"))

  /** The elements of a page's HTML, root's children first, each with the tag and style of its own.
    */
  def elements(of: DocumentRead = document()): Vector[HtmlFragment.Element] =
    def all(fragment: HtmlFragment): Vector[HtmlFragment.Element] = fragment match
      case element: HtmlFragment.Element => element +: element.children.flatMap(all)
      case _                             => Vector.empty
    HtmlExport.fragments(of, profile.html).getOrElse(fail("a node without a shape")).flatMap(all)

  def caret(session: EditorSession, run: String, offset: Int = 0): Unit =
    session
      .update(_.select(RangeSelection.caret(Point.textBefore(NodeId(run), offset))): Unit)
      .fold(error => fail(error.render), _ => ())

  def exec[A](session: EditorSession, command: EditorCommand[A], payload: A): CommandResult =
    session.dispatch(command, payload).fold(error => fail(error.render), _.result)

  /** The bands of a document: what stands in each, its blocks by their text. */
  def bands(of: DocumentRead): Vector[String] =
    Sections.of(of).map(_.blocks.map(textOf(of, _)).mkString(" | "))

  def textOf(of: DocumentRead, id: NodeId): String =
    of.subtreeOf(id).flatMap(of.node).collect { case text: TextNode => text.text }.mkString
