package ember.editor.core

/** What was worked out for the documents asked about last.
  *
  * The views ask the same thing about one document again and again: each paragraph for the sections
  * of its page, each run for the style sheet. A document never changes, so the first answer holds
  * for all of them. A browser has one document before it and keeps one answer; a server draws the
  * pages of several readers at once, each in a thread of its own, and keeps one for each of them:
  * with a single place they would drop each other's answer at every turn.
  *
  * Threads may ask at the same time. An answer that two of them work out is the same one twice, and
  * one that gets lost between them is worked out again.
  *
  * @param places
  *   for how many documents an answer is kept, the oldest leaving first
  */
private[editor] final class DocumentAnswers[A](places: Int = KeptDocuments.count):

  // Newest first. The list is replaced, never changed, so whoever reads it sees whole answers.
  @volatile private var kept: List[(DocumentRead, A)] = Nil

  /** The answer for a document, worked out where none is kept. */
  def of(document: DocumentRead)(answer: => A): A =
    val known = find(document, kept)
    if known != null then known._2
    else
      val made = answer
      keep(document, made)
      made

  /** The answer kept last, whatever document it is for: what the next one may build on. */
  def latest: Option[A] = kept.headOption.map(_._2)

  /** Takes an answer that was worked out elsewhere. */
  def keep(document: DocumentRead, answer: A): Unit =
    kept = (document, answer) :: kept.filterNot(_._1 eq document).take(places - 1)

  @annotation.tailrec
  private def find(document: DocumentRead, in: List[(DocumentRead, A)]): (DocumentRead, A) | Null =
    in match
      case head :: tail => if head._1 eq document then head else find(document, tail)
      case Nil          => null
