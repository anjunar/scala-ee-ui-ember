package ember.editor.control

import scala.annotation.implicitNotFound

/** What a model's member may hold to be edited by an editor written as a typed selector,
  * `editor(_.body)`: text, or text the model may lack, whose `None` is the empty editor.
  *
  * The editor's value is Markdown, so there is nothing to convert a number or a date with: a member
  * of another type is a compile error where the editor is written.
  */
@implicitNotFound(
  "An editor's value is Markdown text: it edits a member that holds String or Option[String], not ${V}"
)
sealed trait MarkdownMember[V]

object MarkdownMember extends MarkdownMemberLowPriority {
  given text: MarkdownMember[String] = new MarkdownMember[String] {}
}

/** Behind `text`, so that a selector whose member does not exist reports that and no ambiguity. */
sealed trait MarkdownMemberLowPriority {
  given optionalText: MarkdownMember[Option[String]] = new MarkdownMember[Option[String]] {}
}
