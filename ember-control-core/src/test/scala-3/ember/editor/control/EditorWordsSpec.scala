package ember.editor.control

import com.anjunar.scalaee.ui.i18n.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

final class EditorWordsSpec extends AnyFlatSpec with Matchers {
  private val german = I18nLocale("de")
  private val french = I18nLocale("fr")

  private def page(words: (RuntimeMessage, String)*)(locale: I18nLocale): I18nResolver =
    new I18nResolver(
      MessageCatalog(
        words.map((message, text) => I18n.entry(message.key).translations(locale -> text))*
      )
    )

  "The program" should "have its own words where the page has none" in {
    EditorWords.write(page()(german), german) shouldBe ""
    val words = EditorWords.read("", german)
    words.resolve(EditorMessages.bold, german) shouldBe "Fett"
    words.resolve(EditorMessages.bold, I18nLocale.En) shouldBe "Bold"
  }

  it should "say what the page says instead, and only that" in {
    val said = EditorWords.write(
      page(
        EditorMessages.bold         -> "Kräftig",
        EditorMessages.italic       -> "Kursiv",
        EditorMessages.uploading(0) -> "Noch {count}\nBilder"
      )(german),
      german
    )
    // The program says "Kursiv" already.
    said.linesIterator should have size 2
    val words = EditorWords.read(said, german)
    words.resolve(EditorMessages.bold, german) shouldBe "Kräftig"
    words.resolve(EditorMessages.italic, german) shouldBe "Kursiv"
    words.resolve(EditorMessages.uploading(2), german) shouldBe "Noch 2 Bilder"
  }

  it should "learn a language that it does not know, for the country as for the language" in {
    val catalogue = page(EditorMessages.bold -> "Gras")(french)
    for (locale <- Seq(french, I18nLocale("fr-CA"))) {
      val words = EditorWords.read(EditorWords.write(catalogue, locale), locale)
      words.resolve(EditorMessages.bold, locale) shouldBe "Gras"
      words.resolve(EditorMessages.italic, locale) shouldBe "Italic"
    }
  }

  it should "make nothing of what it cannot read" in {
    EditorWords.read("no tab\n\t\nUnknown\tx", german).resolve(EditorMessages.bold, german) shouldBe
      "Fett"
  }

  "The addresses of pictures" should "be those of the expression, and of this site" in {
    val media = MediaUrlPolicy.matching("/media/[0-9a-f]+\\.png")
    media.pattern shouldBe Some("/media/[0-9a-f]+\\.png")
    MediaUrlPolicy.checked(media, "/media/00ff.png") shouldBe Some(
      MediaReference("/media/00ff.png")
    )
    MediaUrlPolicy.checked(media, "/media/00ff.png?x") shouldBe None
    MediaUrlPolicy.checked(media, "/x/media/00ff.png") shouldBe None
    MediaUrlPolicy.checked(MediaUrlPolicy.matching(".*"), "https://example.org/a.png") shouldBe None
    MediaUrlPolicy.checked(MediaUrlPolicy.matching(".*"), "//example.org/a.png") shouldBe None
    MediaUrlPolicy.internal.pattern shouldBe None
  }
}
