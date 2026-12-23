package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.AbstractComponent
import ember.editor.addin.{PartProblem, PartType}
import ember.editor.core.EditorError

/** The windows of an application, for the settings of parts.
  *
  * The editor opens the settings in a modal dialog, over which nothing else of the page can stand.
  * A form that opens a window itself, to crop a picture in or to choose a date, therefore needs one
  * of the application's, and an application may want its own for every form.
  *
  * In an editor with an inspector the form stands in that, and there is neither dialog nor window,
  * but for a form the application takes for itself.
  */
trait PartWindows:

  /** Whether this form belongs into a window of the application although the editor has an
    * inspector: one that needs more width than a pane has. [[open]] then opens it.
    */
  def takes(form: PartForm[?]): Boolean = false

  /** Opens the settings in a window of the application and answers how it is closed; `None` leaves
    * them to the editor's dialog.
    *
    * @param owner
    *   the component the editor was mounted for, in whose tree the form belongs
    */
  def open(settings: PartSettings[?])(using owner: AbstractComponent): Option[() => Unit]

object PartWindows:

  /** Every form in the editor's dialog. */
  val none: PartWindows = new PartWindows:
    def open(settings: PartSettings[?])(using AbstractComponent): Option[() => Unit] = None

/** The settings of one part that are being changed: what a window shows and what it can do.
  *
  * A window has the part's title, the form's component and what is wrong with the settings. It
  * tells the form once it is visible ([[PartForm.shown]]), and tells [[closed]] when it is gone.
  */
final class PartSettings[S] private[browseraddin] (
    val part: PartType[S],
    val form: PartForm[S],
    submit: S => Either[EditorError, Unit],
    whenClosed: () => Unit
):

  private var gone = false

  /** Takes the settings over into the document, or says what is wrong with them, one problem per
    * line: the form cannot be read, or the part finds them incomplete (`PartType.check`). The
    * window stays open then.
    */
  def apply(): Either[String, Unit] = take(form.settings)

  /** [[apply]] with settings that were read in another way than from the form's component, such as
    * from the values of its fields ([[FieldsForm.read]]).
    */
  def take(read: Either[PartProblem, S]): Either[String, Unit] = for
    settings <- read.left.map(_.message)
    _        <- part.check(settings).map(_.message) match
      case Vector() => Right(())
      case problems => Left(problems.mkString("\n"))
    _ <- submit(settings).left.map(_.message)
  yield ()

  /** The window is gone, by whatever way: the editor has the focus again. */
  def closed(): Unit = if !gone then
    gone = true
    whenClosed()
