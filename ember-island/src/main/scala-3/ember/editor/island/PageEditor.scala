package ember.editor.island

import com.anjunar.scalaee.property.{Property, ReadOnlyProperty, computed}
import com.anjunar.scalaee.ui.browser.UiEvent
import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.dsl.DslLayer
import com.anjunar.scalaee.ui.dsl.DslLayer.{child, render}
import com.anjunar.scalaee.ui.forms.{Control, Converter, FieldBinding, Form, FormController, Formular, IslandInput, ServerViolation}
import com.anjunar.scalaee.ui.html.EventDsl.on
import com.anjunar.scalaee.ui.html.Island.give
import com.anjunar.scalaee.ui.html.{ElementComponent, HeadEntry}
import com.anjunar.scalaee.ui.statement.{dynamic, foreach}
import ember.editor.addin.{PartNode, PartPayload}
import ember.editor.browseraddin.{BrowserAddIns, FieldsForm, PartSettings}
import ember.editor.core.*
import ember.editor.html.RenderProfile
import ember.editor.json.JsonValue
import ember.editor.sdt.RegionKey
import ember.editor.web.WebPiece

import java.util.UUID
import scala.util.control.NonFatal
import scala.util.{Failure, Success}

/** The big editor for documents of the web as a field of a page: bands and grids, the parts of
  * add-ins, the inspector with the settings of what is selected (docs/ISLAND.md). The editor runs
  * in the browser, in an element of its own; the page may run there too, or on a server, and has
  * everything the application brings: the add-ins with what they show and ask, the commands, what
  * is saved.
  *
  * {{{
  * form(page) {
  *   pageEditor(_.content, PageFormat(), addIns, PageEditorOptions(language = "de"), code.entries*) {
  *     editor.document.observe(...)
  *   }
  * }
  * }}}
  *
  * The value of the field is the document as Ember's JSON, and empty as long as nothing has been
  * written. It comes from the user's browser, as every field's: [[document]] says whether it is a
  * document of this format, and that is what a page saves.
  *
  * The parts of the document are components of this page, made with the same views its visitors see
  * (`PartView.show`), in an element that is not shown; the editor shows what they look like at
  * their places. The settings of a part stand in the inspector where its form is one of plain
  * fields (`FieldsForm`), and in a window of the page's where it is any other. Either way the part
  * checks them here.
  *
  * A form in a part, such as one to write to the site, is a form in this element: put the editor
  * outside of the page's own `form` element, as a `standalone` field, where parts have such forms.
  *
  * @param code
  *   what the browser needs for the editor: the program and the styles beside this class
  *   ([[PageEditor.Program]], [[PageEditor.Styles]]), or an application's own
  */
final class PageEditor private[island] (
    binding: FieldBinding,
    standalone: Boolean,
    format: PageFormat,
    addIns: BrowserAddIns,
    start: PageEditorOptions,
    code: Seq[HeadEntry]
) extends ElementComponent:

  import PageEditor.{Shown, Unregistered}
  import Protocol.{inner, node, number, text}

  val tagName = "div"

  /** What the editor is like. */
  val options: Property[PageEditorOptions] = Property(start)

  /** The documents of this editor's format. */
  val documents: PageDocuments = PageDocuments(format, addIns.profile)

  /** The field in the page's form. */
  val control: IslandInput =
    new IslandInput(Names.TagName, binding.name, code, standalone)

  private val content = Property[Either[String, Document]](Right(documents.empty))
  private val shown   = Property(Vector.empty[Shown])
  private val at      = Property((Option.empty[NodeId], Option.empty[String]))
  private val chosen  = Property(Option.empty[Selection])
  private val trouble = Property(Option.empty[String])

  /** The document as the page has it now, or what keeps the value from being one. */
  def document: ReadOnlyProperty[Either[String, Document]] = content

  /** The part that is selected, if one is. */
  val part: ReadOnlyProperty[Option[PartNode]] = computed {
    for
      id    <- at()._1
      page  <- content().toOption
      found <- page.node(id).collect { case part: PartNode => part }
    yield found
  }

  /** The region the cursor is in, or the selected part, if it is in one. */
  val region: ReadOnlyProperty[Option[RegionKey]] = computed(at()._2.flatMap(RegionKey.parse))

  /** The cursor, or what is selected, when the author last used a command of the page's. */
  def selection: ReadOnlyProperty[Option[Selection]] = chosen

  /** Why the browser cannot show the document, if it cannot. The value stays as it is. */
  def problem: ReadOnlyProperty[Option[String]] = trouble

  // -----------------------------------------------------------------------------------------------
  // What the page wants done
  // -----------------------------------------------------------------------------------------------

  private val orders = Property(Orders(UUID.randomUUID().toString, Vector.empty))
  private var last   = 0

  private def order(next: Order): Unit =
    last += 1
    orders.set(orders.get.copy(waiting = orders.get.waiting :+ (last -> next)))

  /** Puts a piece of a page behind what the author is in, as one step of the history. */
  def insert(piece: WebPiece): Unit = order(
    Order.Piece(
      documents.write(piece.page),
      piece.keys.toVector.map((from, to) => from.value -> to.value)
    )
  )

  /** Puts a merge field at the cursor. */
  def insertField(name: String): Unit = order(Order.Field(name))

  /** Gives a part of the document other settings, as one step of the history. */
  def change(part: NodeId, payload: PartPayload): Unit = order(Order.Change(part, payload))

  /** Shows a region of the page and puts the cursor into it. */
  def goTo(region: RegionKey): Unit = order(Order.Go(region.value))

  /** Makes the part that is alone in a region one of this layout only (`RegionCommands.ToDevice`).
    */
  def toDevice(region: RegionKey): Unit = order(Order.ToDevice(region.value))

  /** Makes a part of this layout only content again (`RegionCommands.ToContent`). */
  def toContent(part: NodeId): Unit = order(Order.ToContent(part))

  /** Says something where the editor says why something cannot be done. */
  def announce(text: String): Unit = order(Order.Say(text))

  // -----------------------------------------------------------------------------------------------
  // The document
  // -----------------------------------------------------------------------------------------------

  private def take(json: String): Unit =
    val read = if json == null || json.isEmpty then Right(documents.empty) else documents.read(json)
    content.set(read)
    // What cannot be read has no parts to show; those of before stay, the author may undo.
    read.foreach(page => shown.set(PartNode.all(page).map(Shown(_, page))))

  // A preview that fails is one that shows nothing: the page and its editor go on.
  private def preview(part: Shown)(using AbstractComponent): Unit =
    try
      addIns
        .show(part.node, part.document, RenderProfile.Editor)
        .foreach(component => child(component) {})
    catch
      case NonFatal(error) =>
        environment.errors.handle(error, s"the preview of `${part.node.payload.key}`")

  // -----------------------------------------------------------------------------------------------
  // The settings of a part
  // -----------------------------------------------------------------------------------------------

  private val form   = Property("")
  private val answer = Property("")
  private val window = Property(Option.empty[PartSettings[?]])
  private var asked  = Option.empty[(NodeId, PartPayload)]

  /** Sends the fields for the settings a part has now, unless the editor has them. */
  private def offer(part: Option[PartNode]): Unit =
    val now = part.map(found => found.id -> found.payload)
    if now != asked then
      asked = now
      val sections = for
        found  <- part
        page   <- content.get.toOption
        fields <- addIns.formOf(found, page).collect { case fields: FieldsForm[?] => fields }
      yield (found, fields.sections)
      sections match
        case None                   => form.set("")
        case Some((found, offered)) =>
          offered.onComplete { result =>
            if !isDisposed && asked == now then
              result match
                case Success(sections) =>
                  form.set(Protocol.write(AskedForm(found.id, found.payload, sections).json))
                case Failure(error) =>
                  environment.errors.handle(error, s"the form of `${found.payload.key}`")
          }(using environment.executionContext)

  private def partOf(node: NodeId): Option[(PartNode, Document)] = for
    page <- content.get.toOption
    part <- page.node(node).collect { case part: PartNode => part }
  yield (part, page)

  /** What the values of a form make of a part's settings. The part checks them. */
  private def read(turn: Int, node: NodeId, values: Map[String, String]): Unit =
    for
      (part, page) <- partOf(node)
      said         <- answered(part, page, values)
    do answer.set(Protocol.write(Answered(turn, said).json))

  private def answered(
      part: PartNode,
      page: Document,
      values: Map[String, String]
  ): Option[Either[String, PartPayload]] =
    var taken = Option.empty[PartPayload]

    def takeFrom[S](settings: PartSettings[S]): Option[Either[String, Unit]] = settings.form match
      case fields: FieldsForm[S @unchecked] => Some(settings.take(fields.read(values)))
      case _                                => None

    addIns
      .settings(part, page) { payload =>
        taken = Some(payload)
        Right(())
      }
      .flatMap(takeFrom(_))
      .map(_.flatMap(_ => taken.toRight("")))

  private def open(node: NodeId): Unit = partOf(node).foreach { (part, page) =>
    window.set(None)
    var end      = () => window.set(None)
    val settings = addIns.settings(part, page)(
      payload =>
        change(node, payload)
        Right(())
      ,
      () =>
        end()
        order(Order.Closed(node))
    )
    settings match
      case None    => order(Order.Closed(node))
      case Some(s) =>
        options.get.windows.open(s)(using this) match
          case Some(close) => end = close
          case None        => window.set(Some(s))
  }

  // -----------------------------------------------------------------------------------------------
  // The page's controls
  // -----------------------------------------------------------------------------------------------

  /** How each control and each section is now, by its id. */
  private def states: ReadOnlyProperty[String] = computed {
    import Protocol.obj
    val now      = options()
    val controls = now.controls.map {
      case command: PageCommand =>
        val on = command.on.map(on => JsonValue.Bool(on()))
        command.id -> obj("enabled" -> command.enabled(), "on" -> on)
      case choice: PageChoice =>
        choice.id -> obj("enabled" -> choice.enabled(), "value" -> choice.value())
    }
    val sections = now.sections.map(section => section.id -> section.shown())
    Protocol.write(obj("controls" -> obj(controls*), "sections" -> obj(sections*)))
  }

  private def use(id: String, value: Option[String]): Unit =
    // What cannot be used now cannot be used by somebody who asks for it past the button either.
    options.get.controls.find(_.id == id).filter(_.enabled.get).foreach {
      case command: PageCommand => command.run()
      case choice: PageChoice   =>
        value.filter(value => choice.values.exists(_._1 == value)).foreach(choice.choose)
    }

  // -----------------------------------------------------------------------------------------------

  override def compose(): Unit = render(this) {
    addClass("ember-page-field")
    IslandInput.bound(control, binding) {
      own(control.value.observe(take))
      own(part.observe(offer))

      give(Names.Setup, options.map(now => Protocol.write(Setup.of(format, addIns, now).json)))
      give(Names.Theme, options.map(_.theme.key))
      give(Names.States, states)
      give(Names.Form, form)
      give(Names.Answer, answer)
      give(Names.Waiting, orders.map(orders => Protocol.write(orders.json)))

      // Its document has other parts: the page has the value now, and not at the next pause.
      on(Names.Parts)(current)
      hear(Names.Placed)(said => at.set((said.node("part"), said.text("region"))))
      hear(Names.Settings) { said =>
        for
          turn   <- said.number("turn")
          node   <- said.node("node")
          values <- said.inner("values")
        do
          read(
            turn,
            node,
            values.fields.collect { case (key, JsonValue.Str(value)) =>
              key -> value
            }.toMap
          )
      }
      hear(Names.Window)(_.node("node").foreach(open))
      hear(Names.Command) { said =>
        chosen.set(said.inner("selection").flatMap(Protocol.selection))
        said.text("id").foreach(use(_, said.text("value")))
      }
      hear(Names.Done) { said =>
        for
          page   <- said.text("page") if page == orders.get.page
          number <- said.number("number")
        do orders.set(orders.get.copy(waiting = orders.get.waiting.filter(_._1 > number)))
      }
      on(Names.Failed)(event => trouble.set(Some(event.detail).filter(_.nonEmpty)))
    }
    child(new Previews) {
      foreach(shown, (part: Shown) => part.key) { part =>
        child(new PreviewOf(part.get.node.id))(preview(part.get))
      }
    }
    dynamic(window)(_.foreach(settings => child(new PartWindow(settings, options.get.language)) {}))
  }

  private def hear(event: String)(take: Protocol.Said => Unit)(using IslandInput): Unit =
    on(event) { said =>
      current(said)
      Protocol.read(said.detail).foreach(take)
    }

  /** The document as it is with this event. The field takes it at a pause of the author's, and what
    * the editor says otherwise is about the document of now.
    */
  private def current(event: UiEvent): Unit =
    if control.editable && event.value != control.value.get then
      control.dirtyProperty.set(true)
      control.value.set(event.value)

  /** The parts of the document as components of the page, for the editor to look at. They stand
    * behind it: what they name by an id is found in the editor first.
    */
  private final class Previews extends ElementComponent:
    val tagName                  = "div"
    override def compose(): Unit =
      setAttribute(Names.Previews, "")
      setAttribute("hidden", "")
      setAttribute("inert", "")
      Form.FormContext.provide(Unregistered)(using this)

  private final class PreviewOf(node: NodeId) extends ElementComponent:
    val tagName                  = "div"
    override def compose(): Unit = setAttribute(Names.Preview, node.value)

object PageEditor:

  /** The program of the editor in the browser, as a resource beside this class in the JAR for the
    * JVM. With Scala EE Remote:
    *
    * {{{
    * val code = IslandCode("page-editor", classOf[PageEditor], PageEditor.Program, PageEditor.Styles)
    *   .withInlineStyles
    *
    * RemoteSettings().addIslands(code)
    * }}}
    */
  val Program: String = "page-editor.js"

  /** Its style sheet, beside it. */
  val Styles: String = "page-editor.css"

  /** An editor for the member that `selector` names. */
  inline def pageEditor[M, V](using form: Formular[M])(
      inline selector: M => ReadOnlyProperty[V],
      format: PageFormat,
      addIns: BrowserAddIns,
      options: PageEditorOptions,
      code: HeadEntry*
  )(body: PageEditor ?=> Unit)(using
      parent: AbstractComponent,
      converter: Converter[V, String]
  ): PageEditor =
    bound(IslandInput.binding(selector), standalone = false, format, addIns, options, code)(body)

  /** An editor bound by name to a `String` holder, or `standalone`, without a form: its value is
    * then [[PageEditor.control]]'s.
    */
  def pageEditor(
      name: String,
      format: PageFormat,
      addIns: BrowserAddIns,
      options: PageEditorOptions,
      code: Seq[HeadEntry],
      standalone: Boolean
  )(body: PageEditor ?=> Unit)(using AbstractComponent): PageEditor =
    bound(FieldBinding.byName(name), standalone, format, addIns, options, code)(body)

  /** For `pageEditor`. */
  def bound(
      binding: FieldBinding,
      standalone: Boolean,
      format: PageFormat,
      addIns: BrowserAddIns,
      options: PageEditorOptions,
      code: Seq[HeadEntry]
  )(body: PageEditor ?=> Unit)(using AbstractComponent): PageEditor =
    DslLayer.child(new PageEditor(binding, standalone, format, addIns, options, code))(body)

  /** The editor whose block this is. */
  def editor(using editor: PageEditor): PageEditor = editor

  /** A part and the document it stands in. A change of its settings makes another preview, a change
    * around it does not.
    */
  private final case class Shown(node: PartNode, document: Document):
    def key: (NodeId, PartPayload) = (node.id, node.payload)

  /** The fields in the parts of a document are none of the form the document is a field of. */
  private object Unregistered extends FormController:
    def prefix: String                                                   = ""
    def register(field: Control[?]): Unit                                = ()
    def unregister(field: Control[?]): Unit                              = ()
    def validateBindings(): Seq[String]                                  = Nil
    def setServerViolations(violations: Seq[ServerViolation]): Unit      = ()
    def clearErrors(): Unit                                              = ()
    def resetInteractionState(): Unit                                    = ()
