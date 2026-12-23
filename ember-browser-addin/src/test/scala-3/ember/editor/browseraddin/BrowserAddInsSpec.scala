package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.html.ElementComponent
import com.anjunar.scalaee.ui.ssr.{SsrRoot, UiServer}
import ember.editor.actions.ActionText
import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, DocumentViews}
import ember.editor.html.{HtmlExport, RenderProfile}
import ember.editor.json.JsonValue
import ember.editor.richtext.ParagraphNode
import ember.editor.toolbar.*
import ember.editor.ui.{DocumentView, UiTurns, ViewPlace}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Parts as components without a browser: what a server writes for a reader and what an editor
  * shows. The clicks, the dialog and the panes are `ember-integration`'s (`addins.spec.mjs`).
  */
final class BrowserAddInsSpec extends AnyFlatSpec with Matchers with UiTurns:

  private val addIns  = BrowserAddIns(new CardAddIn)
  private val unknown =
    PartPayload(PartKey("maps.map"), 3, JsonValue.obj("zoom" -> JsonValue.num(7)), "A map")

  private def profileOf(set: BrowserAddIns) = new DocumentProfile(additions = Vector(set.profile))

  private def resolvedOf(set: BrowserAddIns): ResolvedExtensions = ExtensionResolver
    .resolve(profileOf(set).extensions(NodeIdGenerator.sequential("g")))
    .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private def document(
      set: BrowserAddIns,
      block: PartPayload,
      line: PartPayload,
      extensions: Option[ResolvedExtensions] = None
  ): Document =
    val resolved = extensions.getOrElse(resolvedOf(set))
    Document
      .build(
        resolved.schema,
        NodeId("root"),
        Vector(
          RootNode(NodeId("root"), Vector("p", "part").map(NodeId(_))),
          ParagraphNode(NodeId("p"), Vector("t", "line").map(NodeId(_))),
          TextNode(NodeId("t"), "Only "),
          PartInlineNode(NodeId("line"), line),
          PartBlockNode(NodeId("part"), block)
        )
      )
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private def sessionOf(set: BrowserAddIns): EditorSession =
    val resolved = resolvedOf(set)
    EditorSession
      .create(document(set, card, price, Some(resolved)), resolved, resolved.sessionConfig())
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private val card  = PartPayload.of(CardParts.CardPart, Card("Tea", 2))
  private val price = PartPayload.of(CardParts.Price, "12")

  private def html(
      set: BrowserAddIns,
      document: Document,
      profile: RenderProfile = RenderProfile.Content
  ): String = DocumentView.renderToHtml(document, DocumentViews.of(profileOf(set)), profile)

  // Without the anchors of the component tree, which are comments.
  private def plain(html: String): String = html.replaceAll("<!--.*?-->", "")

  "A page" should "show the parts as their components" in {
    plain(html(addIns, document(addIns, card, price))) should (
      include("""<div><section class="card">Tea x2</section></div>""") and
        include("""Only </span><span><b class="card">12</b></span>""")
    )
  }

  it should "have a hidden, empty element for what it does not offer" in {
    val off = BrowserAddIns.of(
      Vector(new CardAddIn),
      new AddInFilter:
        def offers(addIn: AddIn, part: PartType[?]): Boolean = part.key != CardParts.CardPart.key
    )
    off.offered.map(_.key) shouldBe Vector(CardParts.Price.key, CardParts.Broken.key)
    plain(html(off, document(off, card, price))) should include("""<div hidden=""></div>""")
    plain(html(addIns, document(addIns, unknown, price))) should include(
      """<div hidden=""></div>"""
    )
    plain(html(addIns, document(addIns, PartPayload.of(CardParts.Silent), price))) should include(
      """<div hidden=""></div>"""
    )
  }

  it should "go on without a part that fails" in {
    val page = plain(html(addIns, document(addIns, PartPayload.of(CardParts.Broken), price)))
    page should (include("12</b>") and include("<div></div>"))
  }

  it should "give the parts what the application provides" in {
    val root    = new SsrRoot()
    val views   = DocumentViews.of(profileOf(addIns))
    val session = sessionOf(addIns)
    val shop    = new ElementComponent:
      val tagName                  = "main"
      override def compose(): Unit =
        CardShop.Currency.provide("EUR")(using this)
        DocumentView.mountChild(session, this, views, RenderProfile.Content): Unit
    Runtime.mountRoot(shop, root, UiServer.environment())
    plain(root.collectHtml()) should include("Tea x2 EUR")
  }

  it should "show a document as a part of a page of components, without a session" in {
    val root  = new SsrRoot()
    val views = DocumentViews.of(profileOf(addIns))
    val page  = document(addIns, card, price)
    val shop  = new ElementComponent:
      val tagName                  = "main"
      override def compose(): Unit =
        CardShop.Currency.provide("EUR")(using this)
        DocumentView.show(page, this, views): Unit
    Runtime.mountRoot(shop, root, UiServer.environment())
    root.collectHtml().replace(" EUR", "") shouldBe s"<main>${html(addIns, page)}</main>"
    root.collectHtml() should include("Tea x2 EUR")
    Runtime.unmount(shop)
    root.collectHtml() shouldBe ""
  }

  "A pane beside an editor" should "be given up unused when its owner is gone already" in {
    val owner = new ElementComponent:
      val tagName                  = "main"
      override def compose(): Unit = ()
    Runtime.mountRoot(owner, new SsrRoot(), UiServer.environment())
    // Nothing was mounted, so nothing touches the element.
    val place = ViewPlace.of(null, Some(owner))
    Runtime.unmount(owner)
    noException should be thrownBy place.dispose()
  }

  "An editor" should "hold a part as one unit, its inside inert and named" in {
    plain(html(addIns, document(addIns, card, price), RenderProfile.Editor)) should (
      include("""data-ember-part="cards.card"""") and
        include("""contenteditable="false"""") and
        include("""role="group"""") and
        include("""aria-label="Card""") and
        include("""<div inert=""><section class="card">Tea x2</section></div>""") and
        include("""<span inert=""><b class="card">12</b></span>""")
    )
  }

  it should "show a placeholder with the words of a part it cannot show" in {
    plain(html(addIns, document(addIns, unknown, price), RenderProfile.Editor)) should
      (include("A map") and include("dashed"))
  }

  "An export" should "write the words of a part, not its component" in {
    val written = HtmlExport.render(document(addIns, card, price), profileOf(addIns).html)
    written.toString should (include("Card Tea") and not include "<section")
  }

  "Views" should "belong to parts of their add-in, one each" in {
    val twice = new CardAddIn:
      override def views: Vector[PartView[?]] = Vector(CardView, CardView)
    intercept[EditorContractViolation](BrowserAddIns(twice)).getMessage should include(
      "the part `cards.card` has two views"
    )
    val foreign = new BrowserAddIn:
      def addIn: AddIn = new AddIn:
        val manifest: AddInManifest = AddInManifest(AddInId("other"), "1.0.0", "Other")
      def views: Vector[PartView[?]] = (new CardAddIn).views.take(1)
    an[EditorContractViolation] should be thrownBy BrowserAddIns(foreign)
  }

  "The catalogue" should "insert a part, and change and delete the selected one as steps" in {
    val session = sessionOf(addIns)
    session.update(_.select(NodeSelection(Set(NodeId("part")))): Unit) shouldBe a[Right[?, ?]]
    val items   = addIns.editing.groups(session, ActionText.English, () => true).flatMap(_.items)
    val gallery = items.collectFirst { case item: ToolbarGallery[PartKey @unchecked] => item }.get
    gallery.entries().map(_.label) shouldBe Vector("Card", "price", "broken")
    items.map(_.id) shouldBe Vector("part-insert", "part-settings", "part-delete")

    val delete = items.collectFirst { case item: ToolbarAction if item.id == "part-delete" => item }
    delete.get.state().enabled shouldBe true
    delete.get.activate() shouldBe Right(())
    session.document.node(NodeId("part")) shouldBe None
    delete.get.state().enabled shouldBe false

    gallery.choose(CardParts.Broken.key) shouldBe Right(())
    PartNode.all(session.document).map(_.payload.key) should contain(CardParts.Broken.key)
    PartContexts.selected(session).map(_.payload.key) shouldBe Some(CardParts.Broken.key)
  }
