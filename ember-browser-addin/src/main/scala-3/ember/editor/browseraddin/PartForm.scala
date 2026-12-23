package ember.editor.browseraddin

import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.addin.PartProblem
import ember.editor.toolbar.{FormFields, FormSection}
import org.scalajs.dom

import scala.concurrent.{ExecutionContext, Future}

/** The form of a part's settings: any component, and what its fields say when the author is done.
  *
  * An editor with an inspector shows it there, beside the document, and takes over what the author
  * changes at once; any other shows it in a dialog with OK and Cancel. For a few plain fields
  * [[PartForm.fields]] builds one, which looks like the editor's own dialogs; [[PartForm.loading]]
  * does where a field offers something that has to be loaded first.
  */
trait PartForm[S]:

  /** The form, made once and not mounted yet. It stands in a `form` element: a button in it that is
    * no submit button says so.
    */
  def component: AbstractComponent

  /** The settings as the form has them now, or what keeps it from having any: a number that is
    * none. The dialog shows it and stays open; the inspector shows it below the form. Asked as
    * often as the form may have changed, so it changes nothing itself.
    */
  def settings: Either[PartProblem, S]

  /** Told once the dialog shows: for the focus, for a width that has to be measured. */
  def shown(): Unit = ()

  /** Told in place of [[shown]] once the form stands in an inspector, where the author goes on
    * writing in the document: for a width that has to be measured. The focus is not the form's.
    */
  def placed(): Unit = ()

/** A form of plain fields, as [[PartForm.fields]] and [[PartForm.loading]] make them. What it shows
  * and what it reads is data, so that something else than its component may show it as well: an
  * editor in the browser that belongs to a page on a server (`ember-island`).
  */
trait FieldsForm[S] extends PartForm[S]:

  /** The fields, as soon as there are any. */
  def sections: Future[Vector[FormSection]]

  /** The settings that these values of the fields say, by their keys, or why they say none. */
  def read(values: Map[String, String]): Either[PartProblem, S]

object PartForm:

  /** A form of plain fields, drawn as the editor's dialogs are: a [[FieldsForm]], though the result
    * type stays the one that 3.7 had.
    *
    * @param read
    *   the settings from the fields' values by key, as `DialogForm.submit` gets them
    */
  def fields[S](sections: FormSection*)(
      read: Map[String, String] => Either[PartProblem, S]
  ): PartForm[S] =
    val (plain, understood) = (sections.toVector, read)
    new FieldsForm[S]:

      private lazy val box = new FieldBox(_.fill(plain))

      def sections: Future[Vector[FormSection]] = Future.successful(plain)

      def read(values: Map[String, String]): Either[PartProblem, S] = understood(values)

      def component: AbstractComponent = box

      def settings: Either[PartProblem, S] = read(box.values.getOrElse(Map.empty))

      override def shown(): Unit  = box.shown(focus = true)
      override def placed(): Unit = box.shown(focus = false)

  /** As [[fields]], for fields that offer what has to be loaded first: a blog's tags, the shops of
    * a site. Until that is there the form is empty, and stays so if it cannot be loaded; the
    * settings are then the ones it began with.
    *
    * @param offered
    *   what the fields need, asked for once, when the form is shown
    */
  def loading[A, S](before: S)(offered: => Future[A])(sections: A => Vector[FormSection])(
      read: Map[String, String] => Either[PartProblem, S]
  )(using ExecutionContext): PartForm[S] =
    val (made, understood) = (sections, read)
    new FieldsForm[S]:

      // Asked for with the first who wants to know.
      lazy val sections: Future[Vector[FormSection]] = offered.map(made)

      private lazy val box = new FieldBox(box => sections.foreach(box.fill))

      def read(values: Map[String, String]): Either[PartProblem, S] = understood(values)

      def component: AbstractComponent = box

      def settings: Either[PartProblem, S] = box.values.fold(Right(before))(read)

      override def shown(): Unit  = box.shown(focus = true)
      override def placed(): Unit = box.shown(focus = false)

  /** The fields of a form, as soon as there are any. */
  private final class FieldBox(start: FieldBox => Unit) extends ElementComponent:
    val tagName = "div"

    private var fields  = Option.empty[FormFields]
    private var visible = false
    private var focuses = false

    override def compose(): Unit =
      addClass("ember-part-fields")
      start(this)

    def fill(sections: Vector[FormSection]): Unit =
      if !isDisposed then
        val made = new FormFields(sections)
        made.mountInto(this)
        fields = Some(made)
        if visible then settle(made)

    /** The fields' values by key, once there are fields. */
    def values: Option[Map[String, String]] = fields.map(_.values)

    def shown(focus: Boolean): Unit =
      visible = true
      focuses = focus
      fields.foreach(settle)

    // The labels are measured and the first field gets the focus in a visible element.
    private def settle(made: FormFields): Unit =
      DomNodes.option(host).foreach { element =>
        made.shown(element.asInstanceOf[dom.HTMLElement])
        if focuses then made.focus()
      }
