package ember.editor.sdt

import ember.editor.core.*

/** A page on its way to another state: in a transaction of an editor, or by itself. What changes a
  * page through it does so in both.
  */
private[editor] trait PageDraft:
  def document: Document
  def apply(operation: Operation): Unit

private[editor] object PageDraft:

  /** A page nobody edits. The first operation that fails is the result, and none after it runs. */
  final class Copy(start: Document) extends PageDraft:
    private var reached: Either[OperationError, Document] = Right(start)

    def document: Document = reached.getOrElse(start)

    def result: Either[OperationError, Document] = reached

    def apply(operation: Operation): Unit =
      reached = reached.flatMap(_.applyOperation(operation).map(_.document))

  /** An operation that fails fails the transaction. */
  final class Edited(scope: TransformScope) extends PageDraft:
    def document: Document                = scope.document
    def apply(operation: Operation): Unit = scope.apply(operation): Unit
