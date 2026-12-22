package ember.editor.control

import java.net.{URLDecoder, URLEncoder}
import java.nio.charset.StandardCharsets.UTF_8

/** A query parameter's name or value as text, as JavaScript's `encodeURIComponent` writes it:
  * Java's form encoding with a space as `%20` and with `!'()~` as they are.
  */
private[control] object UrlText {
  def encode(value: String): String =
    URLEncoder
      .encode(value, UTF_8)
      .replace("+", "%20")
      .replace("%21", "!")
      .replace("%27", "'")
      .replace("%28", "(")
      .replace("%29", ")")
      .replace("%7E", "~")

  /** Throws where `value` holds a `%` that is no escape. */
  def decode(value: String): String = URLDecoder.decode(value.replace("+", "%2B"), UTF_8)
}
