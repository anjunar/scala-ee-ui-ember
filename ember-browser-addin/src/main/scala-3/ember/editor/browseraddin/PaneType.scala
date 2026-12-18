package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.AbstractComponent
import ember.editor.addin.{AddInCommands, PartChange, PartNode, PartPayload, PartType}
import ember.editor.core.*
import ember.editor.documentcontrol.DocumentEditor
import ember.editor.toolbar.ToolbarFailure

/** A pane an author opens beside the document: products to pick from, a search among media. The
  * editor shows one at a time, with a heading and a button that closes it.
  */
trait PaneType:

  /** A stable name within the add-in: `products`. */
  def id: String

  /** The name people see, asked each time it is shown. */
  def title: String

  /** The pane's content, made anew each time it is opened. */
  def show(context: PaneContext): AbstractComponent

/** The document beside a pane: what is selected in it, and how the pane puts something in. */
final class PaneContext private[browseraddin] (
    val editor: DocumentEditor,
    closePane: () => Unit,
    unavailable: () => Option[String]
):

  def session: EditorSession = editor.session

  /** The part that is selected, if one is. */
  def selected: Option[PartNode] = PartNode.selected(session.document, session.selection)

  /** Puts a part with these settings where the author was in the document. */
  def insert[S](part: PartType[S], settings: S): Either[EditorError, Unit] =
    run("addin.insert", AddInCommands.InsertPart, PartPayload.of(part, settings))

  /** Gives a part that is there other settings. */
  def change[S](node: NodeId, part: PartType[S], settings: S): Either[EditorError, Unit] =
    run("addin.change", AddInCommands.ChangePart, PartChange.of(node, part, settings))

  def close(): Unit = closePane()

  private def run[A](
      label: String,
      command: EditorCommand[A],
      value: A
  ): Either[EditorError, Unit] =
    unavailable() match
      case Some(reason) => Left(ToolbarFailure(reason))
      case None         =>
        session
          .dispatch(TransactionMeta.labelled(label).withHistory(HistoryPolicy.Push))(command, value)
          .flatMap(outcome =>
            if outcome.wasHandled then Right(())
            else Left(ToolbarFailure("The document has no place for the part."))
          )
