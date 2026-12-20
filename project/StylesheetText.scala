import sbt.*

import java.nio.charset.StandardCharsets
import java.nio.file.Files

/** Writes a stylesheet, such as `ember-ribbon.css`, as a Scala string, `RibbonCss.text`, so that its module can put it
  * into the page without a request and the file stays the one source of it: an application with a strict content
  * security policy links the same file from the jar. Without its comments and its indentation, which only a reader
  * needs.
  */
object StylesheetText {

  /** @param in
    *   the last part of the package, `ember.editor.<in>`, which alone sees the object
    * @param name
    *   the object's name
    */
  def generate(css: File, target: File, in: String, name: String): Seq[File] = {
    val out  = target / "ember" / "editor" / in / s"$name.scala"
    val text = small(new String(Files.readAllBytes(css.toPath), StandardCharsets.UTF_8))
    if (text.contains("\"\"\"") || text.contains("\\u")) sys.error(s"${css.getName} cannot be written as a string.")
    val source =
      s"""package ember.editor.$in
         |
         |/** The text of `ember-ribbon.css`, generated from it by the build. */
         |private[$in] object $name:
         |
         |  val text: String = \"\"\"$text\"\"\"
         |""".stripMargin
    val unchanged = out.isFile && new String(Files.readAllBytes(out.toPath), StandardCharsets.UTF_8) == source
    if (!unchanged) {
      Files.createDirectories(out.toPath.getParent)
      Files.write(out.toPath, source.getBytes(StandardCharsets.UTF_8))
    }
    Seq(out)
  }

  private def small(css: String): String =
    css
      .replaceAll("(?s)/\\*.*?\\*/", "")
      .linesIterator
      .map(_.trim)
      .filter(_.nonEmpty)
      .mkString("\n")
}
