package ember.editor.richtext

import ember.editor.core.*

/** A container that belongs to the page and not to the text in it: the place a layout gives a piece
  * of content, Word's content control.
  *
  * A range of text that is copied leaves it behind and takes what stands in it, as it leaves a
  * document's margins behind. Selected as a node it is copied like any other.
  */
trait FrameNode extends ElementNode

/** A frame that is there to be filled in: where a protected document lets nothing be changed but
  * its forms, what stands in such a frame still can be.
  */
trait FillInNode extends FrameNode
