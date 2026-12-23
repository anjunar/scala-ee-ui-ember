package ember.editor.island

import com.anjunar.scalaee.ui.browser.testkit.{TestElement, TestRoot}
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime, UiEnvironment, UiErrorHandler}
import com.anjunar.scalaee.ui.dsl.DslLayer.render
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import com.anjunar.scalaee.ui.testkit.ManualDispatcher
import ember.editor.addin.*
import ember.editor.browseraddin.*
import ember.editor.core.*
import ember.editor.island.PageEditor.pageEditor
import ember.editor.json.JsonValue
import ember.editor.richtext.ParagraphNode

import scala.collection.mutable

/** A page with an editor, and the suite in the place of the browser: it reads what the page gives
  * the element and says what the program in the element would say.
  */
private[island] final class PageOnAServer(
    options: PageEditorOptions = PageEditorOptions(),
    content: PageOnAServer.Content => Document = PageOnAServer.page
):
  import PageOnAServer.*
  import Protocol.*

  /** What went wrong without anybody to tell it. */
  val errors = mutable.ArrayBuffer.empty[(String, String)]

  private val dispatcher = new ManualDispatcher
  private val root       = new TestRoot()
  private var made       = Option.empty[PageEditor]

  private val page: ElementComponent = new ElementComponent:
    val tagName                  = "main"
    override def compose(): Unit = render(this) {
      made = Some(
        pageEditor("content", PageFormat(), addIns, options, Nil, standalone = true) {
          PageEditor.editor.control.value.set(documents.write(content(new Content)))
        }
      )
    }

  Runtime.mountRoot(
    page,
    root,
    new UiEnvironment(
      dispatcher,
      new UiErrorHandler:
        def handle(error: Throwable, where: String): Unit = errors += (where -> error.getMessage)
    )
  )
  dispatcher.runPending()

  val editor: PageEditor = made.get

  def html: String = root.html

  /** Runs what the page has begun. */
  def settle(): Unit = dispatcher.runPending(): Unit

  def leave(): Unit =
    Runtime.unmount(page)
    settle()

  // -----------------------------------------------------------------------------------------------
  // The browser's side
  // -----------------------------------------------------------------------------------------------

  val element: TestElement = root.element.find(Names.TagName).head

  /** What the element holds: the document as the author has it. */
  var holds: String = element.property[String]("value").getOrElse("")

  /** What the page gives the element under a name. */
  def gives(name: String): JsonValue.Obj =
    Protocol.read(element.property[String](name).getOrElse("")).getOrElse(obj())

  def says(event: String, of: JsonValue | String = ""): Unit =
    val said = of match
      case text: String    => text
      case json: JsonValue => Protocol.write(json)
    IslandEvent.fire(element, event, holds, said)
    settle()

  /** The author has changed the document, and the editor says so. */
  def writes(document: Document, event: String = "change"): Unit =
    holds = documents.write(document)
    says(event)

  def orders: Vector[Order] =
    Orders.read(gives(Names.Waiting)).toVector.flatMap(_.waiting.map(_._2))

  def form: Option[AskedForm] = AskedForm.read(gives(Names.Form))

  def answer: Option[Answered] = Answered.read(gives(Names.Answer))

  /** What shows each part to the editor, by the ids of their nodes. */
  def previewed: Map[String, TestElement] = root.element.descendants
    .flatMap(shown => shown.attribute(Names.Preview).map(_ -> shown))
    .toMap

  /** What the parts look like. */
  def previews: Map[String, String] =
    previewed.view.mapValues(_.elements.map(_.renderHtml()).mkString).toMap

  /** The window of the page's with the settings of a part. */
  def window: Option[TestElement] =
    root.element.descendants.find(_.attribute("role").contains("dialog"))

  /** Presses a button of the window's. */
  def press(key: String): Unit =
    window.toVector
      .flatMap(_.descendants)
      .find(_.attribute("data-dialog").contains(key))
      .foreach(IslandEvent.fire(_, "click", "", ""))
    settle()

private[island] object PageOnAServer:

  /** A part whose form is no form of plain fields. */
  object Stand extends PartType[String]:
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

  /** What the form of [[Stand]] says next, as if somebody had written it there. */
  var number: String = "A1"

  private object StandView extends PartView[String]:
    val part: PartType[String] = Stand

    def show(settings: String, context: PartContext): AbstractComponent = new ElementComponent:
      val tagName                  = "section"
      override def compose(): Unit =
        Runtime.mount(TextComponent(s"Stand $settings"), this): Unit

    override def form(settings: String, context: PartContext): Option[PartForm[String]] = Some(
      new PartForm[String]:
        val component: AbstractComponent = new ElementComponent:
          val tagName = "input"
        def settings: Either[PartProblem, String] = Right(number)
    )

  private object Fair extends BrowserAddIn:
    val addIn: AddIn = new AddIn:
      val manifest: AddInManifest             = AddInManifest(AddInId("fair"), "1.0.0", "Messe")
      override val parts: Vector[PartType[?]] = Vector(Stand)
    val views: Vector[PartView[?]] = Vector(StandView)

  val addIns: BrowserAddIns    = BrowserAddIns.of(Vector(new CardAddIn, Fair))
  val documents: PageDocuments = PageDocuments(PageFormat(), addIns.profile)

  val tea: PartPayload = PartPayload.of(CardParts.CardPart, Card("Tea", 2))

  /** The parts a page is made of. */
  final class Content(
      val card: PartPayload = tea,
      val stand: Option[PartPayload] = Some(PartPayload.of(Stand, "B7")),
      val words: String = "Willkommen"
  )

  /** A paragraph, a card, and a stand. */
  def page(of: Content): Document =
    val stand = of.stand.map(PartBlockNode(NodeId("stand"), _))
    Document
      .build(
        documents.schema,
        NodeId("root"),
        Vector(
          RootNode(NodeId("root"), Vector("p", "card").map(NodeId(_)) ++ stand.map(_.id)),
          ParagraphNode(NodeId("p"), Vector(NodeId("t"))),
          TextNode(NodeId("t"), of.words),
          PartBlockNode(NodeId("card"), of.card)
        ) ++ stand
      )
      .fold(errors => throw EditorContractViolation(errors.map(_.render).mkString("; ")), identity)
