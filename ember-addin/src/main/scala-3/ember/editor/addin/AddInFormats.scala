package ember.editor.addin

import ember.editor.core.*
import ember.editor.html.*
import ember.editor.json.*

/** The JSON of parts: whose the part is, the version of its settings, the settings as they are and
  * its words.
  *
  * {{{
  * {"addIn":"shop","part":"products","version":1,"settings":{"category":"shoes"},"alt":"Products"}
  * }}}
  *
  * It knows no add-in: reading and writing a document leaves every part as it was, whatever this
  * application can show.
  */
object AddInJson:

  private def fields(payload: PartPayload): Vector[(String, JsonValue)] =
    Vector(
      "addIn"    -> JsonValue.Str(payload.key.addIn.value),
      "part"     -> JsonValue.Str(payload.key.name),
      "version"  -> JsonValue.num(payload.version),
      "settings" -> payload.settings,
      "alt"      -> JsonValue.Str(payload.alt)
    )

  /** The settings of a part as they stand in a document, for a format that keeps them elsewhere. */
  def payload(of: PartPayload): JsonValue.Obj = JsonValue.Obj(fields(of))

  /** The settings [[payload]] wrote. */
  def payloadOf(json: JsonValue.Obj): Either[DecodeError, PartPayload] =
    read(json, DiagnosticPath.Root)

  private def read(payload: JsonValue.Obj, at: DiagnosticPath): Either[DecodeError, PartPayload] =
    for
      addIn <- payload.string("addIn", at)
      name  <- payload.string("part", at)
      key   <- PartKey
        .parse(addIn, name)
        .toRight(DecodeError.InvalidValue(s"Not the key of a part: `$addIn.$name`", at))
      version  <- payload.int("version", at)
      settings <- payload.objectAt("settings", at)
      alt      <- payload.string("alt", at)
      part     <- PartPayload
        .parse(key, version, settings, alt)
        .left
        .map(problem => DecodeError.InvalidValue(s"Part `$key`: $problem", at))
    yield part

  val blockCodec: NodeJsonCodec[PartBlockNode] = new NodeJsonCodec[PartBlockNode]:
    val nodeType: NodeType[PartBlockNode] = PartBlockNode

    def encode(
        node: PartBlockNode,
        context: EncodeContext
    ): Either[EncodeError, Vector[(String, JsonValue)]] =
      FormatJson.format(node.format, context).map(fields(node.payload) ++ _)

    def decode(
        id: NodeId,
        payload: JsonValue.Obj,
        context: DecodeContext
    ): Either[DecodeError, PartBlockNode] =
      for
        part   <- read(payload, context.path)
        format <- FormatJson.readFormat(payload, context)
      yield PartBlockNode(id, part, format)

  val inlineCodec: NodeJsonCodec[PartInlineNode] = new NodeJsonCodec[PartInlineNode]:
    val nodeType: NodeType[PartInlineNode] = PartInlineNode

    def encode(
        node: PartInlineNode,
        context: EncodeContext
    ): Either[EncodeError, Vector[(String, JsonValue)]] =
      FormatJson.marks(node.marks, context).map(fields(node.payload) ++ _)

    def decode(
        id: NodeId,
        payload: JsonValue.Obj,
        context: DecodeContext
    ): Either[DecodeError, PartInlineNode] =
      for
        part  <- read(payload, context.path)
        marks <- FormatJson.readMarks(payload, context)
      yield PartInlineNode(id, part, marks)

  /** The parts alone. */
  val json: JsonSupport = JsonSupport.of(blockCodec, inlineCodec)

  /** The parts and the add-ins' own nodes, to add to a profile's JSON. */
  def of(registry: AddInRegistry): JsonSupport =
    registry.addIns.map(_.json).foldLeft(json)(_ ++ _)

/** The HTML of parts where no host shows them: their words, in an export and in a mail. An editor
  * without a host shows a frame with the part's name and its words.
  */
object AddInHtml:

  /** The attribute that names the part in an editor's HTML. */
  val PartAttribute: String = "data-ember-part"

  // The look of something that is there and is not Ember's, as of a foreign object.
  private val line =
    CssBorder.Line(CssBorderStyle.Dashed, Length.emu(Length.PerPixel), CssColor.rgb(0x9ca3af))

  private val frame: Vector[CssDeclaration] = Vector(
    Css.borderTop(line),
    Css.borderBottom(line),
    Css.borderStart(line),
    Css.borderEnd(line),
    Css.color(CssColor.rgb(0x6b7280)),
    Css.paddingStart(Length.points(3)),
    Css.paddingEnd(Length.points(3))
  )

  /** What a placeholder says: the part's name and its words. */
  def label(registry: AddInRegistry, payload: PartPayload): String =
    val title = registry.titleOf(payload.key)
    if payload.alt.isEmpty || payload.alt == title then title else s"$title: ${payload.alt}"

  private def shape(
      registry: AddInRegistry,
      node: PartNode,
      tag: String,
      inner: Vector[String],
      profile: RenderProfile
  ): HtmlShape = profile match
    case RenderProfile.Content if node.payload.alt.isEmpty =>
      HtmlShape.Element(tag, Vector(HtmlAttribute("hidden", "")))
    case RenderProfile.Content =>
      HtmlShape.TextRun(tag, node.payload.alt, marks = inner)
    case RenderProfile.Editor =>
      HtmlShape.TextRun(
        tag,
        label(registry, node.payload),
        Vector(
          HtmlAttribute.editor("node", node.id.value),
          HtmlAttribute(PartAttribute, node.payload.key.value)
        ),
        presentation = frame
      )

  def blockHtml(registry: AddInRegistry): HtmlSemantics[PartBlockNode] =
    new HtmlSemantics[PartBlockNode]:
      val nodeType: NodeType[PartBlockNode] = PartBlockNode

      def shapeOf(node: PartBlockNode, profile: RenderProfile): HtmlShape =
        shape(registry, node, "div", Vector("p"), profile)

  def inlineHtml(registry: AddInRegistry): HtmlSemantics[PartInlineNode] =
    new HtmlSemantics[PartInlineNode]:
      val nodeType: NodeType[PartInlineNode] = PartInlineNode

      def shapeOf(node: PartInlineNode, profile: RenderProfile): HtmlShape =
        shape(registry, node, "span", Vector.empty, profile)

  /** The parts and the add-ins' own nodes, to add to a profile's HTML. */
  def of(registry: AddInRegistry): HtmlSupport =
    registry.addIns
      .map(_.html)
      .foldLeft(HtmlSupport.of(blockHtml(registry), inlineHtml(registry)))(_ ++ _)
