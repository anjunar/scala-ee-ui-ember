package ember.editor.web

import ember.editor.core.*
import ember.editor.format.{Color, ThemeColor, ThemeSlot}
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

  private def unlessNumber(value: Int, default: Int, name: String) =
    Option.when(value != default)(name -> JsonValue.num(value))

  private def flagOr(
      payload: JsonValue.Obj,
      name: String,
      otherwise: Boolean,
      at: DiagnosticPath
  ): Either[DecodeError, Boolean] =
    payload.get(name) match
      case None | Some(JsonValue.Null) => Right(otherwise)
      case Some(JsonValue.Bool(value)) => Right(value)
      case Some(other)                 =>
        Left(DecodeError.TypeMismatch("boolean", JsonValue.kindOf(other), at.field(name)))

  // A list of at most as many as a design has, and none where the field is missing.
  private def listAt[A](payload: JsonValue.Obj, name: String, at: DiagnosticPath)(
      read: (JsonValue, DiagnosticPath) => Either[DecodeError, A]
  ): Either[DecodeError, Vector[A]] =
    payload.get(name) match
      case None | Some(JsonValue.Null)                       => Right(Vector.empty)
      case Some(JsonValue.Arr(items)) if items.length > Most =>
        Left(DecodeError.InvalidValue(s"More than $Most values.", at.field(name)))
      case Some(JsonValue.Arr(items)) =>
        items.zipWithIndex.foldLeft[Either[DecodeError, Vector[A]]](Right(Vector.empty)) {
          case (Right(done), (item, index)) =>
            read(item, at.field(name).index(index)).map(done :+ _)
          case (failed, _) => failed
        }
      case Some(other) =>
        Left(DecodeError.TypeMismatch("array", JsonValue.kindOf(other), at.field(name)))

  private val Most = 64

  private def listOf[A](name: String, values: Vector[A])(write: A => JsonValue) =
    Option.when(values.nonEmpty)(name -> JsonValue.Arr(values.map(write)))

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

  private val focuses = Vector(
    "center" -> PictureFocus.Center,
    "top"    -> PictureFocus.Top,
    "bottom" -> PictureFocus.Bottom,
    "start"  -> PictureFocus.Start,
    "end"    -> PictureFocus.End
  )

  // The named places by their names, any other by its two shares.
  private def writeFocus(focus: PictureFocus) =
    Option.when(focus != PictureFocus.Center)(
      "focus" -> focuses
        .find(_._2 == focus)
        .fold(
          JsonValue.Obj(Vector("x" -> JsonValue.num(focus.x), "y" -> JsonValue.num(focus.y)))
        )((name, _) => JsonValue.Str(name))
    )

  private def readFocus(payload: JsonValue.Obj, at: DiagnosticPath) =
    optional(payload, "focus", at)((value, where) =>
      value match
        case place: JsonValue.Obj =>
          for
            x     <- place.int("x", where)
            y     <- place.int("y", where)
            focus <- guarded(where)(PictureFocus(x, y))
          yield focus
        case _ =>
          value
            .asString(where)
            .flatMap(name =>
              focuses
                .find(_._1 == name)
                .map(_._2)
                .toRight(DecodeError.InvalidValue(s"`$name` is not a part of a picture.", where))
            )
    ).map(_.getOrElse(PictureFocus.Center))

  private def writeArea(area: PictureArea) = area match
    case PictureArea.Whole              => None
    case PictureArea.Beside(side, part) =>
      Some(
        "area" -> JsonValue.Obj(
          Vector("side" -> JsonValue.Str(wire(side)), "share" -> JsonValue.num(part))
        )
      )
    case PictureArea.Above(height) =>
      Some("area" -> JsonValue.Obj(Vector("height" -> length(height))))

  private def readArea(payload: JsonValue.Obj, at: DiagnosticPath) =
    optional(payload, "area", at)((value, where) =>
      objectOf(value, where).flatMap(area =>
        if area.get("height").isDefined then
          lengthAt(area, "height", where).map(PictureArea.Above(_))
        else
          for
            side <- enumAt(area, "side", PictureSide.values, "a side")(where)
            part <- area.int("share", where)
          yield PictureArea.Beside(side, part)
      )
    ).map(_.getOrElse(PictureArea.Whole))

  private def writeFade(fade: PictureFade): JsonValue =
    JsonValue.Obj(
      Vector("edge" -> JsonValue.Str(wire(fade.edge)), "reach" -> JsonValue.num(fade.reach)) ++
        unlessNumber(fade.rest, 0, "rest")
    )

  private def readFade(value: JsonValue, at: DiagnosticPath): Either[DecodeError, PictureFade] =
    for
      payload <- objectOf(value, at)
      edge    <- enumAt(payload, "edge", PictureEdge.values, "an edge")(at)
      reach   <- payload.int("reach", at)
      rest    <- intOr(payload, "rest", 0, at)
      fade    <- guarded(at)(PictureFade(edge, reach, rest))
    yield fade

  private def writeGlow(glow: BandGlow): JsonValue =
    JsonValue.Obj(
      Vector(
        "color"    -> color(glow.color),
        "strength" -> JsonValue.num(glow.strength),
        "x"        -> JsonValue.num(glow.x),
        "y"        -> JsonValue.num(glow.y),
        "width"    -> JsonValue.num(glow.width),
        "height"   -> JsonValue.num(glow.height)
      )
    )

  private def readGlow(value: JsonValue, at: DiagnosticPath): Either[DecodeError, BandGlow] =
    for
      payload  <- objectOf(value, at)
      color    <- colorAt(payload, "color", at)
      strength <- payload.int("strength", at)
      x        <- payload.int("x", at)
      y        <- payload.int("y", at)
      width    <- payload.int("width", at)
      height   <- payload.int("height", at)
      glow     <- guarded(at)(BandGlow(color, strength, x, y, width, height))
    yield glow

  private def writePicture(picture: BandPicture): JsonValue =
    JsonValue.Obj(
      Vector("src" -> JsonValue.Str(picture.source.src.value)) ++
        picture.source.mediaId.map(id => "mediaId" -> JsonValue.Str(id.value)) ++
        writeFocus(picture.focus) ++
        unlessNumber(picture.dimmed, 0, "dimmed") ++
        writeArea(picture.area) ++
        listOf("fades", picture.fades)(writeFade) ++
        Option.when(picture.description.nonEmpty)(
          "description" -> JsonValue.Str(picture.description)
        )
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
      focus   <- readFocus(payload, at)
      dimmed  <- intOr(payload, "dimmed", 0, at)
      area    <- readArea(payload, at)
      fades   <- listAt(payload, "fades", at)(readFade)
      shows   <- payload.optionalString("description", at)
      picture <- guarded(at)(
        BandPicture(
          MediaReference(src, mediaId),
          focus,
          dimmed,
          area,
          fades,
          shows.getOrElse("")
        )
      )
    yield picture

  /** A band's background; `media` says which picture sources a document may name. */
  def background(
      media: MediaUrlPolicy = MediaUrlPolicy.default
  ): PropertyJsonCodec[BandBackground] =
    property(BandBackground)(background =>
      background.fill.map(fill => "fill" -> color(fill)).toVector ++
        background.gradient.map(gradient => "gradient" -> writeGradient(gradient)) ++
        background.picture.map(picture => "picture" -> writePicture(picture)) ++
        listOf("glows", background.glows)(writeGlow)
    ) { (payload, at) =>
      for
        fill       <- optional(payload, "fill", at)(readColor)
        gradient   <- optional(payload, "gradient", at)(readGradient)
        picture    <- optional(payload, "picture", at)(readPicture(media))
        glows      <- listAt(payload, "glows", at)(readGlow)
        background <- guarded(at)(BandBackground(fill, gradient, picture, glows))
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

  val styled: PropertyJsonCodec[StyledBand] =
    property(StyledBand)(value => Vector("style" -> JsonValue.Str(value.style))) { (payload, at) =>
      for
        style  <- payload.string("style", at)
        styled <- guarded(at)(StyledBand(style))
      yield styled
    }

  // What a style of bands may say.
  private def ofBands(media: MediaUrlPolicy): Vector[PropertyJsonCodec[? <: FormatProperty]] =
    Vector(background(media), width, height, padding, alignment, role, sticky)

  private def written[P <: FormatProperty](
      codec: PropertyJsonCodec[P],
      property: FormatProperty
  ): Option[JsonValue] =
    codec
      .project(property)
      .map(value =>
        JsonValue.Obj(
          ("property" -> JsonValue.Str(codec.propertyId.value)) +: codec.encode(value)
        )
      )

  /** The styles of bands a theme has; `media` says which picture sources one may name. */
  def bandStyles(media: MediaUrlPolicy = MediaUrlPolicy.default): PropertyJsonCodec[BandStyles] =
    val codecs = ofBands(media)

    def write(style: BandStyle): JsonValue =
      JsonValue.Obj(
        Vector("id" -> JsonValue.Str(style.id), "name" -> JsonValue.Str(style.name)) ++
          Option.when(style.colors.nonEmpty)(
            "colors" -> JsonValue.Obj(
              style.colors.map(slot => slot.slot -> JsonValue.Str(Color.rgb(slot.value).hex))
            )
          ) ++
          listOf(
            "setup",
            style.setup.properties.flatMap(said =>
              codecs.iterator.flatMap(written(_, said)).nextOption()
            )
          )(identity)
      )

    def readColors(value: JsonValue, at: DiagnosticPath): Either[DecodeError, Vector[ThemeSlot]] =
      objectOf(value, at).flatMap(
        _.fields.foldLeft[Either[DecodeError, Vector[ThemeSlot]]](Right(Vector.empty)) {
          case (Right(done), (slot, written)) =>
            readColor(written, at.field(slot)).map(color => done :+ ThemeSlot(slot, color.value))
          case (failed, _) => failed
        }
      )

    def readProperty(value: JsonValue, at: DiagnosticPath): Either[DecodeError, FormatProperty] =
      for
        payload <- objectOf(value, at)
        id      <- payload.string("property", at)
        codec   <- codecs
          .find(_.propertyId.value == id)
          .toRight(DecodeError.InvalidValue(s"A style of bands does not say `$id`.", at))
        property <- codec.decode(payload, at)
      yield property

    def read(value: JsonValue, at: DiagnosticPath): Either[DecodeError, BandStyle] =
      for
        payload <- objectOf(value, at)
        id      <- payload.string("id", at)
        name    <- payload.string("name", at)
        colors  <- optional(payload, "colors", at)(readColors)
        setup   <- listAt(payload, "setup", at)(readProperty)
        style   <- guarded(at)(
          BandStyle(id, name, colors.getOrElse(Vector.empty), FormatSet.from(setup))
        )
      yield style

    property(BandStyles)(value => Vector("styles" -> JsonValue.Arr(value.styles.map(write)))) {
      (payload, at) =>
        for
          styles <- listAt(payload, "styles", at)(read)
          value  <- guarded(at)(BandStyles(styles))
        yield value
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

  private def writeSheet(sheet: BackSheet): JsonValue =
    JsonValue.Obj(
      Vector(
        "color" -> color(sheet.color),
        "right" -> length(sheet.right),
        "down"  -> length(sheet.down)
      ) ++ sheet.ground.map(ground => "ground" -> color(ground))
    )

  private def readSheet(value: JsonValue, at: DiagnosticPath): Either[DecodeError, BackSheet] =
    for
      payload <- objectOf(value, at)
      color   <- colorAt(payload, "color", at)
      right   <- lengthAt(payload, "right", at)
      down    <- lengthAt(payload, "down", at)
      ground  <- optional(payload, "ground", at)(readColor)
    yield BackSheet(color, right, down, ground)

  val backdrop: PropertyJsonCodec[Backdrop] =
    property(Backdrop)(value => Vector("sheets" -> JsonValue.Arr(value.sheets.map(writeSheet)))) {
      (payload, at) =>
        for
          sheets   <- listAt(payload, "sheets", at)(readSheet)
          backdrop <- guarded(at)(Backdrop(sheets))
        yield backdrop
    }

  val pictureCut: PropertyJsonCodec[PictureCut] =
    property(PictureCut)(value =>
      Vector("width" -> JsonValue.num(value.width), "height" -> JsonValue.num(value.height)) ++
        writeFocus(value.focus)
    ) { (payload, at) =>
      for
        width  <- payload.int("width", at)
        height <- payload.int("height", at)
        focus  <- readFocus(payload, at)
        cut    <- guarded(at)(PictureCut(width, height, focus))
      yield cut
    }

  private def presence[P <: FormatProperty](kind: PropertyType[P])(value: P): PropertyJsonCodec[P] =
    property(kind)(_ => Vector.empty)((_, _) => Right(value))

  val flush: PropertyJsonCodec[Flush] = presence(Flush)(Flush())

  val plainLinks: PropertyJsonCodec[PlainLinks] = presence(PlainLinks)(PlainLinks())

  val decorative: PropertyJsonCodec[Decorative] = presence(Decorative)(Decorative())

  val weight: PropertyJsonCodec[TextWeight] =
    property(TextWeight)(value => Vector("weight" -> JsonValue.num(value.weight))) {
      (payload, at) =>
        payload.int("weight", at).flatMap(weight => guarded(at)(TextWeight(weight)))
    }

  val ornament: PropertyJsonCodec[Ornament] =
    property(Ornament)(value =>
      Vector(
        "shape"  -> JsonValue.Str(wire(value.shape)),
        "color"  -> color(value.color),
        "place"  -> JsonValue.Str(wire(value.place)),
        "width"  -> length(value.width),
        "height" -> length(value.height),
        "gap"    -> length(value.gap)
      )
    ) { (payload, at) =>
      for
        shape    <- enumAt(payload, "shape", OrnamentShape.values, "an ornament")(at)
        color    <- colorAt(payload, "color", at)
        place    <- enumAt(payload, "place", OrnamentPlace.values, "a place")(at)
        width    <- lengthAt(payload, "width", at)
        height   <- lengthAt(payload, "height", at)
        gap      <- lengthAt(payload, "gap", at)
        ornament <- guarded(at)(Ornament(shape, color, place, width, height, gap))
      yield ornament
    }

  val maxWidth: PropertyJsonCodec[MaxWidth] =
    property(MaxWidth)(value => Vector("width" -> length(value.width))) { (payload, at) =>
      lengthAt(payload, "width", at).flatMap(width => guarded(at)(MaxWidth(width)))
    }

  private def writeLook(look: ButtonLook): Vector[(String, JsonValue)] =
    look.fill.map(fill => "fill" -> color(fill)).toVector ++
      Vector("text" -> color(look.text)) ++
      look.frame.map(frame => "frame" -> color(frame)) ++
      Option.when(!look.framed)("framed" -> JsonValue.Bool(false))

  private def readLook(value: JsonValue, at: DiagnosticPath): Either[DecodeError, ButtonLook] =
    for
      payload <- objectOf(value, at)
      fill    <- optional(payload, "fill", at)(readColor)
      text    <- colorAt(payload, "text", at)
      frame   <- optional(payload, "frame", at)(readColor)
      framed  <- flagOr(payload, "framed", true, at)
    yield ButtonLook(fill, text, frame, framed)

  val buttonLinks: PropertyJsonCodec[ButtonLinks] =
    property(ButtonLinks)(value =>
      writeLook(value.first) ++
        unless(value.corners, ButtonLinks.DefaultCorners, "corners") ++
        unless(value.above, ButtonLinks.DefaultAbove, "above") ++
        unless(value.beside, ButtonLinks.DefaultBeside, "beside") ++
        unless(value.gap, Length.zero, "gap") ++
        Option.when(value.whole)("whole" -> JsonValue.Bool(true)) ++
        value.others.map(look => "others" -> JsonValue.Obj(writeLook(look)))
    ) { (payload, at) =>
      for
        first   <- readLook(payload, at)
        corners <- lengthOr(payload, "corners", ButtonLinks.DefaultCorners, at)
        above   <- lengthOr(payload, "above", ButtonLinks.DefaultAbove, at)
        beside  <- lengthOr(payload, "beside", ButtonLinks.DefaultBeside, at)
        gap     <- lengthOr(payload, "gap", Length.zero, at)
        whole   <- flagOr(payload, "whole", false, at)
        others  <- optional(payload, "others", at)(readLook)
        links   <- guarded(at)(
          ButtonLinks(
            first.fill,
            first.text,
            corners,
            first.frame,
            above,
            beside,
            gap,
            whole,
            others,
            first.framed
          )
        )
      yield links
    }

  val collapsible: PropertyJsonCodec[Collapsible] =
    property(Collapsible)(value =>
      Option.when(value.open)("open" -> JsonValue.Bool(true)).toVector
    )((payload, at) => flagOr(payload, "open", false, at).map(Collapsible(_)))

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
      Vector("content" -> length(value.content), "side" -> length(value.side)) ++
        value.window.map(window => "window" -> length(window))
    ) { (payload, at) =>
      for
        content <- lengthAt(payload, "content", at)
        side    <- lengthAt(payload, "side", at)
        window  <- optional(payload, "window", at)((value, where) =>
          value.asInt(where).map(Length.emu)
        )
        width <- guarded(at)(PageWidth(content, side, window))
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
      styled,
      corners,
      shadow,
      backdrop,
      maxWidth,
      buttonLinks,
      plainLinks,
      collapsible,
      grid,
      pictureCut,
      flush,
      weight,
      ornament,
      decorative,
      pageWidth,
      bandStyles(media)
    )
