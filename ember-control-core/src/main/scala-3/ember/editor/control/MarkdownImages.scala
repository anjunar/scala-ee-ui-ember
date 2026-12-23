package ember.editor.control

import scala.util.matching.Regex
import scala.collection.mutable

/** The same image grammar is used by Ember, SSR and document validation.
  *
  * It is asked about whatever a visitor has sent, so none of its expressions may go through a text
  * more than once. What repeats is possessive (`++`, `*+`), which on the JVM also needs no stack,
  * and ends where the next image could begin.
  */
private[editor] object MarkdownImages {

  /** Where a link or a picture leads: anything in angle brackets, or without a blank and with its
    * parentheses in pairs.
    */
  private[control] val destination: String =
    """<[^<>\r\n]++>|(?:[^\s()\\]++|\\.|\((?:[^()\\]++|\\.)*+\))++"""

  /** A title in quotation marks. */
  private[control] val title: String = """"((?:[^"\\]++|\\.)*+)""""

  val pattern: String =
    s"""!\\[((?:[^\\]\\\\!]++|\\\\.|!(?!\\[))*+)\\]\\(($destination)(?:\\s++$title)?\\)(?:\\{width=([^{}\\r\\n]*+)\\})?"""
  val regex: Regex = pattern.r

  // An escaped character first, so that no image begins with one.
  private val escapeOrImage: Regex = ("""\\.|""" + pattern).r

  private val definition: Regex =
    ("""^ {0,3}\[((?:[^\]\\]++|\\.)++)\]:[ \t]*+(<[^>\r\n]++>|[^\s]++)(?:[ \t]++""" +
      title + """)?[ \t]*+$""").r
  private val escapeOrReference: Regex = {
    val label = """\[((?:[^\[\]\\]++|\\.)*+)\]"""
    s"""\\\\.|(!?)$label(?:$label)?""".r
  }

  private def isEscape(matched: Regex.Match): Boolean = matched.matched.startsWith("\\")

  /** The address that a [[destination]] says. */
  private[control] def address(destination: String): String =
    unescape(destination.stripPrefix("<").stripSuffix(">"))

  def parse(value: String, policy: MediaUrlPolicy): Option[ImageReference] =
    regex.findFirstMatchIn(value).filter(_.matched == value).flatMap { matched =>
      val rawWidth = Option(matched.group(4))
      val width    = rawWidth.flatMap(_.toIntOption).filter(_ > 0)
      if (rawWidth.isDefined && (width.isEmpty || !rawWidth.get.matches("[1-9][0-9]*"))) None
      else {
        val src = address(matched.group(2))
        MediaUrlPolicy
          .checked(policy, src)
          .map(ref =>
            ImageReference(
              ref.src,
              unescape(matched.group(1)),
              Option(matched.group(3)).map(unescape),
              width,
              ref.mediaId
            )
          )
      }
    }

  def format(value: ImageReference, policy: MediaUrlPolicy): String = {
    val image = MediaUrlPolicy
      .image(policy, value)
      .getOrElse(
        throw new IllegalArgumentException("Image URL is not an allowed internal media reference")
      )
    val title = image.title.map(text => " \"" + escape(text) + "\"").getOrElse("")
    val width = image.widthPx.map(value => s"{width=$value}").getOrElse("")
    s"![${escape(image.alt)}](${escapeUrl(image.src)}$title)$width"
  }

  private def escapeUrl(value: String): String =
    value.replace("(", "\\(").replace(")", "\\)")
  private def escape(value: String): String =
    value
      .replace("\\", "\\\\")
      .replace("[", "\\[")
      .replace("]", "\\]")
      .replace("\"", "\\\"")
      .replace("\r", " ")
      .replace("\n", " ")
  private def unescape(value: String): String = """\\([!"#$%&'()*+,\-./:;<=>?@\[\]\\^_`{|}~])""".r
    .replaceAllIn(value, matched => Regex.quoteReplacement(matched.group(1)))

  /** Protect fenced/indented code and inline code before examining image syntax. */
  private[control] def mapProse(source: String)(convert: String => String): String = {
    var fence: Option[(Char, Int)] = None
    source
      .split("\n", -1)
      .map { line =>
        val trimmed = line.dropWhile(_ == ' ')
        val marker  = trimmed.takeWhile(c => c == '`' || c == '~')
        if (fence.nonEmpty) {
          val (character, length) = fence.get
          if (
            trimmed
              .takeWhile(_ == character)
              .length >= length && trimmed.dropWhile(_ == character).trim.isEmpty
          ) fence = None
          line
        } else if (marker.length >= 3 && marker.distinct.length == 1) {
          fence = Some(marker.head -> marker.length); line
        } else if (line.startsWith("    ") || line.startsWith("\t")) line
        else {
          val output = new StringBuilder
          var index  = 0
          var prose  = 0
          while (index < line.length) {
            if (line(index) == '`') {
              val other = line.indexWhere(_ != '`', index)
              val run   = line.substring(index, if (other < 0) line.length else other)
              val end   = line.indexOf(run, index + run.length)
              if (end >= 0) {
                output.append(convert(line.substring(prose, index)))
                output.append(line.substring(index, end + run.length))
                index = end + run.length; prose = index
              } else index += run.length
            } else index += 1
          }
          output.append(convert(line.substring(prose))).result()
        }
      }
      .mkString("\n")
  }

  private[control] def images(source: String)(replace: Regex.Match => String): String =
    mapProse(expandReferences(Option(source).getOrElse(""))) { prose =>
      escapeOrImage.replaceAllIn(
        prose,
        matched =>
          Regex.quoteReplacement(if (isEscape(matched)) matched.matched else replace(matched))
      )
    }

  /** Resolve reference definitions before handing Markdown to the native Markdown codec.
    * Definitions shared by ordinary links are expanded there as well, so removing a consumed
    * definition never breaks another use. Code and escaped examples remain untouched.
    */
  def expandReferences(source: String): String = {
    def label(value: String): String = unescape(value).trim.replaceAll("\\s+", " ").toLowerCase
    val definitions                  = mutable.Map.empty[String, (String, String)]
    mapProse(source) { prose =>
      definition.findFirstMatchIn(prose).foreach { matched =>
        definitions.getOrElseUpdate(
          label(matched.group(1)),
          matched
            .group(2) -> Option(matched.group(3)).map(value => " \"" + value + "\"").getOrElse("")
        )
      }
      prose
    }
    if (definitions.isEmpty) return source
    val used     = mutable.Set.empty[String]
    val expanded = mapProse(source) { prose =>
      if (definition.matches(prose)) prose
      else
        escapeOrReference.replaceAllIn(
          prose,
          matched => {
            def key =
              label(Option(matched.group(3)).filter(_.nonEmpty).getOrElse(matched.group(2)))
            val inline = matched.end < prose.length && prose(matched.end) == '('
            val result =
              if (isEscape(matched) || inline) matched.matched
              else
                definitions.get(key) match {
                  case Some((destination, title)) =>
                    used += key
                    s"${matched.group(1)}[${matched.group(2)}]($destination$title)"
                  case None => matched.matched
                }
            Regex.quoteReplacement(result)
          }
        )
    }
    mapProse(expanded) { prose =>
      definition.findFirstMatchIn(prose) match {
        case Some(matched) if used(label(matched.group(1))) => ""
        case _                                              => prose
      }
    }
  }

  def discardEmbedded(source: String): String = images(source) { matched =>
    val src = matched.group(2).stripPrefix("<").stripSuffix(">").toLowerCase
    if (src.startsWith("data:") || src.startsWith("blob:")) "" else matched.matched
  }

  def validationError(source: String, policy: MediaUrlPolicy): Option[String] = {
    var invalid = false
    images(source) { matched =>
      if (parse(matched.matched, policy).isEmpty) invalid = true
      matched.matched
    }
    Option.when(invalid)("Images require an internal URL and an optional positive pixel width.")
  }
}
