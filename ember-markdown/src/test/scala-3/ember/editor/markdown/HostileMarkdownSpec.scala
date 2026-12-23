package ember.editor.markdown

import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Texts that somebody has written to see whether the parser survives them. Each is an answer or an
  * error of the parser, and there in no time: a pattern that recurses on the JVM or begins anew at
  * every character does not come to one.
  */
final class HostileMarkdownSpec extends AnyFlatSpec with Matchers {

  private val characters = 50000

  private def of(piece: String): String = piece * (characters / piece.length)

  private val texts = Seq(
    "stars"                       -> of("*"),
    "stars with a blank"          -> of("* "),
    "lines that are almost rules" -> (of("- ") + "a"),
    "backticks"                   -> of("`"),
    "a fence that is none"        -> (of("`") + " `"),
    "quotes in quotes"            -> of(">"),
    "blanks within a heading"     -> ("# a" + of(" ") + "b"),
    "blanks within a text"        -> ("a" + of(" ") + "b"),
    "blanks before a line's end"  -> ("a" + of(" ") + "b\nc"),
    "marks in a heading"          -> ("# a" + of(" #") + "b"),
    "emphasis"                    -> of("*a"),
    "emphasis that only opens"    -> of("**a "),
    "underscores"                 -> of("_a "),
    "brackets"                    -> of("["),
    "brackets in pairs"           -> (of("[") + of("]")),
    "links that only open"        -> of("[a]("),
    "pictures that only open"     -> of("![a]("),
    "a destination that opens"    -> ("[a](<" + of("a")),
    "a title that opens"          -> ("[a](b \"" + of("a")),
    "a title of escapes"          -> ("[a](b \"" + of("\\\"")),
    "a long title"                -> ("[a](b \"" + of("a") + "\")"),
    "comments that only open"     -> ("a" + of("<!--")),
    "instructions that only open" -> ("a" + of("<?")),
    "declarations that only open" -> ("a" + of("<!A")),
    "a tag of attributes"         -> ("a <a" + of(" b=c") + ">"),
    "a tag of a line's own"       -> ("<a" + of(" b") + ">"),
    "a tag that only opens"       -> ("<a" + of(" b")),
    "an address of an e-mail"     -> ("<a@a" + of(".a") + ">"),
    "entities"                    -> of("&"),
    "escapes"                     -> of("\\"),
    "a table"                     -> ("|" + of("a|") + "\n|" + of("-|"))
  )

  "The parser" should "come to an end whatever it is given" in {
    for (name, text) <- texts do
      val start = System.nanoTime()
      withClue(s"$name: ") {
        Markdown.parseSyntax(text, MarkdownProfile.commonMarkSafeWithTables).fold(_.render, _ => "")
      }
      val milliseconds = (System.nanoTime() - start) / 1000000
      info(s"$name: $milliseconds ms")
      withClue(s"$name: ")(milliseconds should be < 5000L)
  }

  it should "take the marks off that close a heading, and no others" in {
    def heading(source: String): String =
      Markdown
        .parseSyntax(source)
        .toOption
        .get
        .document
        .toString
    heading("# a ##  ") should include("a")
    heading("# a ##  ") should not include "#"
    heading("# a#") should include("a#")
    heading("# a \\#") should include("#")
    heading("## ##") should not include "#"
  }
}
