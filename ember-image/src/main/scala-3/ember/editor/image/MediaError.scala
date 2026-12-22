package ember.editor.image

import ember.editor.core.*

/** Why a media source was refused. */
sealed trait MediaError extends EditorError

object MediaError:

  final case class Empty(override val path: DiagnosticPath) extends MediaError:
    def message: String = "An empty address is not an image source."

  final case class ForbiddenScheme(scheme: String, override val path: DiagnosticPath)
      extends MediaError:
    def message: String =
      s"The scheme `$scheme` is not allowed for an image. " +
        "`data:`, `blob:` and active schemes are no permanent source."

  final case class ProtocolRelative(override val path: DiagnosticPath) extends MediaError:
    def message: String =
      "`//host/...` takes the scheme of the page and so is no fixed source."

  final case class ForbiddenHost(host: String, override val path: DiagnosticPath)
      extends MediaError:
    def message: String = s"The host `$host` is not on the allowlist."

  final case class AmbiguousUrl(override val path: DiagnosticPath) extends MediaError:
    def message: String = "Backslashes are not allowed in a permanent image source."
