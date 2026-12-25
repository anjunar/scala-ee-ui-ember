package ember.editor.format

import ember.editor.core.*

/** A property of a block that says how its words look, as a mark does: how bold they are, for one.
  *
  * The words have no mark for it, and an output draws it on the block. The tools read it here: bold
  * shows as on in such a block, and switching it off there says so with a [[MarkOff]].
  */
trait WordsFormat extends FormatProperty:

  /** The marks that words of the block look as if they had, where they say nothing themselves. */
  def wordMarks: MarkSet
