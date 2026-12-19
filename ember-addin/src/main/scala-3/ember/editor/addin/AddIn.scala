package ember.editor.addin

import ember.editor.core.{EditorContractViolation, Extension, NodeIdGenerator}
import ember.editor.html.HtmlSupport
import ember.editor.json.JsonSupport

/** What an add-in is called.
  *
  * @param version
  *   the version of the code, for people; documents carry the version of each part's settings
  * @param name
  *   the name people see
  */
final case class AddInManifest(id: AddInId, version: String, name: String)

/** A module of an application in Ember's documents: the parts it offers and the records it has,
  * without a view.
  *
  * A document stores parts by their names and settings, and this says what they mean. The same
  * value serves the editor, a page and a server that checks what it stores. Views, ribbon and panes
  * are added per platform (`BrowserAddIn` in `ember-browser-addin`).
  *
  * An add-in holds no state of a user. An application gives its add-ins to an [[AddInRegistry]], by
  * hand or through CDI (`ember-addin-cdi`).
  */
trait AddIn:

  def manifest: AddInManifest

  def parts: Vector[PartType[?]] = Vector.empty

  /** The kinds of records documents can be written for. */
  def sources: Vector[RecordSource] = Vector.empty

  /** Nodes of its own, for the rare add-in whose content has an inside the editor edits. Most need
    * none: a part covers what only the add-in changes. A document with such nodes does not load
    * where the add-in is missing, unless the reader preserves unknown nodes.
    */
  def extensions(generator: NodeIdGenerator): Vector[Extension] = Vector.empty

  /** The JSON of [[extensions]]' nodes. */
  def json: JsonSupport = JsonSupport.of()

  /** The HTML of [[extensions]]' nodes. */
  def html: HtmlSupport = HtmlSupport.empty

/** Which of the known parts an application offers.
  *
  * Known means the code can show a part; offered means this application does: an author finds it in
  * the catalogue and a reader sees it. A part that is known and not offered stays in a document
  * that has it. There an editor shows a placeholder and a reader nothing, until it is offered
  * again.
  */
trait AddInFilter:
  def offers(addIn: AddIn, part: PartType[?]): Boolean

object AddInFilter:

  /** Everything that is known. */
  val all: AddInFilter = (_, _) => true

/** What a payload means to an application. */
enum PartReading:

  /** A part this application knows, with its settings. Settings of an older version are read into
    * today's; the document keeps the old ones until the part is changed.
    */
  case Known[S](part: PartType[S], settings: S) extends PartReading

  /** No such add-in here, or it has no such part. */
  case Unknown

  /** The settings were written by a newer version of the part. */
  case Newer(part: PartType[?])

  /** The part cannot read its settings. */
  case Invalid(part: PartType[?], error: PartSettingsError)

object PartReading:

  /** The settings of a payload as `part` reads them, for a caller that has the part itself, such as
    * a view of it. The payload is one of this part's.
    */
  def settingsOf[S](part: PartType[S], payload: PartPayload): Either[PartReading, S] =
    if payload.version > part.version then Left(PartReading.Newer(part))
    else
      part.codec
        .decode(
          payload.version,
          payload.settings,
          ember.editor.core.DiagnosticPath.field("settings")
        )
        .left
        .map(error => PartReading.Invalid(part, PartSettingsError(part.key, error)))

/** Settings a part cannot read. */
final case class PartSettingsError(key: PartKey, reason: ember.editor.core.EditorError)
    extends ember.editor.core.EditorError:
  def message: String = s"The settings of the part `$key` cannot be read: ${reason.render}"

/** The add-ins an application knows. */
final class AddInRegistry private (
    val addIns: Vector[AddIn],
    byKey: Map[PartKey, (AddIn, PartType[?])]
):

  def part(key: PartKey): Option[PartType[?]] = byKey.get(key).map(_._2)

  def addInOf(key: PartKey): Option[AddIn] = byKey.get(key).map(_._1)

  /** The kind of records of this name, with its add-in. */
  def source(kind: String): Option[(AddIn, RecordSource)] = addIns.iterator
    .flatMap(addIn => addIn.sources.iterator.filter(_.kind == kind).map(addIn -> _))
    .nextOption()

  /** The parts an application offers, in the order of its add-ins. */
  def offered(filter: AddInFilter): Vector[(AddIn, PartType[?])] =
    for
      addIn <- addIns
      part  <- addIn.parts
      if filter.offers(addIn, part)
    yield (addIn, part)

  /** The name a part is shown with: its title, or its key where the part is unknown. */
  def titleOf(key: PartKey): String = part(key).fold(key.value)(_.title)

  def read(payload: PartPayload): PartReading = part(payload.key) match
    case None       => PartReading.Unknown
    case Some(part) => readAs(part, payload)

  private def readAs[S](part: PartType[S], payload: PartPayload): PartReading =
    PartReading.settingsOf(part, payload).fold(identity, PartReading.Known(part, _))

object AddInRegistry:

  val empty: AddInRegistry = new AddInRegistry(Vector.empty, Map.empty)

  /** The registry of these add-ins. Two add-ins of one id, two parts of one key, a part that does
    * not carry its add-in's id, two kinds of records of one name and two fields of one name in a
    * kind are mistakes of the application and throw.
    */
  def of(addIns: Iterable[AddIn]): AddInRegistry =
    val all     = addIns.toVector
    val parts   = all.flatMap(addIn => addIn.parts.map(part => (addIn, part)))
    val sources = all.flatMap(_.sources)

    val problems =
      repeated(all.map(_.manifest.id.value)).map(id => s"the add-in `$id` is there twice") ++
        repeated(parts.map(_._2.key.value)).map(key => s"the part `$key` is there twice") ++
        parts.collect {
          case (addIn, part) if part.key.addIn != addIn.manifest.id =>
            s"the part `${part.key}` belongs to another add-in than `${addIn.manifest.id.value}`"
        } ++
        repeated(sources.map(_.kind)).map(kind => s"the records `$kind` are there twice") ++
        sources.flatMap(source =>
          repeated(source.fields.map(_.name)).map(name =>
            s"the records `${source.kind}` have the field `$name` twice"
          )
        )
    if problems.nonEmpty then
      throw EditorContractViolation(
        problems.mkString("The add-ins do not fit together: ", ", ", ".")
      )

    new AddInRegistry(all, parts.map((addIn, part) => part.key -> (addIn, part)).toMap)

  def apply(addIns: AddIn*): AddInRegistry = of(addIns)

  private def repeated(names: Vector[String]): Vector[String] =
    names.diff(names.distinct).distinct
