package ember.editor.control

import scala.scalajs.js

/** A query parameter's name or value as text (see the JVM's in `scala-jvm`). */
private[control] object UrlText {
  def encode(value: String): String = js.URIUtils.encodeURIComponent(value)

  /** Throws where `value` holds a `%` that is no escape. */
  def decode(value: String): String = js.URIUtils.decodeURIComponent(value)
}
