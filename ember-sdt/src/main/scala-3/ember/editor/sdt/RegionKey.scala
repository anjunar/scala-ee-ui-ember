package ember.editor.sdt

import ember.editor.core.EditorContractViolation

/** The name of a region on a page: `hero`, `intro.title`.
  *
  * A layout places a region by its key, and the content of every language has it under the same
  * one. Up to 64 lower-case letters, digits, dots, hyphens and underscores, which is what Word
  * allows for the tag of a content control.
  */
opaque type RegionKey = String

object RegionKey:

  /** The longest key. */
  val MaxLength: Int = 64

  def apply(value: String): RegionKey =
    parse(value).getOrElse(throw EditorContractViolation(s"Not the key of a region: `$value`"))

  def parse(value: String): Option[RegionKey] =
    Option.when(
      value.length <= MaxLength && value.headOption.exists(isWord) &&
        value.forall(c => isWord(c) || c == '.' || c == '-' || c == '_')
    )(value)

  private def isWord(c: Char): Boolean = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')

  given Ordering[RegionKey] = Ordering.String

  extension (key: RegionKey) def value: String = key

/** What a region holds. */
enum RegionKind:

  /** Blocks: paragraphs, lists, tables, parts of add-ins. */
  case Block

  /** The content of one line of text: a heading's words, a button's label. */
  case Inline
