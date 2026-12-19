package ember.editor.actions

import ember.editor.core.DocumentRead
import ember.editor.format.ThemeNode

/** The colours of a document's design for the tools that offer colours (3.6). */
object ThemeColours:

  private val accent = "accent(\\d+)".r

  /** The colours of the document's theme, each with its name; none without a theme. */
  def of(document: DocumentRead, text: ActionText): Vector[(Int, String)] =
    ThemeNode.in(document).colors.map(color => color.value -> name(color.slot, text))

  /** What a slot is called in the tools: `Accent 1`; a slot the tools do not know by its own name.
    */
  def name(slot: String, text: ActionText): String =
    val words = RibbonText.over(text)
    slot match
      case accent(number) => words("theme-accent", number)
      case _              =>
        val key = s"theme-$slot"
        Some(words(key)).filter(_ != key).getOrElse(slot)
