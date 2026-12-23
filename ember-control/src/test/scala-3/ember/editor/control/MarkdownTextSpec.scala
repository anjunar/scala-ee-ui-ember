package ember.editor.control

import com.anjunar.scalaee.property.Property
import com.anjunar.scalaee.ui.browser.testkit.TestRoot
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.ClassDsl.{classes, classes_=}
import com.anjunar.scalaee.ui.ssr.UiServer
import ember.editor.control.MarkdownText.markdownText
import ember.editor.ui.UiTurns
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

final class MarkdownTextSpec extends AnyFlatSpec with UiTurns with Matchers {

  private def shown(source: String, pictures: MediaUrlPolicy = MediaUrlPolicy.internal): String =
    UiServer
      .renderToString() {
        new EditorRoot {
          override protected def content(using AbstractComponent): Unit =
            markdownText(source, pictures) { classes = "prose" }
        }
      }
      .replaceAll("<!--.*?-->", "")

  "Markdown for readers" should "be the HTML of the text and nothing of an editor" in {
    val html = shown("## Karte\n\nEin **starker** [Kaffee](https://example.org).\n")
    html should include("<div class=\"prose\">")
    html should include("<h2><span>Karte</span></h2>")
    html should include("<strong>starker</strong>")
    html should include("href=\"https://example.org\"")
    html should not include "data-ember"
    html should not include "contenteditable"
    html should not include "white-space"
  }

  it should "keep a list within a list" in {
    val html = shown("- eins\n- zwei\n  - tiefer\n")
    html should include regex "<li>.*zwei.*<ul>.*tiefer.*</ul>.*</li>"
  }

  it should "show a table and a piece of code" in {
    val html =
      shown("| Sorte | Preis |\n| --- | --- |\n| Filter | 2 |\n\n```scala\nval a = 1\n```\n")
    html should include("Filter")
    html should include("<table")
    html should include regex "<pre[^>]*><code>.*val a = 1"
  }

  it should "let nothing through that a visitor could want to do" in {
    for (
      text <- Seq(
        "<script>alert(1)</script>",
        "[x](javascript:alert(1))",
        "![x](javascript:alert(1))",
        "![x](https://example.org/a.png)",
        "<img src=x onerror=alert(1)>"
      )
    ) {
      val html = shown(s"Vorher\n\n$text\n\nNachher")
      withClue(html) {
        html should include("Vorher")
        html should include("Nachher")
        html should not include "<script"
        html should not include "<img"
        html should not include "href=\"javascript"
      }
    }
  }

  it should "show the pictures of the page and no others" in {
    val media = MediaUrlPolicy.matching("/media/.+")
    shown("![Bild](/media/a.png)", media) should include("src=\"/media/a.png\"")
    shown("![Bild](/other/a.png)", media) should not include "<img"
  }

  it should "follow a text that changes, and be empty for none" in {
    val source = Property("eins")
    val root   = new TestRoot()
    val page   = Runtime.mountRoot(
      new EditorRoot {
        override protected def content(using AbstractComponent): Unit = markdownText(source) {}
      },
      root,
      UiServer.environment()
    )
    root.element.textContent should include("eins")
    source.set("**zwei**")
    root.element.textContent should not include "eins"
    root.element.find("strong").map(_.textContent) shouldBe Seq("zwei")
    source.set(null)
    root.element.textContent shouldBe ""
    Runtime.unmount(page)
  }
}
