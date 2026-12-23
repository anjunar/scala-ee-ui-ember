package ember.editor.island

import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.json.{DecodeLimits, JsonText, JsonValue}
import ember.editor.ribbon.Place
import ember.editor.toolbar.{FormField, FormOption, FormSection}

/** What the element is called, the page's properties of it and the editor's events. */
private[island] object Names:

  /** The name of the element. */
  final val TagName = "ember-page-editor"

  // The page's properties.
  final val Setup   = "setup"
  final val Theme   = "theme"
  final val States  = "states"
  final val Form    = "form"
  final val Answer  = "answer"
  final val Waiting = "orders"

  // The editor's events.
  final val Parts    = "parts"
  final val Placed   = "place"
  final val Settings = "settings"
  final val Window   = "window"
  final val Command  = "command"
  final val Done     = "done"
  final val Failed   = "failed"

  /** The attribute of the element with the previews of the parts, and that of one of them: the id
    * of its node.
    */
  final val Previews = "data-ember-previews"
  final val Preview  = "data-ember-preview"

/** What the page and the editor in the browser tell each other, beside the document itself, as
  * JSON. The page speaks through properties of the element and the editor through its events.
  *
  * A property says how something is, and never what is to happen, because of several values within
  * one turn the browser may see only the last. What is to happen are the [[Orders]]: they stay in
  * their property until the editor has said that it has seen them.
  *
  * What the editor says comes from the browser and may be anything: whatever cannot be read is as
  * if it had not been said.
  */
private[island] object Protocol:

  /** What the other side said. */
  type Said = JsonValue.Obj

  // -----------------------------------------------------------------------------------------------
  // JSON
  // -----------------------------------------------------------------------------------------------

  private val Limits = DecodeLimits(maxSourceChars = 4 * 1024 * 1024)

  def read(text: String): Option[JsonValue.Obj] =
    if text.isEmpty then None
    else JsonText.parse(text, Limits).toOption.collect { case found: JsonValue.Obj => found }

  def write(value: JsonValue): String = JsonText.render(value)

  extension (found: JsonValue.Obj)
    def text(name: String): Option[String] =
      found.get(name).collect { case JsonValue.Str(value) => value }

    def number(name: String): Option[Int] = found.get(name).collect {
      case JsonValue.Num(value) if value.isValidInt => value.toInt
    }

    def isOn(name: String): Boolean = found.get(name).contains(JsonValue.Bool(true))

    def inner(name: String): Option[JsonValue.Obj] =
      found.get(name).collect { case value: JsonValue.Obj => value }

    def all(name: String): Vector[JsonValue] =
      found.get(name).collect { case JsonValue.Arr(items) => items }.getOrElse(Vector.empty)

    def inners(name: String): Vector[JsonValue.Obj] =
      found.all(name).collect { case value: JsonValue.Obj => value }

    def texts(name: String): Vector[String] =
      found.all(name).collect { case JsonValue.Str(value) => value }

    def node(name: String): Option[NodeId] = found.text(name).filter(_.nonEmpty).map(NodeId(_))

  /** An object of what there is. */
  def obj(fields: (String, JsonValue | String | Int | Boolean | Option[JsonValue | String])*)
      : JsonValue.Obj = JsonValue.Obj(
    fields.toVector.flatMap((name, value) => valueOf(value).map(name -> _))
  )

  private def valueOf(
      value: JsonValue | String | Int | Boolean | Option[JsonValue | String]
  ): Option[JsonValue] = value match
    case found: Option[?] => found.flatMap(inner => valueOf(inner.asInstanceOf[JsonValue | String]))
    case json: JsonValue  => Some(json)
    case text: String     => Some(JsonValue.Str(text))
    case number: Int      => Some(JsonValue.num(number))
    case on: Boolean      => Some(JsonValue.Bool(on))

  def arr[A](items: Iterable[A])(write: A => JsonValue): JsonValue = JsonValue.arr(items.map(write))

  def texts(items: Iterable[String]): JsonValue = arr(items)(JsonValue.Str(_))

  // -----------------------------------------------------------------------------------------------
  // The parts
  // -----------------------------------------------------------------------------------------------

  def payload(of: PartPayload): JsonValue.Obj = obj(
    "key"      -> of.key.value,
    "version"  -> of.version,
    "settings" -> of.settings,
    "alt"      -> of.alt
  )

  def payload(from: JsonValue.Obj): Option[PartPayload] = for
    key      <- from.text("key").flatMap(PartKey.parse)
    version  <- from.number("version")
    settings <- from.inner("settings")
    payload  <- PartPayload.parse(key, version, settings, from.text("alt").getOrElse("")).toOption
  yield payload

  // -----------------------------------------------------------------------------------------------
  // Forms
  // -----------------------------------------------------------------------------------------------

  def section(of: FormSection): JsonValue =
    obj("label" -> of.label, "fields" -> arr(of.fields)(field))

  def section(from: JsonValue.Obj): FormSection =
    FormSection(from.text("label").getOrElse(""), from.inners("fields").flatMap(field))

  private def field(of: FormField): JsonValue =
    val rest = of match
      case FormField.Text(_, _, _, suggestions, columns) =>
        obj("kind" -> "text", "suggestions" -> texts(suggestions), "columns" -> columns)
      case FormField.Choice(_, _, options, _) =>
        obj("kind" -> "choice", "options" -> arr(options)(option))
      case _: FormField.Check                      => obj("kind" -> "check")
      case FormField.Lines(_, _, _, rows, columns) =>
        obj("kind" -> "lines", "rows" -> rows, "columns" -> columns)
      case FormField.Secret(_, _, columns, _) => obj("kind" -> "secret", "columns" -> columns)
    JsonValue.Obj(
      obj("key" -> of.key, "label" -> of.label, "value" -> of.value).fields ++ rest.fields
    )

  private def field(from: JsonValue.Obj): Option[FormField] =
    val label                     = from.text("label").getOrElse("")
    val value                     = from.text("value").getOrElse("")
    def number(name: String): Int = from.number(name).getOrElse(10)
    for
      key  <- from.text("key")
      kind <- from.text("kind")
      made <- kind match
        case "text" =>
          Some(FormField.Text(key, label, value, from.texts("suggestions"), number("columns")))
        case "choice" =>
          Some(FormField.Choice(key, label, from.inners("options").flatMap(option), value))
        case "check"  => Some(FormField.Check(key, label, value))
        case "lines"  => Some(FormField.Lines(key, label, value, number("rows"), number("columns")))
        case "secret" => Some(FormField.Secret(key, label, number("columns")))
        case _        => None
    yield made

  private def option(of: FormOption): JsonValue =
    obj("value" -> of.value, "label" -> of.label, "color" -> of.color.map(JsonValue.num))

  private def option(from: JsonValue.Obj): Option[FormOption] = from
    .text("value")
    .map(FormOption(_, from.text("label").getOrElse(""), from.number("color")))

  // -----------------------------------------------------------------------------------------------
  // What is selected
  // -----------------------------------------------------------------------------------------------

  /** Where the cursor is, or what is selected as a whole. A selection of another kind, such as
    * cells of a table, has no words here.
    */
  def selection(of: Option[Selection]): Option[JsonValue.Obj] = of.collect {
    case RangeSelection(anchor, focus) => obj("anchor" -> point(anchor), "focus" -> point(focus))
    case NodeSelection(nodes)          => obj("nodes" -> texts(nodes.toVector.map(_.value)))
  }

  def selection(from: JsonValue.Obj): Option[Selection] =
    val range = for
      anchor <- from.inner("anchor").flatMap(point)
      focus  <- from.inner("focus").flatMap(point)
    yield RangeSelection(anchor, focus)
    range.orElse(
      Some(from.texts("nodes").filter(_.nonEmpty).map(NodeId(_)).toSet)
        .filter(_.nonEmpty)
        .map(NodeSelection(_))
    )

  private def point(of: Point): JsonValue = obj(
    "node"   -> of.owner.value,
    "text"   -> (of match { case _: Point.Text => true; case _ => false }),
    "at"     -> of.offset,
    "before" -> (of.affinity == Affinity.Before)
  )

  private def point(from: JsonValue.Obj): Option[Point] =
    val affinity = if from.isOn("before") then Affinity.Before else Affinity.After
    for
      node <- from.node("node")
      at   <- from.number("at").filter(_ >= 0)
    yield
      if from.isOn("text") then Point.Text(node, at, affinity)
      else Point.Children(node, at, affinity)

  // -----------------------------------------------------------------------------------------------
  // The ribbon
  // -----------------------------------------------------------------------------------------------

  def place(of: Place): JsonValue = of match
    case Place.First            => obj("kind" -> "first")
    case Place.Last             => obj("kind" -> "last")
    case Place.Before(others*)  => obj("kind" -> "before", "ids" -> texts(others))
    case Place.After(others*)   => obj("kind" -> "after", "ids" -> texts(others))

  def place(from: JsonValue.Obj): Place = from.text("kind") match
    case Some("first")  => Place.First
    case Some("before") => Place.Before(from.texts("ids")*)
    case Some("after")  => Place.After(from.texts("ids")*)
    case _              => Place.Last

/** A form of the page's for the settings of one part, as they are in the document. */
private[island] final case class AskedForm(
    node: NodeId,
    payload: PartPayload,
    sections: Vector[FormSection]
):
  def json: JsonValue = Protocol.obj(
    "node"     -> node.value,
    "part"     -> Protocol.payload(payload),
    "sections" -> Protocol.arr(sections)(Protocol.section)
  )

private[island] object AskedForm:
  import Protocol.*

  def read(from: JsonValue.Obj): Option[AskedForm] = for
    node <- from.node("node")
    part <- from.inner("part").flatMap(Protocol.payload)
  yield AskedForm(node, part, from.inners("sections").map(Protocol.section))

/** What the page says to the values of a form: the settings they make, or what is wrong. The number
  * is that of the question.
  */
private[island] final case class Answered(turn: Int, said: Either[String, PartPayload]):
  def json: JsonValue = Protocol.obj(
    "turn"    -> turn,
    "problem" -> said.left.toOption,
    "part"    -> said.toOption.map(Protocol.payload)
  )

private[island] object Answered:
  import Protocol.*

  def read(from: JsonValue.Obj): Option[Answered] = for
    turn <- from.number("turn")
    said <- from
      .text("problem")
      .map(Left(_))
      .orElse(from.inner("part").flatMap(Protocol.payload).map(Right(_)))
  yield Answered(turn, said)

/** Something the page wants to happen in the editor. */
private[island] enum Order:

  /** A piece of a page behind what the author is in (`WebCommands.InsertPiece`): the JSON of its
    * document, and the names its regions get.
    */
  case Piece(document: String, keys: Vector[(String, String)])

  /** A merge field at the cursor. */
  case Field(name: String)

  /** Other settings for a part, from a window of the page's. */
  case Change(node: NodeId, payload: PartPayload)

  /** The window of the page's with the settings of a part is gone. */
  case Closed(node: NodeId)

  /** Shows a region and puts the cursor into it. */
  case Go(region: String)

  /** Gives the part in a region a place in the layout alone, or makes it content again. */
  case ToDevice(region: String)
  case ToContent(node: NodeId)

  /** Says something where the editor says why something cannot be done. */
  case Say(text: String)

private[island] object Order:
  import Protocol.*

  def json(of: Order): JsonValue.Obj = of match
    case Piece(document, keys) =>
      obj("do" -> "piece", "document" -> document, "keys" -> arr(keys)((a, b) => texts(Seq(a, b))))
    case Field(name)     => obj("do" -> "field", "name" -> name)
    case Change(id, of)  => obj("do" -> "change", "node" -> id.value, "part" -> Protocol.payload(of))
    case Closed(id)      => obj("do" -> "closed", "node" -> id.value)
    case Go(region)      => obj("do" -> "go", "region" -> region)
    case ToDevice(key)   => obj("do" -> "to-device", "region" -> key)
    case ToContent(node) => obj("do" -> "to-content", "node" -> node.value)
    case Say(text)       => obj("do" -> "say", "text" -> text)

  def read(from: JsonValue.Obj): Option[Order] = from.text("do").flatMap {
    case "piece" =>
      from
        .text("document")
        .map(
          Piece(
            _,
            from.all("keys").collect {
              case JsonValue.Arr(Vector(JsonValue.Str(a), JsonValue.Str(b))) => a -> b
            }
          )
        )
    case "field"  => from.text("name").map(Field(_))
    case "change" =>
      from.node("node").zip(from.inner("part").flatMap(Protocol.payload)).map(Change(_, _))
    case "closed"     => from.node("node").map(Closed(_))
    case "go"         => from.text("region").map(Go(_))
    case "to-device"  => from.text("region").map(ToDevice(_))
    case "to-content" => from.node("node").map(ToContent(_))
    case "say"        => from.text("text").map(Say(_))
    case _            => None
  }

/** The orders the editor has not said yet that it has seen, each with its number. Numbers count for
  * one page: another one, which has the same editor after it was built again, begins anew.
  */
private[island] final case class Orders(page: String, waiting: Vector[(Int, Order)]):
  def json: JsonValue = Protocol.obj(
    "page"    -> page,
    "waiting" -> Protocol.arr(waiting)((number, order) =>
      Protocol.obj("number" -> number, "order" -> Order.json(order))
    )
  )

private[island] object Orders:
  import Protocol.*

  def read(from: JsonValue.Obj): Option[Orders] = from
    .text("page")
    .map(
      Orders(
        _,
        from
          .inners("waiting")
          .flatMap(next => next.number("number").zip(next.inner("order").flatMap(Order.read)))
      )
    )
