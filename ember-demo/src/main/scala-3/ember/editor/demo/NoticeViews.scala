package ember.editor.demo

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{Button, ElementComponent, TextComponent}
import ember.editor.addin.{AddIn, PartProblem, PartType}
import ember.editor.browseraddin.*
import ember.editor.demo.addin.*
import ember.editor.demo.addin.NoticeAddIn.{NoticePart, ProgressPart}
import ember.editor.toolbar.{FormField, FormOption, FormSection}

/** The demo's example add-in in the browser (`NoticeAddIn`): how a notice and a progress bar look,
  * their forms, and a pane with ready notices.
  */
object NoticeViews extends BrowserAddIn:

  def addIn: AddIn = NoticeAddIn

  private final class Box(val tagName: String, className: String)(content: Box => Unit)
      extends ElementComponent:
    override def compose(): Unit =
      addClass(className)
      content(this)

  private def words(tag: String, className: String, text: String): Box =
    new Box(tag, className)(self => Runtime.mount(TextComponent(text), self): Unit)

  private object NoticeView extends PartView[Notice]:
    val part: PartType[Notice] = NoticePart

    def show(settings: Notice, context: PartContext): AbstractComponent =
      new Box("aside", "demo-notice")(self =>
        self.addClass(s"demo-notice--${settings.tone.key}")
        Runtime.mount(words("strong", "demo-notice__tone", settings.tone.label), self)
        if settings.title.nonEmpty then
          Runtime.mount(words("p", "demo-notice__title", settings.title), self)
        if settings.text.nonEmpty then
          Runtime.mount(words("p", "demo-notice__text", settings.text), self)
      )

    override def form(settings: Notice, context: PartContext): Option[PartForm[Notice]] = Some(
      PartForm.fields[Notice](
        FormSection(
          "",
          Vector(
            FormField.Text("title", "Titel", settings.title, columns = 30),
            FormField.Choice(
              "tone",
              "Art",
              Tone.values.toVector.map(tone => FormOption(tone.key, tone.label)),
              settings.tone.key
            ),
            FormField.Lines("text", "Text", settings.text, rows = 4)
          )
        )
      )(values => Right(Notice(Tone.of(values("tone")), values("title").trim, values("text").trim)))
    )

  private object ProgressView extends PartView[Progress]:
    val part: PartType[Progress] = ProgressPart

    def show(settings: Progress, context: PartContext): AbstractComponent =
      new Box("span", "demo-progress")(self =>
        Runtime.mount(words("span", "demo-progress__label", settings.label), self)
        val bar = new Box("progress", "demo-progress__bar")(bar =>
          bar.setAttribute("max", "100")
          bar.setAttribute("value", settings.percent.toString)
          bar.setAttribute("aria-label", settings.label)
        )
        Runtime.mount(bar, self)
        Runtime.mount(words("span", "demo-progress__value", s"${settings.percent} %"), self): Unit
      )

    override def form(settings: Progress, context: PartContext): Option[PartForm[Progress]] = Some(
      PartForm.fields[Progress](
        FormSection(
          "",
          Vector(
            FormField.Text("label", "Beschriftung", settings.label, columns = 24),
            FormField.Text("percent", "Prozent", settings.percent.toString, columns = 4)
          )
        )
      )(values =>
        values("percent").trim.toIntOption
          .filter(percent => percent >= 0 && percent <= 100)
          .toRight(PartProblem("Der Wert ist eine Zahl von 0 bis 100.", Some("percent")))
          .map(Progress(values("label").trim, _))
      )
    )

  val views: Vector[PartView[?]] = Vector(NoticeView, ProgressView)

  private val ready: Vector[Notice] = Vector(
    Notice(Tone.Tip, "Tastatur", "Alt+F10 springt ins Menüband, Strg+F6 zum nächsten Bereich."),
    Notice(Tone.Note, "Entwurf", "Dieser Abschnitt ist noch nicht abgestimmt."),
    Notice(Tone.Warning, "Frist", "Bitte bis Ende des Monats zurückmelden.")
  )

  private object ReadyPane extends PaneType:
    val id            = "ready"
    def title: String = "Fertige Hinweise"

    def show(context: PaneContext): AbstractComponent = new Box("ul", "demo-notices")(list =>
      ready.foreach { notice =>
        val item = new Box("li", "demo-notices__item")(item =>
          val insert = new Button()
          Runtime.mount(insert, item)
          insert.buttonType("button")
          insert.label(s"${notice.tone.label}: ${notice.title}")
          insert.onClickHandler { _ =>
            context
              .insert(NoticePart, notice)
              .left
              .foreach(error => context.editor.announce(error.message))
          }: Unit
        )
        Runtime.mount(item, list)
      }
    )

  override val panes: Vector[PaneType] = Vector(ReadyPane)
