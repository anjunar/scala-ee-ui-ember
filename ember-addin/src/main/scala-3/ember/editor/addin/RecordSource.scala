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
  * @param title
  *   the name people see, in the words of whoever asks
  */
final case class RecordSource(kind: String, title: String, fields: Vector[RecordField]):

  def field(name: String): Option[RecordField] = fields.find(_.name == name)

/** What a document can say of a record.
  *
  * @param name
  *   the name a document carries; it stays when the title changes
  * @param title
  *   the name people see
  */
final case class RecordField(name: String, title: String)
