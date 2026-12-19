package ember.editor.sdt

import ember.editor.core.*
import ember.editor.format.NumberingId
import ember.editor.html.*
import ember.editor.json.*

/** The JSON of layouts and of their content.
  *
  * A layout is a document whose regions have a key; `SdtJson.json` adds that to a profile. Content
  * is written region by region, each with its own document:
  *
  * {{{
  * {"format":"ember-regions","formatVersion":1,
  *  "regions":[{"key":"title","kind":"inline","content":{"format":"ember-document", …}}]}
  * }}}
  */
object SdtJson:

  val formatName: String = "ember-regions"

  /** The version of the content's frame; the documents in it have their own. */
  val formatVersion: Int = 1

  private def key(payload: JsonValue.Obj, at: DiagnosticPath): Either[DecodeError, RegionKey] =
    payload
      .string("key", at)
      .flatMap(text =>
        RegionKey
          .parse(text)
          .toRight(
            DecodeError.InvalidValue(s"Not the key of a region: `$text`", at.field("key"))
          )
      )

  private def region[N <: RegionNode](
      descriptor: NodeType[N],
      empty: (NodeId, RegionKey) => N
  ): NodeJsonCodec[N] = new NodeJsonCodec[N]:
    val nodeType: NodeType[N] = descriptor

    def encode(node: N, context: EncodeContext): Either[EncodeError, Vector[(String, JsonValue)]] =
      Right(Vector("key" -> JsonValue.Str(node.key.value)))

    def decode(
        id: NodeId,
        payload: JsonValue.Obj,
        context: DecodeContext
    ): Either[DecodeError, N] = key(payload, context.path).map(empty(id, _))

  private def container[N <: ElementNode](
      descriptor: NodeType[N],
      empty: NodeId => N
  ): NodeJsonCodec[N] = new NodeJsonCodec[N]:
    val nodeType: NodeType[N] = descriptor

    def encode(node: N, context: EncodeContext): Either[EncodeError, Vector[(String, JsonValue)]] =
      Right(Vector.empty)

    def decode(
        id: NodeId,
        payload: JsonValue.Obj,
        context: DecodeContext
    ): Either[DecodeError, N] = Right(empty(id))

  val blockCodec: NodeJsonCodec[RegionBlockNode] = region(RegionBlockNode, RegionBlockNode.empty)

  val inlineCodec: NodeJsonCodec[RegionInlineNode] =
    region(RegionInlineNode, RegionInlineNode.empty)

  val restCodec: NodeJsonCodec[RegionRestNode] =
    container(RegionRestNode, RegionRestNode(_, Vector.empty))

  val hiddenCodec: NodeJsonCodec[HiddenRegionsNode] =
    container(HiddenRegionsNode, HiddenRegionsNode(_, Vector.empty))

  /** A composed page is for the editor and is not stored, but a draft may be. */
  val composedCodec: NodeJsonCodec[ComposedNode] = new NodeJsonCodec[ComposedNode]:
    val nodeType: NodeType[ComposedNode] = ComposedNode

    def encode(
        node: ComposedNode,
        context: EncodeContext
    ): Either[EncodeError, Vector[(String, JsonValue)]] =
      Right(
        Vector("order" -> strings(node.order.map(_.value))) ++
          node.numberings.map(ids => "numberings" -> strings(ids.map(_.value))) ++
          Option.when(node.joined.nonEmpty)(
            "joined" -> JsonValue.arr(
              node.joined.map(join => strings(Vector(join.from.value, join.into.value)))
            )
          ) ++
          Option.when(node.deleted.nonEmpty)("deleted" -> strings(node.deleted.map(_.value)))
      )

    def decode(
        id: NodeId,
        payload: JsonValue.Obj,
        context: DecodeContext
    ): Either[DecodeError, ComposedNode] =
      for
        order      <- read("order", payload, context.path)(RegionKey.parse)
        numberings <- payload
          .get("numberings")
          .fold(Right(None))(_ =>
            read("numberings", payload, context.path)(NumberingId.parse).map(Some(_))
          )
        joined <-
          if payload.get("joined").isEmpty then Right(Vector.empty) else joins(payload, context)
        deleted <-
          if payload.get("deleted").isEmpty then Right(Vector.empty)
          else read("deleted", payload, context.path)(RegionKey.parse)
      yield ComposedNode(id, order, numberings, joined, deleted)

    private def joins(
        payload: JsonValue.Obj,
        context: DecodeContext
    ): Either[DecodeError, Vector[RegionJoin]] =
      val at = context.path.field("joined")
      payload
        .required("joined", context.path)
        .flatMap(_.asArray(at))
        .flatMap(all(_) { (value, index) =>
          val place = at.index(index)
          value.asArray(place).flatMap(names(_, place)(RegionKey.parse)).flatMap {
            case Vector(from, into) => Right(RegionJoin(from, into))
            case _ => Left(DecodeError.InvalidValue("A join names two regions.", place))
          }
        })

    private def strings(values: Vector[String]): JsonValue =
      JsonValue.arr(values.map(JsonValue.Str(_)))

    private def read[A](name: String, payload: JsonValue.Obj, at: DiagnosticPath)(
        parse: String => Option[A]
    ): Either[DecodeError, Vector[A]] =
      payload
        .required(name, at)
        .flatMap(_.asArray(at.field(name)))
        .flatMap(names(_, at.field(name))(parse))

    private def names[A](values: Vector[JsonValue], at: DiagnosticPath)(
        parse: String => Option[A]
    ): Either[DecodeError, Vector[A]] =
      all(values) { (value, index) =>
        val place = at.index(index)
        value
          .asString(place)
          .flatMap(text =>
            parse(text).toRight(DecodeError.InvalidValue(s"Not a name: `$text`", place))
          )
      }

  /** The mark of a device's own block has nothing to say but itself. */
  val deviceBlock: PropertyJsonCodec[DeviceBlock] = new PropertyJsonCodec[DeviceBlock]:
    val propertyId: PropertyId                                     = DeviceBlock.propertyId
    def project(property: FormatProperty): Option[DeviceBlock]     = DeviceBlock.project(property)
    def encode(property: DeviceBlock): Vector[(String, JsonValue)] = Vector.empty
    def decode(
        payload: JsonValue.Obj,
        at: DiagnosticPath
    ): Either[DecodeError, DeviceBlock] = Right(DeviceBlock())

  /** The nodes of layouts, to add to a profile's JSON. */
  val json: JsonSupport =
    JsonSupport
      .of(blockCodec, inlineCodec, restCodec, hiddenCodec, composedCodec)
      .withProperties(PropertySupport.of(deviceBlock))

  /** The content of a page in one language. */
  def encode(
      regions: Vector[Region],
      support: JsonSupport
  ): Either[Vector[EncodeError], JsonValue.Obj] =
    val written  = regions.map(region => region -> DocumentJson.encode(region.content, support))
    val failures = written.flatMap(_._2.left.toOption).flatten
    if failures.nonEmpty then Left(failures)
    else
      Right(
        JsonValue.obj(
          "format"        -> JsonValue.Str(formatName),
          "formatVersion" -> JsonValue.num(formatVersion),
          "regions"       -> JsonValue.arr(written.collect { case (region, Right(content)) =>
            JsonValue.obj(
              "key"     -> JsonValue.Str(region.key.value),
              "kind"    -> JsonValue.Str(nameOf(region.kind)),
              "content" -> content
            )
          })
        )
      )

  /** As [[encode]], as text. */
  def encodeToString(
      regions: Vector[Region],
      support: JsonSupport
  ): Either[Vector[EncodeError], String] = encode(regions, support).map(JsonText.render)

  /** Reads the content of a page. */
  def decode(
      value: JsonValue,
      schema: Schema,
      support: JsonSupport,
      config: DecodeConfig = DecodeConfig()
  ): Either[Vector[EditorError], RegionsResult] =
    val at    = DiagnosticPath.field("regions")
    val items =
      for
        envelope <- value.asObject(DiagnosticPath.Root)
        _        <- checkFormat(envelope)
        items    <- envelope.array("regions", DiagnosticPath.Root)
      yield items
    items.left
      .map(Vector(_))
      .flatMap(all(_) { (item, index) =>
        decodeRegion(item, at.index(index), schema, support, config)
      })
      .flatMap { read =>
        val keys = read.map(_._1.key)
        keys.diff(keys.distinct).headOption match
          case Some(twice) => Left(Vector(SdtError.DuplicateRegion(twice)))
          case None        => Right(RegionsResult(read.map(_._1), read.flatMap(_._2)))
      }

  /** As [[decode]], from text. */
  def decodeString(
      source: String,
      schema: Schema,
      support: JsonSupport,
      config: DecodeConfig = DecodeConfig()
  ): Either[Vector[EditorError], RegionsResult] =
    JsonText
      .parse(source, config.limits)
      .left
      .map(Vector(_))
      .flatMap(decode(_, schema, support, config))

  private def checkFormat(envelope: JsonValue.Obj): Either[DecodeError, Unit] =
    val at = DiagnosticPath.Root
    for
      format  <- envelope.string("format", at)
      version <- envelope.int("formatVersion", at)
      _       <- Either.cond(format == formatName, (), DecodeError.UnknownFormat(format))
      _       <- Either.cond(
        version == formatVersion,
        (),
        DecodeError.UnsupportedFormatVersion(version, formatVersion)
      )
    yield ()

  private def decodeRegion(
      item: JsonValue,
      at: DiagnosticPath,
      schema: Schema,
      support: JsonSupport,
      config: DecodeConfig
  ): Either[Vector[EditorError], (Region, Vector[DecodeDiagnostic])] =
    val frame =
      for
        fields  <- item.asObject(at)
        name    <- key(fields, at)
        kind    <- fields.string("kind", at)
        kind    <- kindOf(kind, at.field("kind"))
        content <- fields.required("content", at)
      yield (name, kind, content)
    frame.left.map(Vector(_)).flatMap { (name, kind, content) =>
      DocumentJson
        .decode(content, schema, support, config)
        .flatMap(read =>
          Region.of(name, kind, read.document).left.map(Vector(_)).map(_ -> read.diagnostics)
        )
    }

  private def nameOf(kind: RegionKind): String = kind match
    case RegionKind.Block  => "block"
    case RegionKind.Inline => "inline"

  private def kindOf(name: String, at: DiagnosticPath): Either[DecodeError, RegionKind] =
    RegionKind.values
      .find(nameOf(_) == name)
      .toRight(DecodeError.InvalidValue(s"Not a kind of region: `$name`", at))

  private def all[A, B, E](items: Vector[A])(read: (A, Int) => Either[E, B]): Either[E, Vector[B]] =
    items.zipWithIndex.foldLeft[Either[E, Vector[B]]](Right(Vector.empty)) { (done, next) =>
      done.flatMap(values => read(next._1, next._2).map(values :+ _))
    }

/** The content of a page as it was read.
  *
  * @param diagnostics
  *   what the reader kept without understanding it, where its policy allows that
  */
final case class RegionsResult(regions: Vector[Region], diagnostics: Vector[DecodeDiagnostic])

/** The HTML of regions: a `div` around blocks and a `span` in a line. For readers they carry
  * nothing; an editor's have the region's key.
  */
object SdtHtml:

  /** The attribute that names the region in an editor's HTML. */
  val RegionAttribute: String = "data-ember-region"

  /** The attribute of the rest in an editor's HTML. */
  val RestAttribute: String = "data-ember-rest"

  private def element(
      tag: String,
      node: EditorNode,
      name: (String, String),
      profile: RenderProfile
  ): HtmlShape =
    HtmlShape.Element(
      tag,
      profile match
        case RenderProfile.Content => Vector.empty
        case RenderProfile.Editor  =>
          Vector(HtmlAttribute.editor("node", node.id.value), HtmlAttribute(name._1, name._2))
    )

  private def region[N <: RegionNode](descriptor: NodeType[N], tag: String): HtmlSemantics[N] =
    new HtmlSemantics[N]:
      val nodeType: NodeType[N] = descriptor

      def shapeOf(node: N, profile: RenderProfile): HtmlShape =
        element(tag, node, RegionAttribute -> node.key.value, profile)

  val block: HtmlSemantics[RegionBlockNode] = region(RegionBlockNode, "div")

  val inline: HtmlSemantics[RegionInlineNode] = region(RegionInlineNode, "span")

  val rest: HtmlSemantics[RegionRestNode] = new HtmlSemantics[RegionRestNode]:
    val nodeType: NodeType[RegionRestNode] = RegionRestNode

    def shapeOf(node: RegionRestNode, profile: RenderProfile): HtmlShape =
      element("div", node, RestAttribute -> "", profile)

  /** The nodes of layouts, to add to a profile's HTML. */
  val html: HtmlSupport = HtmlSupport.of(block, inline, rest)
