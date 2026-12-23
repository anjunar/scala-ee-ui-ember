package ember.editor.control

import com.anjunar.scalaee.ui.i18n.{I18nLocale, I18nResolver, RuntimeMessage}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Asks the JVM which messages there are, so that none is forgotten. */
final class EditorTranslationsSpec extends AnyFlatSpec with Matchers {

  private def example(kind: Class[?]): AnyRef =
    if (kind == classOf[Int]) Int.box(3) else "x"

  private val all = EditorMessages.getClass.getDeclaredMethods.toVector
    .filter(method => method.getReturnType == classOf[RuntimeMessage] && !method.isSynthetic)
    .map(method => method.invoke(EditorMessages, method.getParameterTypes.map(example)*))
    .collect { case message: RuntimeMessage => message }

  "The words of the control" should "all be there in German" in {
    all.size should be > 60
    val translated = EditorTranslations.german.map(_._1.key).toSet
    all.map(_.key).filterNot(translated) shouldBe empty
  }

  it should "keep what a message has to say" in {
    val german = new I18nResolver(EditorTranslations.catalog)
    german.resolve(EditorMessages.uploading(3), I18nLocale("de")) should include("3")
    german.resolve(EditorMessages.imageRefused("a.png"), I18nLocale("de")) should include("a.png")
    german.resolve(EditorMessages.markdownFallback("weil"), I18nLocale("de")) should include("weil")
  }
}
