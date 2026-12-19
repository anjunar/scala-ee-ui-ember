package ember.editor.integration

import com.anjunar.scalaee.ui.browser.{HydratingRoot, UiBrowser}
import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.html.ElementComponent
import com.anjunar.scalaee.ui.ssr.{SsrRoot, UiServer}
import ember.editor.actions.{ActionText, DocumentViewOption, RibbonOptions}
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, DocumentViews}
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.format.*
import ember.editor.html.{HtmlExport, RenderProfile}
import ember.editor.image.{ImageNode, MediaReference, MediaUrlPolicy, PositivePixels}
import ember.editor.input.WriteIntent
import ember.editor.json.DocumentJson
import ember.editor.ribbon.{EditorRibbon, RibbonState}
import ember.editor.richtext.*
import ember.editor.section.*
import ember.editor.table.{TableCellNode, TableNode, TableRowNode}
import ember.editor.ui.DocumentView
import ember.editor.web.*
import ember.editor.webactions.WebAddition
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** A page of the web profile for `web.spec.mjs`: in the document editor, and as the HTML a server
  * writes. Only for tests, never published.
  */
@JSExportTopLevel("webFixtures")
object WebFixtures:

  private val profile = new DocumentProfile(additions =
    Vector(WebProfile.addition(WebOptions(content = Length.pixels(900), side = Length.pixels(20))))
  )

  private val root = NodeId("root")

  private val resolved: ResolvedExtensions =
    ExtensionResolver
      .resolve(profile.extensions(NodeIdGenerator.sequential("g")))
      .fold(errors => broken(errors.map(_.render)), identity)

  private def schema: Schema = resolved.schema

  private def broken(reasons: Iterable[String]): Nothing =
    throw new IllegalStateException(reasons.mkString("; "))

  private def px(value: Int) = Length.pixels(value)

  private def ids(names: String*): Vector[NodeId] = names.map(NodeId(_)).toVector

  private def paragraph(
      name: String,
      text: String,
      format: FormatSet = FormatSet.empty
  ): Vector[EditorNode] =
    Vector(ParagraphNode(NodeId(name), ids(s"$name-t"), format), TextNode(NodeId(s"$name-t"), text))

  private def cell(name: String, text: String): Vector[EditorNode] =
    TableCellNode(
      NodeId(name),
      ids(s"$name-p"),
      format = FormatSet.of(CellShading(Color.rgb(0xeeeeee)))
    ) +:
      paragraph(s"$name-p", text)

  // A picture of one colour, so that the page needs none from a server.
  private val picture = MediaReference(MediaUrlPolicy.default.unsafe("/picture.svg"), None)

  // At the right, and fading out towards the words.
  private val behind = BandPicture(
    picture,
    area = PictureArea.Beside(PictureSide.End, 40),
    fades = Vector(PictureFade(PictureEdge.Start, 50), PictureFade(PictureEdge.Bottom, 20))
  )

  private val hero = FormatSet.of(
    BandBackground(
      gradient = Some(BandGradient(Color.rgb(0x203040), Color.rgb(0x4060a0))),
      picture = Some(behind)
    ),
    BandHeight(BandMeasure.Fixed(px(300))),
    BandAlignment(BandAlign.Center),
    BandRole(BandPart.Header)
  )

  private val mainBand = FormatSet.of(
    SectionBreak(SectionStart.Continuous),
    BandRole(BandPart.Main),
    BandPadding(top = px(40), bottom = px(40))
  )

  private val footer =
    FormatSet.of(
      SectionBreak(SectionStart.Continuous),
      BandRole(BandPart.Footer),
      BandWidth.full,
      BandBackground(fill = Some(Color.rgb(0x111111))),
      BandHeight(BandMeasure.Fixed(px(120)))
    )

  private def page: Document =
    val template = DefaultTemplate.nodes
    val first    = FirstSectionNode(FirstSectionNode.fixedId, hero)
    val parts    = template.collect { case part: HeadPartNode => part.id } :+ first.id
    val nodes    = Vector(
      RootNode(root, ids("h", "m1", "grid", "p", "q", "a", "m2", "foot")),
      HeadNode(NodeId("head"), parts),
      HeadingNode(NodeId("h"), ids("h-t"), HeadingLevel.H1, FormatSet.of(Alignment(Align.Center))),
      TextNode(NodeId("h-t"), "Willkommen"),
      SectionNode(NodeId("m1"), mainBand),
      TableNode(
        NodeId("grid"),
        ids("r0", "r1"),
        header = false,
        format =
          FormatSet.of(GridLayout(px(30), px(20)), ColumnWidths(Vector(px(100), px(200), px(100))))
      ),
      TableRowNode(NodeId("r0"), ids("c0", "c1", "c2")),
      TableRowNode(NodeId("r1"), ids("c3", "c4", "c5")),
      HeadingNode(NodeId("q"), ids("q-t"), HeadingLevel.H2, FormatSet.of(Collapsible())),
      TextNode(NodeId("q-t"), "Eine Frage"),
      ParagraphNode(NodeId("p"), ids("box", "p-t", "pic")),
      TextNode(NodeId("p-t"), "Neben diesem Text steht ein Kasten, und darunter ein Bild."),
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
      ),
      ImageNode(
        NodeId("pic"),
        picture,
        "Bild",
        width = PositivePixels.parse(1200),
        height = PositivePixels.parse(600),
        format = FormatSet.of(MaxWidth(px(600)))
      ),
      SectionNode(NodeId("m2"), footer)
    ) ++ cell("c0", "Eins") ++ cell("c1", "Zwei") ++ cell("c2", "Drei") ++ cell(
      "c3",
      "Vier"
    ) ++ cell("c4", "Fünf") ++
      cell("c5", "Sechs") ++ paragraph("a", "Eine Antwort") ++ paragraph(
        "b",
        "Im Kasten"
      ) ++ paragraph("foot", "Fuß")
    Document
      .build(schema, root, nodes ++ template :+ first, Some(NodeId("head")))
      .fold(errors => broken(errors.map(_.render)), x => x)

  // The page its readers see, as a component of an application.
  private final class Page extends ElementComponent:
    val tagName                  = "div"
    override def compose(): Unit =
      val session = EditorSession
        .create(page, resolved, resolved.sessionConfig())
        .fold(errors => broken(errors.map(_.render)), identity)
      DocumentView.mountChild(session, this, DocumentViews.of(profile), RenderProfile.Content): Unit

  /** The page as an application's server renders it. */
  @JSExport
  def renderPage(): String =
    val root  = new SsrRoot()
    val shown = new Page
    Runtime.mountRoot(shown, root, UiServer.environment())
    try root.collectHtml()
    finally Runtime.unmount(shown)

  /** The browser takes a server's page over; answers what the hydration complained about. */
  @JSExport
  def hydratePage(container: dom.Element): String =
    val root = new HydratingRoot(container)
    try
      Runtime.mountRoot(new Page, root, UiBrowser.environment()): Unit
      root.completeHydration()
      ""
    catch case error: Throwable => error.toString

  private var editor: DocumentEditor = null

  /** The HTML a server writes of the page. */
  @JSExport
  def html(): String =
    HtmlExport.render(page, profile.html).getOrElse(broken(Some("a node without a shape")))

  /** Mounts the editor over the page, with the ribbon's Layout tab open or with no ribbon. */
  @JSExport
  def mount(container: dom.Element, ribbon: Boolean = false): String =
    dispose()
    val additions =
      if ribbon then
        Vector(
          new WebAddition(),
          EditorRibbon.addition(RibbonOptions().withState(new RibbonState(tab = Some("layout"))))
        )
      else Vector.empty
    val json = DocumentJson
      .encodeToString(page, profile.json)
      .fold(errors => broken(errors.map(_.message)), x => x)
    DocumentEditor.mount(
      container,
      Some(json),
      DocumentEditorOptions(
        text = ActionText.forLanguage("de"),
        view = DocumentViewOption.FlowOnly,
        profile = profile,
        additions = additions,
        name = "Seite"
      )
    ) match
      case Right(mounted) =>
        editor = mounted
        ""
      case Left(error) => error

  @JSExport
  def dispose(): Unit =
    if editor != null then editor.dispose()
    editor = null

  /** The caret into the first text that begins with `words`. */
  @JSExport
  def caret(words: String, offset: Int): Unit =
    val document = editor.session.document
    document.subtreeOf(document.rootId).flatMap(document.node).collectFirst {
      case text: TextNode if text.text.startsWith(words) =>
        editor.session.update(
          _.select(RangeSelection.caret(Point.textBefore(text.id, offset)))
        ): Unit
        show()
    }: Unit

  // The session's caret in the page, as the ribbon leaves it after a command.
  private def show(): Unit =
    editor.focus()
    editor.selection.write(editor.session.selection, WriteIntent.Explicit): Unit

  private def ran(result: Either[EditorError, DispatchOutcome]): String =
    show()
    result.fold(_.render, _.result.toString)

  @JSExport
  def moveBand(up: Boolean): String =
    ran(editor.session.dispatch(WebCommands.MoveBand, if up then BandMove.Up else BandMove.Down))

  @JSExport
  def insertBand(): String = ran(editor.session.dispatch(WebCommands.InsertBand, FormatSet.empty))

  @JSExport
  def deleteBand(): String = ran(editor.session.dispatch(WebCommands.DeleteBand, ()))

  /** Gives the band at the caret another role and a least height in pixels. */
  @JSExport
  def changeBand(role: String, height: Int): String =
    ran(
      editor.session.dispatch(
        SectionCommands.ChangePageSetup,
        PageSetupChange(set =
          FormatSet.of(BandRole(BandPart.valueOf(role)), BandHeight(BandMeasure.Fixed(px(height))))
        )
      )
    )

  /** The text of each band, by the document. */
  @JSExport
  def bands(): js.Array[String] =
    val document = editor.session.document
    js.Array(
      Sections
        .of(document)
        .map(
          _.blocks
            .flatMap(document.subtreeOf)
            .flatMap(document.node)
            .collect { case t: TextNode => t.text }
            .mkString(" ")
        )*
    )
