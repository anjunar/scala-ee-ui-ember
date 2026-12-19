package ember.editor.web

import ember.editor.core.*
import ember.editor.image.{MediaReference, MediaUrl}

/** What a site says of its pages' layout, beside what each page says itself and where no theme says
  * it ([[PageWidth]]).
  *
  * @param content
  *   how wide the content of a band is that says nothing of it ([[BandWidth]])
  * @param side
  *   the space content keeps to both edges of the window, where it is as wide
  * @param pictures
  *   the sizes the site's media service has of a picture
  */
final case class WebOptions(
    content: Length = Length.pixels(1120),
    side: Length = Length.pixels(24),
    pictures: PictureSizes = PictureSizes.none
):
  if content.toEmu <= 0 then
    throw EditorContractViolation(s"Content has a width: ${content.toEmu} EMU")
  notNegative(side, "The space beside the content")

/** A picture as a media service gives it for a place `width` pixels wide. */
final case class PictureSize(src: MediaUrl, width: Int):
  if width < 1 then throw EditorContractViolation(s"A picture has a width: $width")

/** Which sizes of a picture a site can give, so that a telephone loads a small one. */
trait PictureSizes:

  /** The sizes of a picture, or none for a picture that comes as it is. */
  def of(picture: MediaReference): Vector[PictureSize]

object PictureSizes:

  /** Every picture as it is. */
  val none: PictureSizes = _ => Vector.empty
