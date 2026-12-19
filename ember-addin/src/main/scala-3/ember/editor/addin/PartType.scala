package ember.editor.addin

import ember.editor.core.DiagnosticPath
import ember.editor.json.{DecodeError, JsonValue}

/** Where a part stands. */
enum Placement:

  /** Among the blocks: between paragraphs, in a cell, in a list item. */
  case Block

  /** In a line of text, like a picture. */
  case Inline

/** A part an add-in offers: a list of products, a booking form, a video.
  *
  * The document stores the key, the version and the settings; what the part shows comes from the
  * add-in's view on each platform (`ember-browser-addin`, `ember-fx-addin`). This description has
  * no view, so that a server can check and read a document without one.
  *
  * @tparam S
  *   the settings of one part, an immutable value
  */
trait PartType[S]:

  def key: PartKey

  /** The version of the settings this code writes. It goes up when their JSON changes in a way an
    * older reader would misread; [[codec]] reads the versions before it.
    */
  def version: Int = 1

  def placement: Placement

  /** The name people see in the catalogue and in a placeholder. Asked each time it is shown, so it
    * may follow the language of the page.
    */
  def title: String

  /** The settings of a part that was just inserted. */
  def defaults: S

  def codec: SettingsCodec[S]

  /** What is wrong with settings the codec reads: no product chosen, a date in the past. A form
    * shows it and a publisher may refuse it; a commit does not, as an author fills a part step by
    * step.
    */
  def check(settings: S): Vector[PartProblem] = Vector.empty

  /** What the settings point at, for a clean-up of media and a check of links. */
  def references(settings: S): Vector[PartReference] = Vector.empty

  /** The part in words, for outputs without the add-in, for search and for assistive tools. The
    * commands of [[AddInCommands]] write it into the document with the settings.
    */
  def text(settings: S): String

/** Something wrong with a part's settings.
  *
  * @param field
  *   the setting it is about, when it is about one
  */
final case class PartProblem(message: String, field: Option[String] = None)

/** What a part points at. */
enum PartReference:

  /** A medium, by the id the application's media store gave it. */
  case Media(id: String)

  /** A record of a feature: `Record("shop.product", "42")`. */
  case Record(kind: String, id: String)

  /** An address. */
  case Link(url: String)

/** The JSON of a part's settings. */
trait SettingsCodec[S]:

  def encode(settings: S): JsonValue.Obj

  /** Reads settings of `version`, this part's or an older one. Never asked about a newer one: the
    * registry answers [[PartReading.Newer]] before it would.
    */
  def decode(
      version: Int,
      settings: JsonValue.Obj,
      at: DiagnosticPath
  ): Either[DecodeError, S]

object SettingsCodec:

  /** A codec from its two directions, for settings that still have their first version. */
  def of[S](write: S => JsonValue.Obj)(
      read: (JsonValue.Obj, DiagnosticPath) => Either[DecodeError, S]
  ): SettingsCodec[S] = versioned(write)((_, settings, at) => read(settings, at))

  /** A codec whose reader knows the versions before this one. */
  def versioned[S](write: S => JsonValue.Obj)(
      read: (Int, JsonValue.Obj, DiagnosticPath) => Either[DecodeError, S]
  ): SettingsCodec[S] = new SettingsCodec[S]:
    def encode(settings: S): JsonValue.Obj = write(settings)

    def decode(
        version: Int,
        settings: JsonValue.Obj,
        at: DiagnosticPath
    ): Either[DecodeError, S] = read(version, settings, at)

  /** A setting that is one of these words, as the variant of a look is. */
  def choice(
      settings: JsonValue.Obj,
      name: String,
      known: Iterable[String],
      at: DiagnosticPath
  ): Either[DecodeError, String] = settings
    .string(name, at)
    .flatMap(value =>
      Either.cond(
        known.exists(_ == value),
        value,
        DecodeError.InvalidValue(value, at.field(name))
      )
    )

  /** A setting that is a list of objects, as the pictures of a gallery are. */
  def list[A](settings: JsonValue.Obj, name: String, at: DiagnosticPath)(
      read: (JsonValue.Obj, DiagnosticPath) => Either[DecodeError, A]
  ): Either[DecodeError, Vector[A]] = settings
    .array(name, at)
    .flatMap(
      _.zipWithIndex.foldLeft[Either[DecodeError, Vector[A]]](Right(Vector.empty)) {
        case (done, (value, index)) =>
          val here = at.field(name).index(index)
          for
            before <- done
            entry  <- value.asObject(here)
            read   <- read(entry, here)
          yield before :+ read
      }
    )

  /** For a part without settings. */
  val none: SettingsCodec[Unit] = of[Unit](_ => JsonValue.obj())((_, _) => Right(()))
