package ember.editor.control.client

import ember.editor.control.EditorIsland.View
import ember.editor.control.{ControlEditing, MediaUrlPolicy}
import ember.editor.core.*
import ember.editor.image.ImageNode
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

final class AuthorsPlaceSpec extends AnyFlatSpec with Matchers:

  private def text(source: String): Document =
    ControlEditing
      .read(source, MediaUrlPolicy.internal)
      .fold(error => fail(error.message), identity)

  private val first = text("Vorher.\n\n- eins\n- zwei **drei**\n")
  private val again = text("Vorher.\n\n- eins\n- zwei **drei**\n")

  private def words(document: Document): Vector[(NodeId, String)] =
    document.nodes.collect { case node: TextNode => node.id -> node.text }.toVector

  private def of(document: Document, word: String): NodeId =
    words(document).find(_._2 == word).get._1

  "A place" should "be found again in the same text" in:
    val selection = RangeSelection(
      Point.textBefore(of(first, "eins"), 1),
      Point.textBefore(of(first, "drei"), 4)
    )
    val place = AuthorsPlace(View.Text, AuthorsPlace.of(first, Some(selection)))
    val read  = AuthorsPlace.read(place.write)
    read shouldBe Some(place)
    read.get.in(again) match
      case Some(RangeSelection(anchor, focus)) =>
        anchor shouldBe Point.textBefore(of(again, "eins"), 1)
        focus shouldBe Point.textBefore(of(again, "drei"), 4)
      case other => fail(other.toString)

  it should "be a picture as well" in:
    val document = text("Bild: ![x](/a.png)\n")
    val picture  = document.nodes.collectFirst { case node: ImageNode => node.id }.get
    val place    =
      AuthorsPlace(View.Text, AuthorsPlace.of(document, Some(NodeSelection(Set(picture)))))
    AuthorsPlace.read(place.write).get.in(document) shouldBe Some(NodeSelection(Set(picture)))

  it should "be none in a text that has no such place" in:
    val place = AuthorsPlace(
      View.Text,
      AuthorsPlace.of(first, Some(RangeSelection.caret(Point.textBefore(of(first, "drei"), 4))))
    )
    place.in(text("Kurz.\n")) shouldBe None

  it should "be characters in the Markdown itself" in:
    val place = AuthorsPlace.inSource(3, 7)
    place.write shouldBe "source 3 7"
    AuthorsPlace.read("source 3 7").flatMap(_.inSource) shouldBe Some((3, 7))
    AuthorsPlace.read("source 3 7").flatMap(_.in(first)) shouldBe None

  it should "be read from anything" in:
    for said <- Seq(
        "",
        "text",
        "text a b",
        "text 0:t 0:t",
        "text 0:x1 0:x1",
        "text 9.9:t1 9.9:t1",
        "text 0 *",
        "text :: ::"
      )
    do withClue(said)(AuthorsPlace.read(said).flatMap(_.in(first)).toString should not be null)
    AuthorsPlace.read("elsewhere 1 2") shouldBe None
