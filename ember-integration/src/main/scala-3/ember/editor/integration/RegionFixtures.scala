package ember.editor.integration

import ember.editor.actions.*
import ember.editor.browserinspector.BrowserInspector
import ember.editor.browsersdt.PageEditing
import ember.editor.core.*
import ember.editor.document.DocumentProfile
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.input.WriteIntent
import ember.editor.json.DocumentJson
import ember.editor.ribbon.{EditorRibbon, RibbonState}
import ember.editor.richtext.{HeadingLevel, HeadingNode, ParagraphNode}
import ember.editor.sdt.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** The document editor over a page of regions for `regions.spec.mjs`. Only for tests, never
  * published.
  */
@JSExportTopLevel("regionFixtures")
object RegionFixtures:

  private val profile = new DocumentProfile(additions = Vector(PageEditing.profile))

  private val root = NodeId("root")

  private val schema: Schema =
    ExtensionResolver
      .resolve(profile.extensions(NodeIdGenerator.sequential("g")))
      .fold(errors => broken(errors.map(_.render)), _.schema)

  private def broken(reasons: Iterable[String]): Nothing =
    throw new IllegalStateException(reasons.mkString("; "))

  private def built(head: Option[HeadNode], nodes: EditorNode*): Document =
    Document
      .build(schema, root, nodes.toVector ++ head, head.map(_.id))
      .fold(errors => broken(errors.map(_.render)), x => x)

  private val head = Some(HeadNode(NodeId("head"), Vector.empty))

  private def ids(names: String*): Vector[NodeId] = names.map(NodeId(_)).toVector

  private def region(name: String, kind: RegionKind, words: String*): Region =
    val paragraphs = words.zipWithIndex.map((_, i) => s"p$i")
    val nodes      = words.zip(paragraphs).flatMap { (text, id) =>
      Vector(ParagraphNode(NodeId(id), ids(s"$id-t")), TextNode(NodeId(s"$id-t"), text))
    }
    Region
      .of(
        RegionKey(name),
        kind,
        built(None, (RootNode(root, paragraphs.map(NodeId(_)).toVector) +: nodes)*)
      )
      .fold(error => broken(Some(error.message)), x => x)

  private val content = Vector(
    region("title", RegionKind.Inline, "Willkommen"),
    region("intro", RegionKind.Block, "Schön, dass Sie da sind.", "Sehen Sie sich um."),
    region("more", RegionKind.Block, "Mehr erfahren Sie unten.")
  )

  /** A heading of one region, a place for another, a line of the layout for a third; the rest. */
  private def designed: Document = built(
    head,
    RootNode(root, ids("h", "a", "gap") :+ RegionRestNode.fixedId),
    HeadingNode(NodeId("h"), ids("h-r"), HeadingLevel.H1),
    RegionInlineNode.empty(NodeId("h-r"), RegionKey("title")),
    RegionBlockNode.empty(NodeId("a"), RegionKey("intro")),
    ParagraphNode(NodeId("gap"), ids("gap-t")),
    TextNode(NodeId("gap-t"), ""),
    RegionRestNode.empty
  )

  private def plain: Document =
    built(head, RootNode(root, Vector(RegionRestNode.fixedId)), RegionRestNode.empty)

  private var editor: DocumentEditor = null

  /** Mounts the editor over the designed page, or over one whose layout says nothing. */
  @JSExport
  def mount(
      container: dom.Element,
      language: String = "de",
      ribbon: Boolean = true,
      design: Boolean = true,
      inspector: Boolean = false
  ): String =
    dispose()
    val page = Regions
      .compose(if design then designed else plain, content)
      .fold(error => broken(Some(error.message)), x => x)
    val json = DocumentJson
      .encodeToString(page, profile.json)
      .fold(errors => broken(errors.map(_.message)), x => x)
    val chrome =
      if ribbon then
        Vector(
          EditorRibbon.addition(RibbonOptions().withState(new RibbonState(tab = Some("insert"))))
        )
      else Vector.empty
    DocumentEditor.mount(
      container,
      Some(json),
      DocumentEditorOptions(
        text = ActionText.forLanguage(language),
        view = DocumentViewOption.FlowOnly,
        profile = profile,
        additions = (PageEditing +: chrome) ++
          (if inspector then Vector(RegionFixtures.Near, new BrowserInspector()) else Vector.empty),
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

  /** A section of its own with a command the section of the region has too. */
  private object Near extends EditorAddition with InspectorAddition:
    def inspector(parts: EditorParts): InspectorFragment = new InspectorFragment().withSections(
      InspectorSection("near", "Nahe", InspectorOrder.Around - 10)(
        InspectorLine.buttons("region-up")
      ).showing(
        RegionNode
          .atCaret(parts.session.document, parts.session.selection)
          .exists(_.key.value == "more")
      )
    )

  private def page: Document = editor.session.document

  /** The regions by their keys: what each says, its paragraphs apart by `|`, and where it is. */
  @JSExport
  def regions(): js.Array[String] =
    js.Array(RegionPlaces.of(page).map { region =>
      val text = region.places.headOption.iterator
        .flatMap(page.childrenOf)
        .map(page.subtreeOf(_).flatMap(page.node).collect { case t: TextNode => t.text }.mkString)
        .mkString("|")
      s"${if region.key.value.startsWith("r-") then "r" else region.key.value}: $text (${region.state})"
    }*)

  /** What is wrong with the page, empty for one that comes apart. */
  @JSExport
  def problem(): String = Regions.split(page).fold(_.message, _ => "")

  /** The regions an author deleted for good. */
  @JSExport
  def deleted(): js.Array[String] = js.Array(Regions.changes(page).deleted.map(_.value)*)

  /** The caret into the first text that begins with `words`. */
  @JSExport
  def caret(words: String, offset: Int): Unit =
    page.subtreeOf(page.rootId).flatMap(page.node).collectFirst {
      case text: TextNode if text.text.startsWith(words) =>
        select(RangeSelection.caret(Point.textBefore(text.id, offset)))
    }: Unit

  private def select(selection: Selection): Unit =
    editor.focus()
    editor.session.update(_.select(selection): Unit): Unit
    editor.selection.write(editor.session.selection, WriteIntent.Explicit): Unit

  /** Selects the places of a region as nodes. */
  @JSExport
  def select(key: String): Unit =
    val places = RegionPlaces.of(page).filter(_.key.value == key).flatMap(_.places)
    select(NodeSelection(places.toSet))
