package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import com.anjunar.scalaee.ui.ssr.{SsrRoot, UiServer}
import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, DocumentViews}
import ember.editor.html.RenderProfile
import ember.editor.richtext.ParagraphNode
import ember.editor.toolbar.{FormField, FormSection}
import ember.editor.ui.DocumentView
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.concurrent.{ExecutionContext, Future, Promise}

/** A page whose parts have what they show before anybody sees it. */
final class LoadedPartsSpec extends AsyncFlatSpec with Matchers:

  // One tree's environment for the suite: what a form or a page of it goes on with runs in the turns
  // of that tree, as a page on a server has it.
  private val environment                                  = UiServer.environment()
  implicit override def executionContext: ExecutionContext = environment.executionContext

  private final class Words(content: String) extends ElementComponent:
    val tagName                  = "i"
    override def compose(): Unit = Runtime.mount(TextComponent(content), this): Unit

  /** Prices that come from elsewhere: asked for at first, `stock` says what there is. */
  private final class Prices(stock: (String, PartRequest) => Option[Future[String]])
      extends BrowserAddIn:
    def addIn: AddIn               = CardParts
    def views: Vector[PartView[?]] = Vector(new PartView[String]:
      val part: PartType[String]                                          = CardParts.Price
      def show(settings: String, context: PartContext): AbstractComponent = new Words("loading")
      override def load(
          settings: String,
          request: PartRequest
      ): Option[Future[() => AbstractComponent]] =
        stock(settings, request).map(_.map(price => () => new Words(price))))

  private def document(set: BrowserAddIns): Document =
    val resolved = ExtensionResolver
      .resolve(
        new DocumentProfile(additions = Vector(set.profile))
          .extensions(NodeIdGenerator.sequential("g"))
      )
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)
    Document
      .build(
        resolved.schema,
        NodeId("root"),
        Vector(
          RootNode(NodeId("root"), Vector(NodeId("p"))),
          ParagraphNode(NodeId("p"), Vector("one", "two").map(NodeId(_))),
          PartInlineNode(NodeId("one"), PartPayload.of(CardParts.Price, "1")),
          PartInlineNode(NodeId("two"), PartPayload.of(CardParts.Price, "2"))
        )
      )
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private def words(
      set: BrowserAddIns,
      document: Document,
      profile: RenderProfile = RenderProfile.Content
  ): Vector[String] =
    val views = DocumentViews.of(new DocumentProfile(additions = Vector(set.profile)))
    val html  = DocumentView.renderToHtml(document, views, profile).replaceAll("<!--.*?-->", "")
    """<i>(.*?)</i>""".r.findAllMatchIn(html).map(_.group(1)).toVector

  "A form that loads what it offers" should "give the settings it began with until the fields are there" in {
    val shops = Promise[Vector[String]]()
    var asked = 0
    val form  = PartForm.loading("Tea") {
      asked += 1
      shops.future
    }(names =>
      Vector(FormSection("", Vector(FormField.Text("shop", "Shop", names.mkString(" or ")))))
    )(values => Right(values("shop")))
    val root = new SsrRoot()
    Runtime.mountRoot(form.component, root, environment)
    form.settings shouldBe Right("Tea")
    root.collectHtml() should not include "<input"
    shops.success(Vector("Books", "Merch"))
    // One turn later than the fields, and so behind the form that shows them.
    val offered = form match {
      case fields: FieldsForm[String] => fields.sections
      case _                          => fail("It has no fields.")
    }
    offered.flatMap(_ => Future.unit.map(identity)).map { _ =>
      root.collectHtml() should include("<input")
      form.settings shouldBe Right("Books or Merch")
      asked shouldBe 1
    }
  }

  "The parts of a page" should "show what was loaded for them, each its own" in {
    val set  = BrowserAddIns(new Prices((price, _) => Some(Future(s"$price EUR"))))
    val page = document(set)
    words(set, page) shouldBe Vector("loading", "loading")
    set.loaded(page).map { ready =>
      words(ready, page) shouldBe Vector("1 EUR", "2 EUR")
      // An editor changes the parts: it shows them as they are now.
      words(ready, page, RenderProfile.Editor) shouldBe Vector("loading", "loading")
      words(set, page) shouldBe Vector("loading", "loading")
    }
  }

  they should "know what the page was asked for" in {
    val set = BrowserAddIns(
      new Prices((price, request) =>
        Some(Future.successful(s"$price ${request.query("currency").getOrElse("-")}"))
      )
    )
    val page = document(set)
    set
      .loaded(page, Map("currency" -> "CHF").get)
      .map(words(_, page) shouldBe Vector("1 CHF", "2 CHF"))
  }

  they should "be shown as ever where there is nothing to load or it fails" in {
    val set = BrowserAddIns(
      new Prices((price, _) =>
        if price == "1" then Some(Future.failed(new IllegalStateException("no prices today")))
        else throw new IllegalStateException("broken on purpose")
      )
    )
    val none = BrowserAddIns(new Prices((_, _) => None))
    for
      ready <- set.loaded(document(set))
      same  <- none.loaded(document(none))
    yield
      words(ready, document(set)) shouldBe Vector("loading", "loading")
      same should be theSameInstanceAs none
  }
