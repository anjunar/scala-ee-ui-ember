package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{Color, ThemeColor}
import ember.editor.image.{MediaId, MediaReference, MediaUrlPolicy}
import ember.editor.json.*

/** The JSON of the web properties: a length is a whole number of EMU, a colour `"#rrggbb"` or an
  * object with its theme slot, an enum case its name with a lower-case first letter, as the Word
  * profile writes them. What a property leaves at its default is not written.
  */
object WebJsonCodecs:

  private def guarded[A](at: DiagnosticPath)(make: => A): Either[DecodeError, A] =
    try Right(make)
    catch
      case refused: EditorContractViolation =>
        Left(DecodeError.InvalidValue(refused.getMessage, at))

  private def length(value: Length): JsonValue = JsonValue.num(value.toEmu)

  private def optional[A](payload: JsonValue.Obj, name: String, at: DiagnosticPath)(
      read: (JsonValue, DiagnosticPath) => Either[DecodeError, A]
  ): Either[DecodeError, Option[A]] =
    payload.get(name) match
      case None | Some(JsonValue.Null) => Right(None)
      case Some(value)                 => read(value, at.field(name)).map(Some(_))

  private def lengthOr(
      payload: JsonValue.Obj,
      name: String,
      otherwise: Length,
      at: DiagnosticPath
  ) =
    optional(payload, name, at)((value, where) => value.asInt(where).map(Length.emu))
      .map(_.getOrElse(otherwise))

  private def lengthAt(payload: JsonValue.Obj, name: String, at: DiagnosticPath) =
    payload.int(name, at).map(Length.emu)

  private def intOr(payload: JsonValue.Obj, name: String, otherwise: Int, at: DiagnosticPath) =
    optional(payload, name, at)((value, where) => value.asInt(where)).map(_.getOrElse(otherwise))

  private def unless(value: Length, default: Length, name: String) =
    Option.when(value != default)(name -> length(value))

  private def wire(value: Any): String =
    val text = value.toString
    text.take(1).toLowerCase + text.drop(1)

  private def named[E](values: Array[E], what: String)(
      raw: String,
      at: DiagnosticPath
  ): Either[DecodeError, E] =
    values.find(wire(_) == raw).toRight(DecodeError.InvalidValue(s"`$raw` is not $what.", at))

  private def enumAt[E](payload: JsonValue.Obj, name: String, values: Array[E], what: String)(
      at: DiagnosticPath
  ): Either[DecodeError, E] =
    payload.string(name, at).flatMap(named(values, what)(_, at.field(name)))

  private def color(value: Color.Rgb): JsonValue = value match
    case Color.Rgb(_, None)       => JsonValue.Str(value.hex)
    case Color.Rgb(_, Some(slot)) =>
      JsonValue.Obj(
        Vector("rgb" -> JsonValue.Str(value.hex), "theme" -> JsonValue.Str(slot.slot)) ++
          Option.when(slot.tint != 0)("tint" -> JsonValue.num(slot.tint)) ++
          Option.when(slot.shade != 0)("shade" -> JsonValue.num(slot.shade))
      )

  private def readColor(value: JsonValue, at: DiagnosticPath): Either[DecodeError, Color.Rgb] =
    def hex(raw: String) =
      Color.parseHex(raw).toRight(DecodeError.InvalidValue(s"Not a colour: `$raw`", at))
    value match
      case JsonValue.Str(raw)    => hex(raw)
      case themed: JsonValue.Obj =>
        for
          raw   <- themed.string("rgb", at)
          rgb   <- hex(raw)
          slot  <- themed.string("theme", at)
          tint  <- intOr(themed, "tint", 0, at)
          shade <- intOr(themed, "shade", 0, at)
          theme <- guarded(at)(ThemeColor(slot, tint, shade))
        yield rgb.copy(theme = Some(theme))
      case other =>
        Left(DecodeError.TypeMismatch("colour", JsonValue.kindOf(other), at))

  private def colorAt(payload: JsonValue.Obj, name: String, at: DiagnosticPath) =
    payload.required(name, at).flatMap(readColor(_, at.field(name)))

  private def objectOf(value: JsonValue, at: DiagnosticPath): Either[DecodeError, JsonValue.Obj] =
    value match
      case found: JsonValue.Obj => Right(found)
      case other => Left(DecodeError.TypeMismatch("object", JsonValue.kindOf(other), at))

  private def property[P <: FormatProperty](kind: PropertyType[P])(
      write: P => Vector[(String, JsonValue)]
  )(read: (JsonValue.Obj, DiagnosticPath) => Either[DecodeError, P]): PropertyJsonCodec[P] =
    new PropertyJsonCodec[P]:
      val propertyId: PropertyId                        = kind.propertyId
      def project(candidate: FormatProperty): Option[P] = kind.project(candidate)
      def encode(value: P): Vector[(String, JsonValue)] = write(value)
      def decode(payload: JsonValue.Obj, at: DiagnosticPath): Either[DecodeError, P] =
        read(payload, at)

  // ---------------------------------------------------------------------------------------
  // Bands
  // ---------------------------------------------------------------------------------------

  private def writeGradient(gradient: BandGradient): JsonValue =
    JsonValue.Obj(
      Vector(
        "from"  -> color(gradient.from),
        "to"    -> color(gradient.to),
        "angle" -> JsonValue.num(gradient.angle)
      )
    )

  private def readGradient(
      value: JsonValue,
      at: DiagnosticPath
  ): Either[DecodeError, BandGradient] =
    for
      payload  <- objectOf(value, at)
      from     <- colorAt(payload, "from", at)
      to       <- colorAt(payload, "to", at)
      angle    <- payload.int("angle", at)
      gradient <- guarded(at)(BandGradient(from, to, angle))
    yield gradient

  private def writePicture(picture: BandPicture): JsonValue =
    JsonValue.Obj(
      Vector("src" -> JsonValue.Str(picture.source.src.value)) ++
        picture.source.mediaId.map(id => "mediaId" -> JsonValue.Str(id.value)) ++
        Option.when(picture.focus != PictureFocus.Center)(
          "focus" -> JsonValue.Str(wire(picture.focus))
        ) ++
        Option.when(picture.dimmed != 0)("dimmed" -> JsonValue.num(picture.dimmed))
    )

  private def readPicture(
      media: MediaUrlPolicy
  )(value: JsonValue, at: DiagnosticPath): Either[DecodeError, BandPicture] =
    for
      payload <- objectOf(value, at)
      raw     <- payload.string("src", at)
      src     <- media
        .parse(raw, at.field("src"))
        .left
        .map(error => DecodeError.InvalidValue(error.message, at.field("src")))
      mediaId <- payload.optionalString("mediaId", at).flatMap {
        case None     => Right(None)
        case Some(id) =>
          MediaId
            .parse(id)
            .map(Some(_))
            .toRight(DecodeError.InvalidValue(s"Not a media id: `$id`", at.field("mediaId")))
      }
      focus <- optional(payload, "focus", at)((value, where) =>
        value.asString(where).flatMap(named(PictureFocus.values, "a part of a picture")(_, where))
      )
      dimmed  <- intOr(payload, "dimmed", 0, at)
      picture <- guarded(at)(
        BandPicture(MediaReference(src, mediaId), focus.getOrElse(PictureFocus.Center), dimmed)
      )
    yield picture

  /** A band's background; `media` says which picture sources a document may name. */
  def background(
      media: MediaUrlPolicy = MediaUrlPolicy.default
  ): PropertyJsonCodec[BandBackground] =
    property(BandBackground)(background =>
      background.fill.map(fill => "fill" -> color(fill)).toVector ++
        background.gradient.map(gradient => "gradient" -> writeGradient(gradient)) ++
        background.picture.map(picture => "picture" -> writePicture(picture))
    ) { (payload, at) =>
      for
        fill       <- optional(payload, "fill", at)(readColor)
        gradient   <- optional(payload, "gradient", at)(readGradient)
        picture    <- optional(payload, "picture", at)(readPicture(media))
        background <- guarded(at)(BandBackground(fill, gradient, picture))
      yield background
    }

  val width: PropertyJsonCodec[BandWidth] =
    property(BandWidth)(_.content.map(width => "content" -> length(width)).toVector) {
      (payload, at) =>
        for
          content <- optional(payload, "content", at)((value, where) =>
            value.asInt(where).map(Length.emu)
          )
          width <- guarded(at)(BandWidth(content))
        yield width
    }

  val height: PropertyJsonCodec[BandHeight] =
    property(BandHeight)(_.least match
      case BandMeasure.Fixed(fixed)    => Vector("length" -> length(fixed))
      case BandMeasure.Window(percent) => Vector("window" -> JsonValue.num(percent))) {
      (payload, at) =>
        for
          fixed <- optional(payload, "length", at)((value, where) =>
            value.asInt(where).map(Length.emu)
          )
          window <- optional(payload, "window", at)((value, where) => value.asInt(where))
          least  <- (fixed, window) match
            case (Some(value), None) => Right(BandMeasure.Fixed(value))
            case (None, Some(value)) => Right(BandMeasure.Window(value))
            case _                   =>
              Left(
                DecodeError.InvalidValue("A height is a `length` or a share of the `window`.", at)
              )
          height <- guarded(at)(BandHeight(least))
        yield height
    }

  val padding: PropertyJsonCodec[BandPadding] =
    property(BandPadding)(space =>
      Vector(
        "top"    -> space.top,
        "bottom" -> space.bottom,
        "start"  -> space.start,
        "end"    -> space.end
      ).flatMap((name, side) => unless(side, Length.zero, name))
    ) { (payload, at) =>
      for
        top     <- lengthOr(payload, "top", Length.zero, at)
        bottom  <- lengthOr(payload, "bottom", Length.zero, at)
        start   <- lengthOr(payload, "start", Length.zero, at)
        end     <- lengthOr(payload, "end", Length.zero, at)
        padding <- guarded(at)(BandPadding(top, bottom, start, end))
      yield padding
    }

  val alignment: PropertyJsonCodec[BandAlignment] =
    property(BandAlignment)(value => Vector("align" -> JsonValue.Str(wire(value.align)))) {
      (payload, at) =>
        enumAt(payload, "align", BandAlign.values, "an alignment")(at).map(BandAlignment(_))
    }

  val role: PropertyJsonCodec[BandRole] =
    property(BandRole)(value => Vector("part" -> JsonValue.Str(wire(value.part)))) {
      (payload, at) =>
        enumAt(payload, "part", BandPart.values, "a part of a page")(at).map(BandRole(_))
    }

  val anchor: PropertyJsonCodec[BandAnchor] =
    property(BandAnchor)(value => Vector("name" -> JsonValue.Str(value.name))) { (payload, at) =>
      for
        name   <- payload.string("name", at)
        anchor <- guarded(at)(BandAnchor(name))
      yield anchor
    }

  val sticky: PropertyJsonCodec[BandSticky] =
    property(BandSticky)(value => Vector("edge" -> JsonValue.Str(wire(value.edge)))) {
      (payload, at) =>
        enumAt(payload, "edge", BandEdge.values, "an edge")(at).map(BandSticky(_))
    }

  // ---------------------------------------------------------------------------------------
  // Blocks
  // ---------------------------------------------------------------------------------------

  val corners: PropertyJsonCodec[Corners] =
    property(Corners)(value => Vector("radius" -> length(value.radius))) { (payload, at) =>
      lengthAt(payload, "radius", at).flatMap(radius => guarded(at)(Corners(radius)))
    }

  val shadow: PropertyJsonCodec[Shadow] =
    property(Shadow)(value => Vector("depth" -> JsonValue.Str(wire(value.depth)))) {
      (payload, at) =>
        enumAt(payload, "depth", ShadowDepth.values, "a depth")(at).map(Shadow(_))
    }

  val maxWidth: PropertyJsonCodec[MaxWidth] =
    property(MaxWidth)(value => Vector("width" -> length(value.width))) { (payload, at) =>
      lengthAt(payload, "width", at).flatMap(width => guarded(at)(MaxWidth(width)))
    }

  val buttonLinks: PropertyJsonCodec[ButtonLinks] =
    property(ButtonLinks)(value =>
      value.fill.map(fill => "fill" -> color(fill)).toVector ++ Vector(
        "text" -> color(value.text)
      ) ++
        unless(value.corners, ButtonLinks.DefaultCorners, "corners")
    ) { (payload, at) =>
      for
        fill    <- optional(payload, "fill", at)(readColor)
        text    <- colorAt(payload, "text", at)
        corners <- lengthOr(payload, "corners", ButtonLinks.DefaultCorners, at)
        links   <- guarded(at)(ButtonLinks(fill, text, corners))
      yield links
    }

  val collapsible: PropertyJsonCodec[Collapsible] =
    property(Collapsible)(value =>
      Option.when(value.open)("open" -> JsonValue.Bool(true)).toVector
    ) { (payload, at) =>
      payload.get("open") match
        case None | Some(JsonValue.Null) => Right(Collapsible())
        case Some(JsonValue.Bool(open))  => Right(Collapsible(open))
        case Some(other)                 =>
          Left(DecodeError.TypeMismatch("boolean", JsonValue.kindOf(other), at.field("open")))
    }

  val grid: PropertyJsonCodec[GridLayout] =
    property(GridLayout)(value =>
      unless(value.columnGap, GridLayout.DefaultGap, "columnGap").toVector ++
        unless(value.rowGap, GridLayout.DefaultGap, "rowGap")
    ) { (payload, at) =>
      for
        across <- lengthOr(payload, "columnGap", GridLayout.DefaultGap, at)
        down   <- lengthOr(payload, "rowGap", GridLayout.DefaultGap, at)
        grid   <- guarded(at)(GridLayout(across, down))
      yield grid
    }

  // ---------------------------------------------------------------------------------------
  // The theme
  // ---------------------------------------------------------------------------------------

  val pageWidth: PropertyJsonCodec[PageWidth] =
    property(PageWidth)(value =>
      Vector("content" -> length(value.content), "side" -> length(value.side))
    ) { (payload, at) =>
      for
        content <- lengthAt(payload, "content", at)
        side    <- lengthAt(payload, "side", at)
        width   <- guarded(at)(PageWidth(content, side))
      yield width
    }

  /** Every web property; `media` says which background pictures a document may name. */
  def properties(media: MediaUrlPolicy = MediaUrlPolicy.default): PropertySupport =
    PropertySupport.of(
      background(media),
      width,
      height,
      padding,
      alignment,
      role,
      anchor,
      sticky,
      corners,
      shadow,
      maxWidth,
      buttonLinks,
      collapsible,
      grid,
      pageWidth
    )
