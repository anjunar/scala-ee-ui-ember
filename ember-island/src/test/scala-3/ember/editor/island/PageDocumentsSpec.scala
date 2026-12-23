package ember.editor.island

import ember.editor.core.*
import ember.editor.json.DecodeLimits
import ember.editor.richtext.ParagraphNode
import ember.editor.sdt.RegionRestNode
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What a page takes for a document of its editor's, and what it does not. */
final class PageDocumentsSpec extends AnyFlatSpec with Matchers:

  private def documents(format: PageFormat) =
    PageDocuments(format, EveryPage.addIns.profile, EveryPage.pictures)

  private val whole = documents(PageFormat())
  private val text  = documents(PageFormat(web = None, fields = false, regions = false))

  "An empty page" should "have the place of what no region of the layout holds" in {
    whole.empty.childrenOf(whole.empty.rootId) shouldBe Vector(RegionRestNode.fixedId)
    whole.read(whole.write(whole.empty)) shouldBe Right(whole.empty)
  }

  "An empty text" should "have a paragraph to write in" in {
    val empty = text.empty
    empty.childrenOf(empty.rootId).flatMap(empty.node).map(_.getClass) shouldBe
      Vector(classOf[ParagraphNode])
    text.read(text.write(empty)) shouldBe Right(empty)
  }

  "A document of a larger format" should "be refused with what it is refused for" in {
    val pages = EveryPage.all(whole.schema).toMap
    Vector("bands", "text", "regions").foreach { name =>
      val refused = text.read(whole.write(pages(name)))
      withClue(name)(refused.left.map(_.nonEmpty) shouldBe Left(true))
    }
  }

  "What is no document" should "be refused" in
    Vector("", "{}", "[]", "<p>Hallo</p>", """{"format":"ember.document"}""")
      .foreach(said => withClue(said)(whole.read(said).isLeft shouldBe true))

  "A document that is larger than a page may be" should "be refused before it is read" in {
    val json  = whole.write(EveryPage.all(whole.schema).toMap.apply("bands"))
    val small = new PageDocuments(whole.profile, DecodeLimits(maxSourceChars = json.length - 1))
    small.read(json).isLeft shouldBe true
    new PageDocuments(whole.profile, DecodeLimits(maxSourceChars = json.length))
      .read(json)
      .isRight shouldBe true
  }
