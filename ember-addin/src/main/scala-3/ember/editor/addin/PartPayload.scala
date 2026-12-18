package ember.editor.addin

import ember.editor.core.EditorContractViolation
import ember.editor.json.JsonValue

/** What a document stores of a part: whose it is, its settings and its words.
  *
  * The settings are a bounded JSON object and nothing here reads them, so a part of an add-in this
  * application does not have keeps them as they are. One that breaks the bounds cannot be built.
  *
  * @param version
  *   the version of the settings, [[PartType.version]] of the code that wrote them
  * @param alt
  *   the part in words, [[PartType.text]] of the code that wrote it
  */
final case class PartPayload private (
    key: PartKey,
    version: Int,
    settings: JsonValue.Obj,
    alt: String
)

object PartPayload:

  /** The size of settings: the characters of names and texts, and one for every value. */
  val MaxSettings: Int = 100_000

  /** How deep settings may nest. */
  val MaxDepth: Int = 24

  /** The length of the words. */
  val MaxAlt: Int = 10_000

  /** The payload, or what is wrong with it. */
  def parse(
      key: PartKey,
      version: Int,
      settings: JsonValue.Obj,
      alt: String
  ): Either[String, PartPayload] =
    if version < 1 then Left(s"$version is not a version of settings.")
    else if alt.length > MaxAlt then
      Left(s"The alternative text has ${alt.length} characters, $MaxAlt are allowed.")
    else problemOf(settings).toLeft(new PartPayload(key, version, settings, alt))

  def apply(key: PartKey, version: Int, settings: JsonValue.Obj, alt: String): PartPayload =
    parse(key, version, settings, alt)
      .fold(problem => throw EditorContractViolation(s"Part `$key`: $problem"), identity)

  /** A part with these settings, as its type writes them: its version, its JSON, its words. */
  def of[S](part: PartType[S], settings: S): PartPayload =
    apply(part.key, part.version, part.codec.encode(settings), part.text(settings).take(MaxAlt))

  /** A part with the settings it starts with. */
  def of[S](part: PartType[S]): PartPayload = of(part, part.defaults)

  private def problemOf(settings: JsonValue): Option[String] =
    var size = 0

    def walk(value: JsonValue, depth: Int): Option[String] =
      size += 1
      if depth > MaxDepth then Some(s"The settings nest deeper than $MaxDepth.")
      else
        val inner = value match
          case JsonValue.Str(text) =>
            size += text.length
            None
          case JsonValue.Num(number) if number.isNaN || number.isInfinite =>
            Some(s"`$number` has no JSON.")
          case JsonValue.Arr(items) =>
            items.iterator.map(walk(_, depth + 1)).collectFirst { case Some(problem) => problem }
          case JsonValue.Obj(fields) =>
            fields.iterator
              .map { (name, item) =>
                size += name.length
                walk(item, depth + 1)
              }
              .collectFirst { case Some(problem) => problem }
          case _ => None
        inner.orElse(
          Option.when(size > MaxSettings)(s"The settings are larger than $MaxSettings.")
        )

    walk(settings, 1)
