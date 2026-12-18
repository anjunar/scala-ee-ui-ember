package ember.editor.demo.addin

import ember.editor.addin.*
import ember.editor.json.JsonValue

/** The tone of a notice: its colour and the word over it. */
enum Tone(val key: String, val label: String):
  case Note    extends Tone("note", "Hinweis")
  case Tip     extends Tone("tip", "Tipp")
  case Warning extends Tone("warning", "Achtung")

object Tone:
  def of(key: String): Tone = Tone.values.find(_.key == key).getOrElse(Tone.Note)

/** The settings of a notice. */
final case class Notice(tone: Tone, title: String, text: String)

/** The settings of a progress bar in a line: a name and how much is done, in percent. */
final case class Progress(label: String, percent: Int)

/** The example add-in of both demos: a notice in a box, and a progress bar in a line of text. What
  * stands here has no view: a server that reads the document needs no more. The browser demo shows
  * the parts with `NoticeViews`; the JavaFX demo shows their placeholders.
  */
object NoticeAddIn extends AddIn:

  val manifest: AddInManifest = AddInManifest(AddInId("demo"), "1.0.0", "Hinweise")

  object NoticePart extends PartType[Notice]:
    val key: PartKey         = PartKey("demo.notice")
    val placement: Placement = Placement.Block
    def title: String        = "Hinweis"
    val defaults: Notice     = Notice(Tone.Note, "", "")

    def text(settings: Notice): String =
      Vector(settings.title, settings.text).filter(_.nonEmpty).mkString(" – ")

    override def check(settings: Notice): Vector[PartProblem] =
      if settings.title.nonEmpty || settings.text.nonEmpty then Vector.empty
      else Vector(PartProblem("Der Hinweis braucht einen Titel oder einen Text.", Some("title")))

    val codec: SettingsCodec[Notice] = SettingsCodec.of[Notice](notice =>
      JsonValue.obj(
        "tone"  -> JsonValue.Str(notice.tone.key),
        "title" -> JsonValue.Str(notice.title),
        "text"  -> JsonValue.Str(notice.text)
      )
    )((settings, at) =>
      for
        tone  <- settings.string("tone", at)
        title <- settings.string("title", at)
        text  <- settings.string("text", at)
      yield Notice(Tone.of(tone), title, text)
    )

  object ProgressPart extends PartType[Progress]:
    val key: PartKey                     = PartKey("demo.progress")
    val placement: Placement             = Placement.Inline
    def title: String                    = "Fortschritt"
    val defaults: Progress               = Progress("Fertig", 50)
    def text(settings: Progress): String = s"${settings.label} ${settings.percent} %"

    val codec: SettingsCodec[Progress] = SettingsCodec.of[Progress](progress =>
      JsonValue.obj(
        "label"   -> JsonValue.Str(progress.label),
        "percent" -> JsonValue.num(progress.percent)
      )
    )((settings, at) =>
      for
        label   <- settings.string("label", at)
        percent <- settings.int("percent", at)
      yield Progress(label, percent.max(0).min(100))
    )

  override val parts: Vector[PartType[?]] = Vector(NoticePart, ProgressPart)
