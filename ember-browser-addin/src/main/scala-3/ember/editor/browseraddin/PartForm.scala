package ember.editor.browseraddin

import com.anjunar.scalaee.ui.browser.DomNodes
import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.addin.PartProblem
import ember.editor.toolbar.{FormFields, FormSection}
import org.scalajs.dom

/** The form of a part's settings: any component, and what its fields say when the author is done.
  *
  * The editor shows it in a dialog with OK and Cancel. For a few plain fields [[PartForm.fields]]
  * builds one, which looks like the editor's own dialogs.
  */
trait PartForm[S]:

  /** The form, made once and not mounted yet. It stands in a `form` element: a button in it that is
    * no submit button says so.
    */
  def component: AbstractComponent

  /** The settings as the form has them now, or what keeps it from having any: a number that is
    * none. The dialog shows it and stays open.
    */
  def settings: Either[PartProblem, S]

  /** Told once the dialog shows: for the focus, for a width that has to be measured. */
  def shown(): Unit = ()

object PartForm:

  /** A form of plain fields, drawn as the editor's dialogs are.
    *
    * @param read
    *   the settings from the fields' values by key, as `DialogForm.submit` gets them
    */
  def fields[S](sections: FormSection*)(
      read: Map[String, String] => Either[PartProblem, S]
  ): PartForm[S] = new PartForm[S]:

    private val inputs = new FormFields(sections.toVector)

    private val box = new ElementComponent:
      val tagName                  = "div"
      override def compose(): Unit =
        addClass("ember-part-fields")
        inputs.mountInto(this)

    def component: AbstractComponent = box

    def settings: Either[PartProblem, S] = read(inputs.values)

    override def shown(): Unit =
      DomNodes.option(box.host).foreach { element =>
        inputs.shown(element.asInstanceOf[dom.HTMLElement])
        inputs.focus()
      }
