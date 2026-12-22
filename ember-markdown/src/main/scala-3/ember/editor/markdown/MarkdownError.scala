package ember.editor.markdown

import ember.editor.core.*

import scala.collection.mutable

/** A conversion that produced nothing. */
sealed trait MarkdownError extends EditorError

object MarkdownError:

  final case class Unparseable(cause: ParseError) extends MarkdownError:
    def message: String = s"The source could not be parsed: ${cause.render}"

  final case class DuplicateRules(ids: Vector[String]) extends MarkdownError:
    def message: String =
      ids.mkString(
        "Rules registered more than once: ",
        ", ",
        ". One of them would have won silently."
      )

  final case class NoRule(syntax: String, at: SourceSpan) extends MarkdownError:
    def message: String =
      s"No MarkdownRule is registered for `$syntax` at ${at.render}. " +
        "Leaving it out silently would give a document the source does not mean."

  final case class NoNodeRule(node: NodeId, nodeClass: String) extends MarkdownError:
    def message: String =
      s"No MarkdownRule is registered for `${node.value}` ($nodeClass)."

  final case class WouldLose(losses: Vector[MarkdownDiagnostic]) extends MarkdownError:
    def message: String =
      losses
        .map(_.render)
        .mkString(
          "The export would lose information (LossPolicy.Strict): ",
          "; ",
          ". With `LossPolicy.AllowLossy` it is a diagnostic instead of an error."
        )

  final case class InvalidDocument(violations: Vector[Violation]) extends MarkdownError:
    def message: String =
      violations.map(_.render).mkString("The decoded document is invalid: ", "; ", "")
