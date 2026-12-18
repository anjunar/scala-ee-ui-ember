package ember.editor.addincdi

import com.anjunar.scalaee.cdi.inject.Instance
import com.anjunar.scalaee.cdi.se.{SeContainer, SeContainerInitializer}
import ember.editor.addin.*
import org.scalatest.BeforeAndAfterAll
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The registry of a deployment, on the JVM and on Scala.js. */
final class AddInsSpec extends AnyFlatSpec with Matchers with BeforeAndAfterAll:

  private var container: SeContainer = null

  override def beforeAll(): Unit = container = SeContainerInitializer().initialize()
  override def afterAll(): Unit  = container.close()

  "A container" should "find the add-ins of its modules as beans" in {
    val found: Instance[AddIn] = container.select[AddIn]
    found.iterator.map(_.manifest.id.value).toSet shouldBe Set("blog", "shop")
  }

  it should "give an application their registry, always the same one" in {
    val registry = container.select[AddInRegistry].get
    registry.addIns.map(_.manifest.name) shouldBe Vector("Blog", "Shop")
    registry.part(PartKey("shop.books")).map(_.title) shouldBe Some("books")
    registry.titleOf(PartKey("blog.posts")) shouldBe "Posts"
    container.select[AddInRegistry].get should be theSameInstanceAs registry
  }

  it should "not start with two add-ins of one name" in {
    BlogName.value = "shop"
    try
      val error = intercept[Throwable](SeContainerInitializer().initialize())
      Iterator
        .iterate(error)(_.getCause)
        .takeWhile(_ != null)
        .map(_.getMessage)
        .mkString("; ") should include("the add-in `shop` is there twice")
    finally BlogName.value = "blog"
  }
