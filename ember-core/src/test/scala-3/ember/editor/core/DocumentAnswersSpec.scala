package ember.editor.core

import ember.editor.foreign.CaptionNode
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

final class DocumentAnswersSpec extends AnyFlatSpec with Matchers {

  private val schema = Schema.unsafe(RootNode, TextNode, CaptionNode)
  private val root   = NodeId("root")

  // Equal documents, each one an object of its own.
  private def page(): Document = Document.unsafe(schema, root, Vector(RootNode(root, Vector.empty)))

  private final class Counted(places: Int) {
    private val answers                    = DocumentAnswers[Int](places)
    private var asked                      = 0
    def times: Int                         = asked
    def latest: Option[Int]                = answers.latest
    def keep(page: Document, a: Int): Unit = answers.keep(page, a)
    def of(page: Document): Int            = answers.of(page) { asked += 1; asked }
  }

  "Answers about documents" should "be worked out once for a document asked about again" in {
    val answers = Counted(1)
    val one     = page()
    answers.of(one) shouldBe 1
    answers.of(one) shouldBe 1
    answers.times shouldBe 1
  }

  they should "go by the document itself, not by one that equals it" in {
    val answers = Counted(2)
    answers.of(page()) shouldBe 1
    answers.of(page()) shouldBe 2
  }

  they should "stay beside each other as far as there are places, the oldest leaving first" in {
    val answers   = Counted(2)
    val (a, b, c) = (page(), page(), page())
    Vector(a, b, a, b).map(answers.of) shouldBe Vector(1, 2, 1, 2)
    Vector(c, b, a).map(answers.of) shouldBe Vector(3, 2, 4)
    Vector(a, c).map(answers.of) shouldBe Vector(4, 3)
  }

  they should "offer the last one to build the next one on, and take one from elsewhere" in {
    val answers = Counted(1)
    val one     = page()
    answers.latest shouldBe None
    answers.keep(one, 7)
    answers.latest shouldBe Some(7)
    answers.of(one) shouldBe 7
    answers.times shouldBe 0
  }
}
