package ember.editor.island

import ember.editor.document.DocumentViews
import ember.editor.html.RenderProfile
import ember.editor.ui.{DocumentView, UiTurns}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** The documents of a page's editor, on a server and in a browser: both store them and show them as
  * an application with Ember 3.7.0 did in the browser, character by character ([[Ember37]]).
  */
final class EveryPageSpec extends AnyFlatSpec with Matchers with UiTurns:

  private val documents = PageDocuments(PageFormat(), EveryPage.addIns.profile, EveryPage.pictures)
  private val pages     = EveryPage.all(documents.schema)
  private val views     = DocumentViews.of(documents.profile)

  "The pages" should "have every node, mark and property of the format" in {
    val written = pages.map((_, page) => documents.write(page)).mkString
    val json    = documents.profile.json
    val names   = json.codecs.map(_.nodeType.typeId.value) ++
      json.marks.codecs.map(_.markId.value) ++ json.properties.codecs.map(_.propertyId.value)
    names.filterNot(name => written.contains(s"\"$name\"")) shouldBe empty
    pages.map(_._1).toSet shouldBe Ember37.all.keySet
  }

  pages.foreach { (name, page) =>
    val (json, html) = Ember37.all(name)

    s"The page `$name`" should "be stored as 3.7.0 stores it, which reads it therefore" in {
      documents.write(page) shouldBe json
    }

    it should "be read as 3.7.0 has stored it" in {
      documents.read(json) shouldBe Right(page)
    }

    it should "look as it does with 3.7.0" in {
      DocumentView.renderToHtml(page, views) shouldBe html
    }

    it should "look the same from what was stored" in {
      documents.read(json).map(DocumentView.renderToHtml(_, views, RenderProfile.Content)) shouldBe
        Right(html)
    }
  }
