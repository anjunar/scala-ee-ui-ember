package ember.editor.actions

import ember.editor.core.EditorError
import ember.editor.toolbar.{DialogForm, FormField, FormSection}

/** A dialog's fields beside the document, each taken over when it is changed: there is no OK.
  *
  * A dialog answers with all of its values at once and reads them from the document when it opens.
  * This asks for the dialog anew at every step, so that a field shows what the document says now,
  * and gives it the values it shows but for the one that was changed. Each change is one step of
  * the history, as one of the dialog's is.
  *
  * Two things a dialog keeps until OK have to be kept here. A value the dialog refused stays in its
  * field, with the reason, until it is corrected ([[problem]]). And a value the document has no
  * place for yet stays chosen: "exactly" for the height of a row that has no height, which counts
  * once there is one.
  *
  * @param make
  *   the dialog's form over the selection as it is now ([[ember.editor.toolbar.ToolbarDialog]])
  */
final class LiveForm(make: () => Either[EditorError, DialogForm]):

  private var read    = Option.empty[DialogForm]
  private var kept    = Map.empty[String, String]
  private var refused = Map.empty[String, (String, EditorError)]

  refresh()

  /** The sections of the form with the values to show; none while there is no form. */
  def sections: Vector[FormSection] =
    read.fold(Vector.empty)(
      _.sections.map(section => section.copy(fields = section.fields.map(shown)))
    )

  /** The fields, as [[sections]] have them. */
  def fields: Vector[FormField] = sections.flatMap(_.fields)

  def field(key: String): Option[FormField] = fields.find(_.key == key)

  /** Why the value in `key`'s field was not taken over. */
  def problem(key: String): Option[String] = refused.get(key).map(_._2.message)

  /** Reads the document again. */
  def refresh(): Unit = read = make().toOption

  /** Lets go of what was refused and of what the document had no place for: the selection is
    * another one now.
    */
  def forget(): Unit =
    kept = Map.empty
    refused = Map.empty
    refresh()

  /** Lets go of the refused value of `key`, so that its field shows the document's again. */
  def restore(key: String): Unit = refused -= key

  /** Takes a field's new value over. */
  def set(key: String, value: String): Either[EditorError, Unit] =
    refused -= key
    make() match
      case Left(error) =>
        read = None
        Left(error)
      case Right(form) =>
        val values = form.initial ++ kept ++ Map(key -> value)
        form.submit(values) match
          case Left(error) =>
            refused += key -> (value, error)
            Left(error)
          case Right(_) =>
            refresh()
            kept = (kept + (key -> value)).filterNot((name, chosen) => said(name, chosen))
            retry()
            Right(())

  // What was refused may have waited for the value that is there now: the second colour of a
  // gradient for the first.
  private def retry(): Unit =
    val waiting = refused
    waiting.foreach { case (key, (value, _)) =>
      if refused.get(key).exists(_._1 == value) then set(key, value): Unit
    }

  // Whether the document says it now. What one typed may stand there in other words: `3` as `3 cm`.
  private def said(key: String, value: String): Boolean =
    read.flatMap(_.fields.find(_.key == key)).forall {
      case FormField.Choice(_, _, _, now) => now == value
      case FormField.Check(_, _, now)     => now == value
      case other                          => other.value.nonEmpty || value.trim.isEmpty
    }

  private def shown(field: FormField): FormField =
    refused.get(field.key).map(_._1).orElse(kept.get(field.key)).fold(field) { value =>
      field match
        case text: FormField.Text     => text.copy(value = value)
        case choice: FormField.Choice => choice.copy(value = value)
        case check: FormField.Check   => check.copy(value = value)
        case lines: FormField.Lines   => lines.copy(value = value)
        case secret: FormField.Secret => secret.copy(value = value)
    }
