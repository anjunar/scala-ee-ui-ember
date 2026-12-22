package ember.editor.link

import ember.editor.core.*

/** Why a URL was refused. */
sealed trait LinkError extends EditorError

object LinkError:

  final case class Empty(override val path: DiagnosticPath) extends LinkError:
    def message: String = "An empty address is not a link."

  final case class ForbiddenScheme(scheme: String, override val path: DiagnosticPath)
      extends LinkError:
    def message: String =
      s"The scheme `$scheme` is not allowed for a link. " +
        "The schemes of the profile and relative addresses are."

  final case class ProtocolRelative(override val path: DiagnosticPath) extends LinkError:
    def message: String =
      "`//host/...` takes the scheme of the page. An absolute address names its scheme."

  final case class Malformed(reason: String, override val path: DiagnosticPath) extends LinkError:
    def message: String = reason
