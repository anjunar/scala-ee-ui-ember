package ember.editor.integration

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.{HydratingRoot, UiBrowser}
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.context.Context
import com.anjunar.scalaee.ui.html.{Button, ElementComponent, TextComponent}
import com.anjunar.scalaee.ui.ssr.{SsrRoot, UiServer}
import ember.editor.actions.{ActionText, DocumentViewOption, RibbonOptions}
import ember.editor.addin.*
import ember.editor.browseraddin.*
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, DocumentViews}
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.html.RenderProfile
import ember.editor.input.WriteIntent
import ember.editor.json.{DocumentJson, JsonText, JsonValue}
import ember.editor.page.PageViews
import ember.editor.ribbon.{EditorRibbon, RibbonState}
import ember.editor.richtext.ParagraphNode
import ember.editor.toolbar.{FormField, FormOption, FormSection}
import ember.editor.ui.DocumentView
import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.{JSExport, JSExportTopLevel}

/** An application with add-ins for `addins.spec.mjs`: a page of parts that Node renders and the
  * browser takes over, and the document editor over the same page, mounted for a component that
  * provides the shop's name. Only for tests, never published.
  */
@JSExportTopLevel("addInFixtures")
object AddInFixtures:

  /** What the application provides and a part asks for, as it would ask for a bean. */
  private val Shop = Context.create[String]("shop")

  private final case class Offer(title: String, count: Int, tone: String)

  private object OfferPart extends PartType[Offer]:
    val key: PartKey                  = PartKey("shop.offers")
    val placement: Placement          = Placement.Block
    def title: String                 = "Angebote"
    val defaults: Offer               = Offer("", 2, "quiet")
    def text(settings: Offer): String = settings.title

    override def check(settings: Offer): Vector[PartProblem] =
      Vector(PartProblem("Der Titel fehlt.", Some("title"))).filter(_ => settings.title.isEmpty)

    val codec: SettingsCodec[Offer] = SettingsCodec.of[Offer](offer =>
      JsonValue.obj(
        "title" -> JsonValue.Str(offer.title),
        "count" -> JsonValue.num(offer.count),
        "tone"  -> JsonValue.Str(offer.tone)
      )
    )((settings, at) =>
      for
        title <- settings.string("title", at)
        count <- settings.int("count", at)
        tone  <- settings.string("tone", at)
      yield Offer(title, count, tone)
    )

  private final class Named(name: String, val title: String, val placement: Placement)
      extends PartType[String]:
    val key: PartKey                   = PartKey(s"shop.$name")
    val defaults: String               = "9,90"
    def text(settings: String): String = s"$settings EUR"
    val codec: SettingsCodec[String]   =
      SettingsCodec.of[String](value => JsonValue.obj("value" -> JsonValue.Str(value)))(
        (settings, at) => settings.string("value", at)
      )

  private val PricePart  = new Named("price", "Preis", Placement.Inline)
  private val BrokenPart = new Named("broken", "Defekt", Placement.Block)

  private final class Element(tag: String, className: String)(content: ElementComponent => Unit)
      extends ElementComponent:
    val tagName                  = tag
    override def compose(): Unit =
      if className.nonEmpty then addClass(className)
      content(this)

  private def words(tag: String, text: String, className: String = ""): Element =
    new Element(tag, className)(self => Runtime.mount(TextComponent(text), self): Unit)

  private object OfferView extends PartView[Offer]:
    val part: PartType[Offer] = OfferPart

    def show(settings: Offer, context: PartContext): AbstractComponent =
      new Element("section", "offers")(self =>
        self.setAttribute("data-tone", settings.tone)
        val shop = Shop.inject(using self).getOrElse("?")
        Runtime.mount(words("h2", s"${settings.title} bei $shop"), self)
        val list = new Element("ul", "")(list =>
          (1 to settings.count).foreach(at => Runtime.mount(words("li", s"Angebot $at"), list))
        )
        Runtime.mount(list, self)
        // A button that works for a reader, and is inert for an author.
        val clicks = Property(0)
        val more   = new Button()
        Runtime.mount(more, self)
        more.buttonType("button")
        Runtime.mount(TextComponent.bind(clicks.map(n => s"Gemerkt: $n")), more)
        more.onClickHandler(_ => clicks.set(clicks.get + 1)): Unit
      )

    override def form(settings: Offer, context: PartContext): Option[PartForm[Offer]] = Some(
      PartForm.fields[Offer](
        FormSection(
          "",
          Vector(
            FormField.Text("title", "Titel", settings.title, columns = 24),
            FormField.Text("count", "Anzahl", settings.count.toString, columns = 4),
            FormField.Choice(
              "tone",
              "Art",
              Vector(FormOption("quiet", "Ruhig"), FormOption("loud", "Laut")),
              settings.tone
            )
          )
        )
      )(values =>
        values("count").toIntOption
          .filter(count => count >= 1 && count <= 9)
          .toRight(PartProblem("Die Anzahl ist eine Zahl von 1 bis 9.", Some("count")))
          .map(Offer(values("title"), _, values("tone")))
      )
    )

  private object PriceView extends PartView[String]:
    val part: PartType[String]                                          = PricePart
    def show(settings: String, context: PartContext): AbstractComponent =
      words("strong", s"$settings €", "price")

    override def form(settings: String, context: PartContext): Option[PartForm[String]] = Some(
      PartForm.fields[String](
        FormSection("", Vector(FormField.Text("value", "Preis", settings)))
      )(values => Right(values("value")))
    )

  private object BrokenView extends PartView[String]:
    val part: PartType[String]                                          = BrokenPart
    def show(settings: String, context: PartContext): AbstractComponent =
      new Element("div", "")(_ => throw new IllegalStateException("broken on purpose"))

  private object ShopAddIn extends BrowserAddIn:
    val addIn: AddIn = new AddIn:
      val manifest: AddInManifest = AddInManifest(AddInId("shop"), "1.0.0", "Laden")

      override val parts: Vector[PartType[?]] = Vector(OfferPart, PricePart, BrokenPart)

    val views: Vector[PartView[?]] = Vector(OfferView, PriceView, BrokenView)

    override val panes: Vector[PaneType] = Vector(new PaneType:
      val id            = "stock"
      def title: String = "Lager"

      def show(context: PaneContext): AbstractComponent = new Element("div", "stock")(self =>
        val shop = Shop.inject(using self).getOrElse("?")
        Runtime.mount(words("p", s"Lager von $shop"), self)
        val add = new Button()
        Runtime.mount(add, self)
        add.label("Tee einfügen")
        add.buttonType("button")
        add.onClickHandler(_ => context.insert(OfferPart, Offer("Tee", 1, "loud")): Unit): Unit
      ))

  private[integration] def addIns(off: String): BrowserAddIns = BrowserAddIns.of(
    Vector(ShopAddIn),
    new AddInFilter:
      def offers(addIn: AddIn, part: PartType[?]): Boolean = part.key.toString != off
  )

  private[integration] def profileOf(addIns: BrowserAddIns): DocumentProfile =
    new DocumentProfile(additions = Vector(addIns.profile))

  /** Another page that has the shop. */
  private[integration] def shopOf(page: AbstractComponent): Unit = Shop.provide("Anna")(using page)

  /** A part of the shop's offers, for another page. */
  private[integration] def offers(id: NodeId): PartBlockNode =
    PartBlockNode(id, PartPayload.of(OfferPart, Offer("Kaffee", 3, "quiet")))

  /** A page of two lines, a part between them, a part in the second, and one nobody knows. */
  private def page(profile: DocumentProfile): (ResolvedExtensions, Document) =
    val resolved =
      ExtensionResolver.resolve(profile.extensions(NodeIdGenerator.sequential("g"))) match
        case Right(value) => value
        case Left(errors) => throw new IllegalStateException(errors.map(_.render).mkString("; "))
    val unknown = PartPayload(PartKey("maps.map"), 2, JsonValue.obj(), "Eine Karte")
    Document.build(
      resolved.schema,
      NodeId("root"),
      Vector(
        RootNode(NodeId("root"), Vector("p0", "offers", "p1", "map", "p2").map(NodeId(_))),
        ParagraphNode(NodeId("p0"), Vector(NodeId("t0"))),
        TextNode(NodeId("t0"), "Willkommen im Laden."),
        PartBlockNode(NodeId("offers"), PartPayload.of(OfferPart, Offer("Kaffee", 3, "quiet"))),
        ParagraphNode(NodeId("p1"), Vector("t1", "price", "t2").map(NodeId(_))),
        TextNode(NodeId("t1"), "Heute nur "),
        PartInlineNode(NodeId("price"), PartPayload.of(PricePart, "4,50")),
        TextNode(NodeId("t2"), " das Pfund."),
        PartBlockNode(NodeId("map"), unknown),
        ParagraphNode(NodeId("p2"), Vector(NodeId("t3"))),
        TextNode(NodeId("t3"), "Bis bald.")
      )
    ) match
      case Right(document) => resolved -> document
      case Left(errors)    =>
        throw new IllegalStateException(errors.map(_.render).mkString("; "))

  // ---------------------------------------------------------------------------------------------
  // A page its readers see
  // ---------------------------------------------------------------------------------------------

  private final class Page(off: String) extends ElementComponent:
    val tagName                  = "main"
    override def compose(): Unit =
      Shop.provide("Anna")(using this)
      val profile              = profileOf(addIns(off))
      val (resolved, document) = page(profile)
      EditorSession.create(document, resolved, resolved.sessionConfig()) match
        case Left(errors) =>
          throw new IllegalStateException(errors.map(_.render).mkString("; "))
        case Right(session) =>
          DocumentView.mountChild(
            session,
            this,
            DocumentViews.of(profile),
            RenderProfile.Content
          ): Unit

  /** The page as a server writes it; runs in Node and in the browser. */
  @JSExport
  def renderPage(off: String = ""): String =
    val root = new SsrRoot()
    val page = new Page(off)
    Runtime.mountRoot(page, root, UiServer.environment())
    try root.collectHtml()
    finally Runtime.unmount(page)

  /** The browser takes a server's page over; answers what the hydration complained about. */
  @JSExport
  def hydratePage(container: dom.Element, off: String = ""): String =
    val root = new HydratingRoot(container)
    try
      Runtime.mountRoot(new Page(off), root, UiBrowser.environment()): Unit
      root.completeHydration()
      ""
    catch case error: Throwable => error.toString

  /** The page built by the browser alone. */
  @JSExport
  def mountPage(container: dom.Element, off: String = ""): Unit =
    UiBrowser.render(container)(new Page(off)): Unit

  // ---------------------------------------------------------------------------------------------
  // The editor
  // ---------------------------------------------------------------------------------------------

  /** The shop's own window for the settings of an offer; a price has the editor's dialog. */
  private object ShopWindows extends PartWindows:
    def open(settings: PartSettings[?])(using owner: AbstractComponent): Option[() => Unit] =
      Option.when(settings.part.key == OfferPart.key) {
        var window: Element = null
        val problem         = Property("")
        val close           = () =>
          if !window.isDisposed then
            Runtime.unmount(window)
            settings.closed()
        window = new Element("section", "shop-window")(self =>
          self.setAttribute("role", "dialog")
          // Over the frame of the selected part, as any window of a page is over what it belongs to.
          self.setAttribute(
            "style",
            "position:fixed;right:1rem;bottom:1rem;z-index:100;background:Canvas;border:1px solid"
          )
          self.setAttribute("aria-label", settings.part.title)
          val shop = Shop.inject(using self).getOrElse("?")
          Runtime.mount(words("h2", s"${settings.part.title} von $shop"), self)
          Runtime.mount(settings.form.component, self)
          Runtime.mount(
            new Element("p", "problem")(line =>
              Runtime.mount(TextComponent.bind(problem), line): Unit
            ),
            self
          )
          def button(label: String)(press: () => Unit): Unit =
            val made = new Button()
            Runtime.mount(made, self)
            made.label(label)
            made.buttonType("button")
            made.onClickHandler(_ => press()): Unit
          button("Sichern")(() => settings.apply().fold(problem.set, _ => close()))
          button("Schließen")(close)
        )
        Runtime.mount(window, owner)
        settings.form.shown()
        close
      }

  private var editor: DocumentEditor  = null
  private var owner: ElementComponent = null

  /** Mounts the editor over the page, with the ribbon or the toolbar, on pages or continuous. */
  @JSExport
  def mount(
      container: dom.Element,
      language: String = "de",
      ribbon: Boolean = true,
      pages: Boolean = false,
      off: String = "",
      windows: Boolean = false
  ): String =
    dispose()
    val set     = addIns(off)
    val profile = profileOf(set)
    val json    = DocumentJson.encodeToString(page(profile)._2, profile.json) match
      case Right(value) => value
      case Left(errors) => return errors.map(_.message).mkString("; ")
    val application = new Element("div", "application")(self => Shop.provide("Anna")(using self))
    owner = application
    UiBrowser.render(container)(application): Unit
    val host = container.ownerDocument.createElement("div")
    container.appendChild(host)
    val chrome =
      if ribbon then
        Vector(
          EditorRibbon.addition(
            RibbonOptions().withState(new RibbonState(tab = Some("insert")))
          )
        )
      else Vector.empty
    DocumentEditor.mountFor(
      application,
      host,
      Some(json),
      DocumentEditorOptions(
        text = ActionText.forLanguage(language),
        view = if pages then DocumentViewOption.Page else DocumentViewOption.Flow,
        pages = Some(PageViews.pages()),
        profile = profile,
        additions = set.editing(if windows then ShopWindows else PartWindows.none) +: chrome,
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
    if owner != null then Runtime.unmount(owner)
    editor = null
    owner = null

  /** The parts of the document: their keys, settings and ids, in its order. */
  @JSExport
  def parts(): js.Array[js.Any] =
    js.Array(
      PartNode
        .all(editor.session.document)
        .map(part =>
          js.Dynamic.literal(
            id = part.id.value,
            key = part.payload.key.toString,
            alt = part.payload.alt,
            settings = JsonText.render(part.payload.settings)
          )
        )*
    )

  /** The selected nodes, or the kind of the selection. */
  @JSExport
  def selection(): String = editor.session.selection match
    case Some(NodeSelection(ids)) => ids.map(_.value).toVector.sorted.mkString(",")
    case Some(_: RangeSelection)  => "range"
    case _                        => ""

  /** Puts the caret into a text. */
  @JSExport
  def caret(id: String, offset: Int): Unit =
    editor.focus()
    editor.session.update(
      _.select(RangeSelection.caret(Point.textBefore(NodeId(id), offset))): Unit
    ): Unit
    editor.selection.write(editor.session.selection, WriteIntent.Explicit): Unit

  @JSExport
  def undo(): Unit = editor.history.undo(): Unit

  @JSExport
  def editable(on: Boolean): Unit = editor.editable = on

  @JSExport
  def showPages(on: Boolean): Boolean = editor.showPages(on)

  @JSExport
  def json(): String = editor.json
