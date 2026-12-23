package ember.editor.integration

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.UiBrowser
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.dsl.DslLayer.render
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import ember.editor.addin.*
import ember.editor.browseraddin.*
import ember.editor.core.*
import ember.editor.island.*
import ember.editor.island.PageEditor.pageEditor
import ember.editor.json.{JsonText, JsonValue}
import ember.editor.ribbon.RibbonTheme
import ember.editor.richtext.*
import ember.editor.sdt.*
import ember.editor.section.{SectionBreak, SectionNode, SectionStart}
import ember.editor.web.*
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** A page with the big editor as an island for `island.spec.mjs`. The page is this program; what
  * fills the element is the other one, `page-editor.js`, as an application serves it: they share
  * nothing but the element. Only for tests, never published.
  */
@JSExportTopLevel("islandFixtures")
object IslandFixtures:

  // -----------------------------------------------------------------------------------------------
  // An add-in whose part has a form of its own
  // -----------------------------------------------------------------------------------------------

  private object StandPart extends PartType[String]:
    val key: PartKey                   = PartKey("fair.stand")
    val placement: Placement           = Placement.Block
    def title: String                  = "Stand"
    val defaults: String               = "A1"
    def text(settings: String): String = s"Stand $settings"

    override def check(settings: String): Vector[PartProblem] =
      Vector(PartProblem("Der Stand hat keine Nummer.")).filter(_ => settings.isEmpty)

    val codec: SettingsCodec[String] =
      SettingsCodec.of[String](value => JsonValue.obj("at" -> JsonValue.Str(value)))(
        (settings, at) => settings.string("at", at)
      )

  private final class Element(tag: String)(content: ElementComponent => Unit)
      extends ElementComponent:
    val tagName                  = tag
    override def compose(): Unit = content(this)

  private object StandView extends PartView[String]:
    val part: PartType[String] = StandPart

    def show(settings: String, context: PartContext): AbstractComponent =
      new Element("section")(self =>
        self.addClass("stand")
        Runtime.mount(TextComponent(s"Stand $settings"), self): Unit
      )

    // Not fields that the editor could show: the page has to.
    override def form(settings: String, context: PartContext): Option[PartForm[String]] =
      Some(new StandForm(settings))

  private final class StandForm(start: String) extends PartForm[String]:
    private var now                  = start
    val component: AbstractComponent = new Element("input")(self =>
      self.setAttribute("aria-label", "Nummer")
      self.setAttribute("value", start)
      self.onHandler("input")(event => now = event.value)
    )
    def settings: Either[PartProblem, String] = Right(now)

  private object FairAddIn extends BrowserAddIn:
    val addIn: AddIn = new AddIn:
      val manifest: AddInManifest             = AddInManifest(AddInId("fair"), "1.0.0", "Messe")
      override val parts: Vector[PartType[?]] = Vector(StandPart)
    val views: Vector[PartView[?]] = Vector(StandView)

  private val addIns = BrowserAddIns.of(AddInFixtures.addIns("").addIns :+ FairAddIn)

  // -----------------------------------------------------------------------------------------------
  // The document
  // -----------------------------------------------------------------------------------------------

  private val format    = PageFormat()
  private val documents = PageDocuments(format, addIns.profile)
  private val root      = NodeId("root")

  private def broken(reasons: Iterable[String]): Nothing =
    throw new IllegalStateException(reasons.mkString("; "))

  private def ids(names: String*): Vector[NodeId] = names.map(NodeId(_)).toVector

  private def built(head: Option[HeadNode], nodes: EditorNode*): Document = Document
    .build(documents.schema, root, nodes.toVector ++ head, head.map(_.id))
    .fold(errors => broken(errors.map(_.render)), identity)

  private def paragraph(id: String, text: String): Vector[EditorNode] =
    Vector(ParagraphNode(NodeId(id), ids(s"$id-t")), TextNode(NodeId(s"$id-t"), text))

  private def region(name: String, kind: RegionKind, tops: Seq[String], nodes: EditorNode*) =
    Region
      .of(RegionKey(name), kind, built(None, (RootNode(root, ids(tops*)) +: nodes)*))
      .fold(error => broken(Some(error.message)), identity)

  private def page: Document =
    val main   = FormatSet.of(SectionBreak(SectionStart.Continuous), BandRole(BandPart.Main))
    val layout = built(
      Some(HeadNode(NodeId("head"), Vector.empty)),
      RootNode(root, ids("h", "band", "a", "o") :+ RegionRestNode.fixedId),
      HeadingNode(NodeId("h"), ids("h-r"), HeadingLevel.H1),
      RegionInlineNode.empty(NodeId("h-r"), RegionKey("title")),
      SectionNode(NodeId("band"), main),
      RegionBlockNode.empty(NodeId("a"), RegionKey("intro")),
      RegionBlockNode.empty(NodeId("o"), RegionKey("offers")),
      RegionRestNode.empty
    )
    val content = Vector(
      region("title", RegionKind.Inline, Seq("p"), paragraph("p", "Willkommen")*),
      region(
        "intro",
        RegionKind.Block,
        Seq("p0", "p1"),
        (paragraph("p0", "Schön, dass Sie da sind.") ++ paragraph("p1", "Sehen Sie sich um."))*
      ),
      region("offers", RegionKind.Block, Seq("part"), AddInFixtures.offers(NodeId("part"))),
      region(
        "stand",
        RegionKind.Block,
        Seq("part"),
        PartBlockNode(NodeId("part"), PartPayload.of(StandPart, "B7"))
      )
    )
    Regions.compose(layout, content).fold(error => broken(Some(error.message)), identity)

  /** A band with a line to put in. */
  private def piece: WebPiece =
    val band = FormatSet.of(SectionBreak(SectionStart.Continuous))
    WebPiece(
      built(
        Some(HeadNode(NodeId("head"), Vector.empty)),
        (Vector(
          RootNode(root, ids("s", "r") :+ RegionRestNode.fixedId),
          SectionNode(NodeId("s"), band),
          RegionBlockNode(NodeId("r"), RegionKey("news"), ids("n")),
          RegionRestNode.empty
        ) ++ paragraph("n", "Neues aus dem Laden."))*
      )
    )

  // -----------------------------------------------------------------------------------------------
  // The page
  // -----------------------------------------------------------------------------------------------

  private val log = js.Array[String]()

  private val enabled = Property(true)
  private val isOpen  = Property(false)
  private val scope   = Property("all")

  private def options(content: Boolean): PageEditorOptions = PageEditorOptions(
    label = "Seite",
    language = "de",
    contentLanguage = Some("de"),
    surface = Vector("site-page"),
    writing = if content then PageWriting.Content else PageWriting.Everything,
    pictures = Some("/pictures"),
    fields = Vector(PageField("title", "Titel", Some("Kaffee des Tages")), PageField("no", "Nr.")),
    look = Some(
      SiteLook(Vector("text1" -> "--site-ink", "background1" -> "--site-paper"))
    ),
    tabs = Vector(
      PageTab(
        "site",
        "Website",
        Vector(
          PageGroup(
            "site-page",
            "Seite",
            "tune",
            Vector(
              PageCommand(
                "site.keep",
                "Merken",
                "check",
                "Merkt sich die Seite.",
                enabled = enabled
              )(() => log.push(s"keep ${editor.selection.get.isDefined}"): Unit),
              PageCommand("site.open", "Offen", "visibility", large = false, on = Some(isOpen))(
                () => isOpen.set(!isOpen.get)
              )
            )
          )
        )
      )
    ),
    groups = Vector(
      PlacedGroup(
        "insert",
        PageGroup(
          "site-pieces",
          "Bausteine",
          "add",
          Vector(PageCommand("site.piece", "Neues", "add")(() => editor.insert(piece)))
        )
      )
    ),
    sections = Vector(
      PageSection(
        "site-scope",
        "Reichweite",
        Vector(
          PageChoice(
            "site.scope",
            "Gilt für",
            Vector("all" -> "Alle Geräte", "one" -> "Dieses Gerät"),
            scope
          )(value =>
            log.push(s"scope $value")
            scope.set(value)
          ),
          "region-up"
        ),
        above = true
      )
    )
  )

  private var editor: PageEditor = null
  private var shown: Page        = null

  private final class Page(json: String, content: Boolean) extends ElementComponent:
    val tagName                  = "main"
    override def compose(): Unit =
      AddInFixtures.shopOf(this)
      render(this) {
        editor = pageEditor(
          "content",
          format,
          addIns,
          options(content),
          Seq.empty,
          standalone = true
        ) {
          PageEditor.editor.control.value.set(json)
        }
      }

  /** The page with its editor over the document above, or over another one. */
  @JSExport
  def mount(container: dom.Element, content: Boolean = false, json: String = null): Unit =
    dispose()
    log.length = 0
    enabled.set(true)
    isOpen.set(false)
    scope.set("all")
    val document = if json == null then documents.write(page) else json
    shown = new Page(document, content)
    UiBrowser.render(container)(shown): Unit

  @JSExport
  def dispose(): Unit =
    if shown != null then Runtime.unmount(shown)
    shown = null

  /** What the page has as the value of its field. */
  @JSExport
  def value(): String = editor.control.value.get

  /** The value as the page's documents write what they read of it, or what is wrong with it. */
  @JSExport
  def checked(): String = documents.read(value()).fold(problem => s"! $problem", documents.write)

  @JSExport
  def fresh(): String = documents.write(page)

  @JSExport
  def parts(): js.Array[String] = js.Array(
    editor.document.get
      .fold(
        problem => Vector(problem),
        PartNode
          .all(_)
          .map(part =>
            s"${part.id.value} ${part.payload.key} ${JsonText.render(part.payload.settings)}"
          )
      )*
  )

  @JSExport
  def part(): String = editor.part.get.fold("")(_.payload.key.toString)

  @JSExport
  def region(): String = editor.region.get.fold("")(_.value)

  @JSExport
  def problem(): String = editor.problem.get.getOrElse("")

  @JSExport
  def told(): js.Array[String] = log

  @JSExport
  def enable(on: Boolean): Unit = enabled.set(on)

  @JSExport
  def readOnly(on: Boolean): Unit = editor.control.editable = !on

  @JSExport
  def set(json: String): Unit = editor.control.value.set(json)

  @JSExport
  def theme(key: String): Unit = editor.options.set(
    editor.options.get
      .copy(theme = RibbonTheme.values.find(_.key == key).getOrElse(RibbonTheme.Auto))
  )

  @JSExport
  def language(code: String): Unit = editor.options.set(editor.options.get.copy(language = code))

  /** What the page can want done. */
  @JSExport
  def order(name: String, value: String = ""): Unit = name match
    case "field" => editor.insertField(value)
    case "go"    => RegionKey.parse(value).foreach(editor.goTo)
    case "say"   => editor.announce(value)
    case "own"   => RegionKey.parse(value).foreach(editor.toDevice)
    case "share" => editor.toContent(NodeId(value))
    case "piece" => editor.insert(piece)
    case "stand" =>
      editor.document.get.foreach(
        PartNode
          .all(_)
          .find(_.payload.key == StandPart.key)
          .foreach(part => editor.change(part.id, PartPayload.of(StandPart, value)))
      )
