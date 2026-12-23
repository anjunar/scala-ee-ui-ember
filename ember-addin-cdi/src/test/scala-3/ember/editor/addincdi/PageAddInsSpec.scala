package ember.editor.addincdi

import com.anjunar.scalaee.cdi.context.{ApplicationScoped, RequestContextController}
import com.anjunar.scalaee.cdi.se.{SeContainer, SeContainerInitializer}
import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.html.TextComponent
import ember.editor.addin.*
import ember.editor.browseraddin.*
import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The shop in the browser: its add-in as the bean it is, and a view of each part. */
@ApplicationScoped class ShopBrowserAddIn(shop: ShopAddIn) extends BrowserAddIn:
  def addIn: AddIn               = shop
  def views: Vector[PartView[?]] = shop.parts.collect { case part: TextPart => new TextView(part) }

final class TextView(val part: PartType[String]) extends PartView[String]:
  def show(settings: String, context: PartContext): AbstractComponent = new TextComponent(settings)

/** The add-ins of a page, and what a request's site offers of them. */
final class PageAddInsSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private var container: SeContainer = null

  override def beforeAll(): Unit = container = SeContainerInitializer().initialize()
  override def afterAll(): Unit  = container.close()

  private def inRequest[A](body: => A): A =
    val request = container.select[RequestContextController].get
    request.activate()
    try body
    finally request.deactivate()

  "A container" should "give a page the add-ins that have views" in {
    val addIns = container.select[BrowserAddIns].get
    addIns.registry.addIns.map(_.manifest.name) shouldBe Vector("Shop")
    addIns.view(PartKey("shop.shoes")) shouldBe defined
  }

  it should "ask the filter in each request" in {
    val addIns = container.select[BrowserAddIns].get
    inRequest {
      container.select[Features].get.switchOn("shop")
      addIns.offered.map(_.title) shouldBe Vector("shoes", "books")
    }
    inRequest(addIns.offered shouldBe empty)
  }
