package ember.editor.island.client

import com.anjunar.scalaee.property.ReadOnlyProperty
import com.anjunar.scalaee.ui.browser.IslandElement
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.addin.{PartPayload, PartProblem}
import ember.editor.browseraddin.{PartForm, PartSettings, PartWindows}
import ember.editor.core.NodeId
import ember.editor.island.{Answered, AskedForm, Names, Protocol}
import ember.editor.json.JsonValue
import ember.editor.toolbar.FormSection

import scala.concurrent.Promise
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** The settings of parts between the inspector and the page: the page says which fields there are
  * and what their values make of the settings, and the fields stand here.
  */
private[client] final class PageSettings(
    island: IslandElement,
    offered: ReadOnlyProperty[String],
    answers: ReadOnlyProperty[String]
):

  private var turn = 0

  /** The form of a part with these settings. It asks for its fields once it is shown.
    *
    * @param learn
    *   told of settings the page has made
    */
  def form(
      node: NodeId,
      payload: PartPayload,
      learn: PartPayload => Unit
  ): PartForm[JsonValue.Obj] = new Asking(node, payload, learn)

  private final class Asking(node: NodeId, payload: PartPayload, learn: PartPayload => Unit)
      extends PartForm[JsonValue.Obj]:

    private val sections = Promise[Vector[FormSection]]()
    private var asked    = Option.empty[Map[String, String]]
    private var number   = 0
    private var said: Either[PartProblem, JsonValue.Obj] = Right(payload.settings)

    private lazy val fields =
      PartForm.loading(payload.settings)(sections.future)(identity)(read)

    // The values the fields begin with are those of the settings there are.
    private def read(values: Map[String, String]): Either[PartProblem, JsonValue.Obj] =
      if asked.isEmpty then asked = Some(values)
      else if !asked.contains(values) then
        asked = Some(values)
        turn += 1
        number = turn
        island.tell(
          Names.Settings,
          Protocol.write(
            Protocol.obj(
              "turn"   -> number,
              "node"   -> node.value,
              "values" -> JsonValue.Obj(
                values.toVector.map((key, value) => key -> JsonValue.Str(value))
              )
            )
          )
        )
      said

    private lazy val box = new ElementComponent:
      val tagName                  = "div"
      override def compose(): Unit =
        addClass("ember-part-fields")
        Runtime.mount(fields.component, this)
        own(offered.observe(text => Protocol.read(text).flatMap(AskedForm.read).foreach(take)))
        own(answers.onChange((_, text) => Protocol.read(text).flatMap(Answered.read).foreach(hear)))

      // That of other settings is one from before or for another part.
      private def take(form: AskedForm): Unit =
        if form.node == node && form.payload.settings == payload.settings &&
          form.payload.version == payload.version
        then sections.trySuccess(form.sections): Unit

      private def hear(answer: Answered): Unit = if answer.turn == number then
        said = answer.said.map(_.settings).left.map(PartProblem(_))
        answer.said.foreach(learn)
        // The inspector reads a form whose elements have changed.
        setAttribute("data-answer", number.toString)

    def component: AbstractComponent                 = box
    def settings: Either[PartProblem, JsonValue.Obj] = fields.settings
    override def shown(): Unit                       = fields.shown()
    override def placed(): Unit                      = fields.placed()

/** The form of a part whose settings the page shows in a window. */
private[client] final class WindowForm(val node: NodeId) extends PartForm[JsonValue.Obj]:
  def component: AbstractComponent = new ElementComponent:
    val tagName = "div"

  def settings: Either[PartProblem, JsonValue.Obj] = Left(PartProblem(""))

/** The windows of the page. */
private[client] final class PageWindows(island: IslandElement) extends PartWindows:

  private var open = Option.empty[(NodeId, PartSettings[?])]

  override def takes(form: PartForm[?]): Boolean = form.isInstanceOf[WindowForm]

  def open(settings: PartSettings[?])(using AbstractComponent): Option[() => Unit] =
    settings.form match
      case form: WindowForm =>
        open = Some(form.node -> settings)
        island.tell(Names.Window, Protocol.write(Protocol.obj("node" -> form.node.value)))
        Some(() => open = None)
      case _ => None

  /** The page has closed its window. */
  def closed(node: NodeId): Unit =
    open.filter(_._1 == node).foreach { (_, settings) =>
      open = None
      settings.closed()
    }
