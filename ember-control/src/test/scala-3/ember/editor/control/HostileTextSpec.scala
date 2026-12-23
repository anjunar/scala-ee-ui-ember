package ember.editor.control

import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.ssr.UiServer
import ember.editor.control.Editor.*
import ember.editor.control.MarkdownText.markdownText
import ember.editor.ui.UiTurns
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What a visitor may leave behind, for a page that other visitors read: whatever it is, the page
  * is there, and soon. An expression that recurses once per character ends the page on the JVM, and
  * one that begins anew at every character ends the server.
  */
final class HostileTextSpec extends AnyFlatSpec with UiTurns with Matchers {
  private val characters = 20000

  private def of(piece: String): String = piece * (characters / piece.length)

  private def steps(count: Int)(line: Int => String): String =
    (0 until count).map(line).mkString("\n")

  private val texts = Seq(
    "quotes in quotes"              -> (of(">") + " a"),
    "a quote more in every line"    -> steps(190)(">" * _ + " a"),
    "lists in lists"                -> steps(190)(" " * 2 * _ + "- a"),
    "numbered lists in lists"       -> steps(150)(" " * 3 * _ + "1. a"),
    "marks of lists"                -> (of("- ") + "a"),
    "stars"                         -> (of("*") + "a"),
    "strong that only opens"        -> of("**a "),
    "emphasis"                      -> of("*a"),
    "marks in marks"                -> (of("**~~==") + "a" + of("==~~**")),
    "blanks within a heading"       -> ("# a" + of(" ") + "b"),
    "marks within a heading"        -> ("# a" + of(" #") + "b"),
    "blanks behind a dash"          -> ("-" + of(" ") + "a"),
    "brackets"                      -> of("["),
    "a bracket and a text"          -> ("[" + of("a")),
    "links that only open"          -> of("[a]("),
    "pictures that only open"       -> of("!["),
    "destinations that only open"   -> of("![a](<"),
    "escaped pictures"              -> of("\\!["),
    "a picture with a long text"    -> ("![" + of("a") + "](/a.png)"),
    "a picture with a long address" -> ("![a](/" + of("a") + ")"),
    "widths that only open"         -> of("![a](/b){width="),
    "backticks"                     -> (of("`") + "a"),
    "code that only opens"          -> of("a `"),
    "fences"                        -> of("```\n"),
    "a table"                       -> ("|" + of("a|") + "\n|" + of("---|") + "\n|" + of("a|")),
    "references"                    ->
      (steps(800)(i => s"[r$i]: /a$i") + "\n\n" + (0 until 800)
        .map(i => s"![x][r$i]")
        .mkString(" ")),
    "references that only open" -> ("[r]: /a\n\n" + of("[")),
    "escaped references"        -> ("[r]: /a\n\n" + of("\\[")),
    "tags that only open"       -> of("<a "),
    "comments that only open"   -> ("a" + of("<!--")),
    "escapes"                   -> of("\\"),
    "lines"                     -> of("a\n")
  )

  private def shown(body: AbstractComponent ?=> Unit): String =
    UiServer.renderToString()(new EditorRoot {
      override protected def content(using AbstractComponent): Unit = body
    })

  private def survives(show: String => AbstractComponent ?=> Unit): Unit =
    for ((name, text) <- texts) {
      val start = System.nanoTime()
      withClue(s"$name: ") { shown(show(text)) should not be empty }
      val milliseconds = (System.nanoTime() - start) / 1000000
      info(s"$name: $milliseconds ms")
      withClue(s"$name: ")(milliseconds should be < 5000L)
    }

  "A page" should "show whatever a visitor has written" in
    survives(source => markdownText(source) {})

  it should "show it in an editor that is read-only" in
    survives(source =>
      editor("text", standalone = true) {
        Editor.value = source
        editable = false
      }
    )

  it should "take it from one who writes" in
    survives(source => editor("text", standalone = true) { Editor.value = source })
}
