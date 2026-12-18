package ember.editor.addin

import ember.editor.core.EditorContractViolation

/** The name of an add-in, as documents store it: `shop`, or `com.example.shop`.
  *
  * Lower-case words of letters, digits and hyphens, joined by dots. It is part of every document
  * that holds a part of the add-in, so it never changes once one exists.
  */
opaque type AddInId = String

object AddInId:

  def apply(value: String): AddInId =
    parse(value).getOrElse(throw EditorContractViolation(s"Not an add-in id: `$value`"))

  def parse(value: String): Option[AddInId] =
    Option.when(value.length <= 120 && value.split("\\.", -1).forall(isWord))(value)

  private[addin] def isWord(text: String): Boolean =
    text.headOption.exists(c => c >= 'a' && c <= 'z') &&
      text.forall(c => (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '-')

  given Ordering[AddInId] = Ordering.String

  extension (id: AddInId) def value: String = id

/** The name of a part: its add-in and its name in there, `shop.products`. */
final case class PartKey private (addIn: AddInId, name: String):

  /** Both names in one, as messages and labels show them. */
  def value: String = s"${addIn.value}.$name"

  override def toString: String = value

object PartKey:

  def parse(addIn: String, name: String): Option[PartKey] =
    AddInId
      .parse(addIn)
      .filter(_ => name.length <= 60 && AddInId.isWord(name))
      .map(new PartKey(_, name))

  /** Reads `shop.products`: the last word names the part, what is before it the add-in. */
  def parse(value: String): Option[PartKey] = value.lastIndexOf('.') match
    case -1  => None
    case dot => parse(value.take(dot), value.drop(dot + 1))

  def apply(addIn: AddInId, name: String): PartKey =
    parse(addIn.value, name).getOrElse(
      throw EditorContractViolation(s"Not the name of a part of `${addIn.value}`: `$name`")
    )

  def apply(value: String): PartKey =
    parse(value).getOrElse(throw EditorContractViolation(s"Not the key of a part: `$value`"))

  given Ordering[PartKey] = Ordering.by(_.value)
