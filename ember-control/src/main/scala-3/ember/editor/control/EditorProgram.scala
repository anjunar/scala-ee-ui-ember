package ember.editor.control

import com.anjunar.scalaee.ui.html.HeadEntry

/** The program with which a browser shows an [[Editor]] of a page that has none itself: one that
  * runs on a server, or one in the browser that keeps the editor out of its own program.
  *
  * {{{
  * val program = EditorProgram(
  *   Seq(HeadEntry.module("/markdown-editor.js"), HeadEntry.styleSheet("/markdown-editor.css")),
  *   pictures = Some("/pictures")
  * )
  *
  * editor(_.description) {
  *   editorProgram = program
  *   basePlugin()
  *   listPlugin()
  * }
  * }}}
  *
  * The page keeps the control as it is: its value, its plug-ins, its checks. Until the program is
  * there, and where it does not come, the author writes Markdown into a text area.
  *
  * @param code
  *   what the browser needs: the program and the styles beside this class
  *   ([[EditorProgram.Script]], [[EditorProgram.Styles]]), which the application serves
  * @param pictures
  *   an address of the application's that takes the pictures an author chooses from a file, pastes
  *   or drops: it gets a `POST` with the picture, its type as `Content-Type` and its name,
  *   percent-encoded, as `X-File-Name`, and answers with the address for the text, as text. Without
  *   one an author can only name pictures that have an address already. It stands for the control's
  *   `mediaUploader`, which is one for a page in the browser
  */
final case class EditorProgram(code: Seq[HeadEntry], pictures: Option[String] = None)

object EditorProgram {

  /** The program, as a resource beside this class in the JAR for the JVM. */
  val Script: String = "markdown-editor.js"

  /** Its style sheet, beside it. It has the look of the text area, too. */
  val Styles: String = "markdown-editor.css"
}
