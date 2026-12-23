package ember.editor.island.client

import com.anjunar.scalaee.property.{ReadOnlyProperty, Subscription}
import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.ElementComponent
import ember.editor.addin.{PartPayload, PartProblem}
import ember.editor.browseraddin.{FieldsForm, PartForm, PartSettings, PartWindows}
import ember.editor.core.NodeId
import ember.editor.island.{Answered, AskedForm, Names, Protocol}
import ember.editor.json.JsonValue
import ember.editor.toolbar.FormSection

import scala.concurrent.Promise
import scala.scalajs.js
import scala.scalajs.concurrent.JSExecutionContext.Implicits.queue

/** Tells the page of an event of the editor's, with what there is to say. */
private[client] type PageTold = (String, JsonValue.Obj) => Unit

/** The settings of parts between the inspector and the page: the page says which fields there are
  * and what their values make of the settings, and the fields stand here.
  *
  * The page answers later, and the author does not wait for it: who has changed a field and goes on
  * writing has the change all the same.
  *
  * @param change
  *   gives a part the settings that a form asked for that is not there any more, or says what is
  *   wrong with them
  */
private[client] final class PageSettings(
    tell: PageTold,
    offered: ReadOnlyProperty[String],
    answers: ReadOnlyProperty[String]
)(change: (NodeId, Either[String, PartPayload]) => Unit):

  import PageSettings.Question

  // An editor in another document of the same page counts from elsewhere: an answer that is the same
  // as the last one there would not be heard here.
  private var turn    = (js.Math.random() * 1e9).toInt
  private var waiting = Map.empty[NodeId, Question]

  /** Ends with the island. */
  val listening: Subscription = answers.onChange((_, text) =>
    for
      answer        <- Protocol.read(text).flatMap(Answered.read)
      (node, asked) <- waiting.find(_._2.turn == answer.turn)
    do
      waiting -= node
      if !asked.hear(answer) then change(node, answer.said)
  )

  /** Asks another page what the one before has not answered any more. */
  def askAgain(): Unit =
    waiting.values.toVector.sortBy(_.turn).foreach(asked => tell(Names.Settings, asked.said))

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

    private val sections                                 = Promise[Vector[FormSection]]()
    private var asked                                    = Option.empty[Map[String, String]]
    private var said: Either[PartProblem, JsonValue.Obj] = Right(payload.settings)

    private lazy val fields =
      PartForm.loading(payload.settings)(sections.future)(identity)(read)

    // The values the fields begin with are those of the settings there are.
    private def read(values: Map[String, String]): Either[PartProblem, JsonValue.Obj] =
      if asked.isEmpty then asked = Some(values)
      else if !asked.contains(values) then
        asked = Some(values)
        turn += 1
        val question = Protocol.obj(
          "turn"   -> turn,
          "node"   -> node.value,
          "values" -> JsonValue.Obj(
            values.toVector.map((key, value) => key -> JsonValue.Str(value))
          )
        )
        // The values are all there are: an earlier question about this part is none any more.
        waiting += node -> Question(turn, question, hear)
        tell(Names.Settings, question)
      said

    private lazy val box = new ElementComponent:
      val tagName                  = "div"
      override def compose(): Unit =
        addClass("ember-part-fields")
        Runtime.mount(fields.component, this)
        // Read as soon as they are there, a step behind the component: the inspector does so later,
        // and would take what the author has entered by then for what they began with.
        fields match
          case form: FieldsForm[JsonValue.Obj] =>
            form.sections.map(identity).foreach(_ => if !isDisposed then form.settings: Unit)
          case _ => ()
        own(offered.observe(text => Protocol.read(text).flatMap(AskedForm.read).foreach(take)))

      // That of other settings is one from before or for another part.
      private def take(form: AskedForm): Unit =
        if form.node == node && form.payload.settings == payload.settings &&
          form.payload.version == payload.version
        then sections.trySuccess(form.sections): Unit

    /** Whether the form is there and the inspector takes the answer from it. */
    private def hear(answer: Answered): Boolean =
      !box.isDisposed && {
        said = answer.said.map(_.settings).left.map(PartProblem(_))
        answer.said.foreach(learn)
        // The inspector reads a form whose elements have changed.
        box.setAttribute("data-answer", answer.turn.toString)
        true
      }

    def component: AbstractComponent                 = box
    def settings: Either[PartProblem, JsonValue.Obj] = fields.settings
    override def shown(): Unit                       = fields.shown()
    override def placed(): Unit                      = fields.placed()

private[client] object PageSettings:

  /** What the page has not answered yet.
    *
    * @param hear
    *   gives the answer to the form that asked, unless that is gone
    */
  private final case class Question(turn: Int, said: JsonValue.Obj, hear: Answered => Boolean)

/** The form of a part whose settings the page shows in a window. */
private[client] final class WindowForm(val node: NodeId) extends PartForm[JsonValue.Obj]:
  def component: AbstractComponent = new ElementComponent:
    val tagName = "div"

  def settings: Either[PartProblem, JsonValue.Obj] = Left(PartProblem(""))

/** The windows of the page. */
private[client] final class PageWindows(tell: PageTold) extends PartWindows:

  private var open = Option.empty[(NodeId, PartSettings[?])]

  override def takes(form: PartForm[?]): Boolean = form.isInstanceOf[WindowForm]

  def open(settings: PartSettings[?])(using AbstractComponent): Option[() => Unit] =
    settings.form match
      case form: WindowForm =>
        open = Some(form.node -> settings)
        tell(Names.Window, Protocol.obj("node" -> form.node.value))
        Some(() => open = None)
      case _ => None

  /** The page has closed its window. */
  def closed(node: NodeId): Unit = end(open.filter(_._1 == node))

  /** Another page has no window of the one before. */
  def gone(): Unit = end(open)

  private def end(window: Option[(NodeId, PartSettings[?])]): Unit =
    window.foreach { (_, settings) =>
      open = None
      settings.closed()
    }
