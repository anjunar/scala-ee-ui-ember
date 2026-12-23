package ember.editor.control.client

import com.anjunar.scalaee.ui.i18n.I18nRuntime
import ember.editor.control.{EditorMessages, MediaUploader, UploadedMediaReference}
import org.scalajs.dom

import scala.concurrent.{Future, Promise}
import scala.scalajs.js

/** Sends the pictures of an author to an address of the application's, which answers with the
  * address the text has them at.
  */
private[client] final class PostedPictures(to: String, words: I18nRuntime) extends MediaUploader:

  def upload(file: dom.File, signal: dom.AbortSignal): Future[UploadedMediaReference] =
    val answer                         = Promise[UploadedMediaReference]()
    val failed: js.Function1[Any, Any] = _ =>
      answer.tryFailure(
        new RuntimeException(words.resolveNow(EditorMessages.imageRefused(file.name)))
      )
    val stored: js.Function1[String, Any] = text =>
      val address = text.trim
      if address.isEmpty then failed(())
      else answer.trySuccess(UploadedMediaReference(address, address))
    val answered: js.Function1[js.Dynamic, Any] = response =>
      if response.ok.asInstanceOf[Boolean] then response.text().`then`(stored, failed)
      else failed(())
    val request = js.Dynamic.literal(
      method = "POST",
      headers = js.Dynamic.literal(
        "Content-Type" -> file.`type`,
        "X-File-Name"  -> js.URIUtils.encodeURIComponent(file.name)
      ),
      credentials = "same-origin",
      body = file,
      signal = signal
    )
    js.Dynamic.global.fetch(to, request).`then`(answered, failed)
    answer.future
