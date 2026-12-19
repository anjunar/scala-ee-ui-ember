package ember.editor.addin

/** Records of an application that have a document each, such as the products of a shop: one
  * document is written for all of them, and what it says of the record is fields in its text.
  *
  * The fields are Ember's merge fields (`FieldKind.MergeField`) by their [[RecordField.name]]. An
  * application fills them as for a letter: `MailMerge.letter` in `ember-merge` with the values of
  * one record, or a merge with a sample while the document is written.
  *
  * @param kind
  *   what the application calls the records, such as `shop-product`; its own name, as it has them
  *   from elsewhere
  */
final class RecordSource private (
    val kind: String,
    name: () => String,
    val fields: Vector[RecordField]
):

  /** The name people see. */
  def title: String = name()

  def field(name: String): Option[RecordField] = fields.find(_.name == name)

  override def toString: String = s"RecordSource($kind)"

object RecordSource:

  /** The title is asked each time it is shown, like that of a part: an add-in that lives as long as
    * its application says it in the words of whoever asks.
    */
  def apply(kind: String, title: => String, fields: Vector[RecordField]): RecordSource =
    new RecordSource(kind, () => title, fields)

/** What a document can say of a record.
  *
  * @param name
  *   the name a document carries; it stays when the title changes
  */
final class RecordField private (val name: String, words: () => String):

  /** The name people see. */
  def title: String = words()

  override def toString: String = s"RecordField($name)"

object RecordField:

  /** The title is asked each time it is shown ([[RecordSource]]). */
  def apply(name: String, title: => String): RecordField = new RecordField(name, () => title)
