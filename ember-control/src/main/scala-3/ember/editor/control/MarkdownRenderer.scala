package ember.editor.control

import com.anjunar.scalaee.ui.component.{AbstractComponent, AbstractCustomComponent}
import com.anjunar.scalaee.ui.html.AttributeDsl
import com.anjunar.scalaee.ui.html.AttributeDsl.setAttribute
import com.anjunar.scalaee.ui.html.ClassDsl.classes
import com.anjunar.scalaee.ui.dsl.DslLayer
import com.anjunar.scalaee.ui.dsl.DslLayer.render
import com.anjunar.scalaee.ui.html.TextComponent.text
import scala.collection.mutable
import scala.util.matching.Regex
import com.anjunar.scalaee.ui.html.ElementComponent

/** Safe Markdown projection for the editor's server-rendered representation.
  *
  * It deliberately creates UI nodes instead of injecting an HTML string. Text is therefore escaped
  * by the normal renderer and Markdown cannot smuggle executable markup into SSR output. It covers
  * the complete public Markdown contract documented by the editor module.
  *
  * A visitor may have written the text to see whether the page survives it. So the work grows with
  * its length and not faster, and what is nested deeper than anybody means is shown as it is
  * written.
  */
private[control] final class MarkdownRenderer(
    source: String,
    policy: MediaUrlPolicy = MediaUrlPolicy.internal
) extends AbstractCustomComponent {
  override def compose(): Unit =
    render(this) {
      given MediaUrlPolicy = policy
      MarkdownRenderer
        .parseBlocks(MarkdownImages.expandReferences(source), depth = 0)
        .foreach(MarkdownRenderer.renderBlock)
    }
}

private object MarkdownRenderer {
  private sealed trait Block
  private final case class Heading(level: Int, value: String)                extends Block
  private final case class Paragraph(value: String)                          extends Block
  private final case class Quote(blocks: Seq[Block])                         extends Block
  private final case class ListBlock(ordered: Boolean, items: Seq[ListItem]) extends Block
  private final case class CodeBlock(language: String, value: String)        extends Block
  private final case class TableBlock(
      header: Seq[String],
      alignments: Seq[Option[String]],
      rows: Seq[Seq[String]]
  ) extends Block
  private case object HorizontalRule extends Block

  /** An entry of a list, and what stands under it: another list, more text. */
  private final case class ListItem(value: String, blocks: Seq[Block])

  private final class Element(tag: String) extends ElementComponent {
    override val tagName: String = tag
  }

  /** How deep lists and quotes may be in each other. */
  private val MaxDepth = 32

  private val headingPattern: Regex     = "^ {0,3}(#{1,6})[ \\t]+(\\S.*)$".r
  private val unorderedPattern: Regex   = "^\\s*[-+*][ \\t]+(.+)$".r
  private val orderedPattern: Regex     = "^\\s*\\d+[.)][ \\t]+(.+)$".r
  private val fencePattern: Regex       = "^\\s*(`{3,})([A-Za-z0-9_+.-]*)\\s*$".r
  private val tableSeparatorCell: Regex = "^:?-{3,}:?$".r

  /** `left`/`center`/`right` from a separator cell's colons, or `None` for plain `---`. */
  private def alignmentOf(separator: String): Option[String] = {
    val trimmed = separator.trim
    (trimmed.startsWith(":"), trimmed.endsWith(":")) match {
      case (true, true)  => Some("center")
      case (true, false) => Some("left")
      case (false, true) => Some("right")
      case _             => None
    }
  }

  /** What can stand in a line, tried in this order at every character. The first is a character
    * that means itself. Each is found or given up before the next of its kind could begin.
    */
  private val inline: Regex = Seq(
    """\\([!-/:-@\[-`{-~])""",
    MarkdownImages.pattern,
    s"""\\[((?:[^\\[\\]\\\\]++|\\\\.)++)\\]\\((${MarkdownImages.destination})(?:\\s++${MarkdownImages.title})?\\)""",
    "`([^`\\n]+)`",
    """\*\*(.+?)\*\*""",
    "__(.+?)__",
    "~~(.+?)~~",
    "==(.+?)==",
    """\+\+(.+?)\+\+""",
    """\*([^*\n]+)\*""",
    "_([^_\\n]+)_"
  ).mkString("|").r

  private def element(tag: String)(body: Element ?=> Unit = {})(using AbstractComponent): Element =
    DslLayer.child(new Element(tag))(body)

  private def parseBlocks(markdown: String, depth: Int): Seq[Block] = if (depth > MaxDepth)
    Seq(Paragraph(markdown.trim))
  else {
    val lines = Option(markdown)
      .getOrElse("")
      .replace("\r\n", "\n")
      .replace('\r', '\n')
      .split("\n", -1)
      .toIndexedSeq
    val result = mutable.ArrayBuffer.empty[Block]
    var index  = 0

    while (index < lines.length) {
      val line = lines(index)
      if (line.trim.isEmpty) index += 1
      else {
        line match {
          case fencePattern(fence, language) =>
            val content      = mutable.ArrayBuffer.empty[String]
            val closingFence = ("^\\s*" + Regex.quote(fence) + "\\s*$").r
            index += 1
            while (index < lines.length && !closingFence.matches(lines(index))) {
              content += lines(index)
              index += 1
            }
            if (index < lines.length) index += 1
            result += CodeBlock(language, content.mkString("\n"))

          case headingPattern(markers, value) =>
            result += Heading(markers.length, withoutClosing(value))
            index += 1

          case value if isHorizontalRule(value) =>
            result += HorizontalRule
            index += 1

          case value if value.trim.startsWith(">") =>
            val quoted = mutable.ArrayBuffer.empty[String]
            while (index < lines.length && lines(index).trim.startsWith(">")) {
              quoted += lines(index).trim.stripPrefix(">").stripPrefix(" ")
              index += 1
            }
            result += Quote(parseBlocks(quoted.mkString("\n"), depth + 1))

          case unorderedPattern(_) =>
            val (list, next) = parseList(lines, index, ordered = false, depth)
            result += list
            index = next

          case orderedPattern(_) =>
            val (list, next) = parseList(lines, index, ordered = true, depth)
            result += list
            index = next

          case _ if isTableStart(lines, index) =>
            val header     = splitTableRow(lines(index))
            val alignments = splitTableRow(lines(index + 1)).map(alignmentOf)
            index += 2
            val rows = mutable.ArrayBuffer.empty[Seq[String]]
            while (
              index < lines.length && lines(index).contains("|") && lines(index).trim.nonEmpty
            ) {
              rows += splitTableRow(lines(index))
              index += 1
            }
            result += TableBlock(header, alignments, rows.toSeq)

          case _ =>
            val paragraph = mutable.ArrayBuffer.empty[String]
            while (
              index < lines.length && lines(index).trim.nonEmpty && !startsBlock(lines, index)
            ) {
              paragraph += lines(index).trim
              index += 1
            }
            if (paragraph.nonEmpty) result += Paragraph(paragraph.mkString(" "))
        }
      }
    }

    result.toSeq
  }

  /** The list that begins at `start`, and the line behind it. What is written further in than its
    * entries belongs to the entry above; an empty line within the list is none of its own.
    */
  private def parseList(
      lines: IndexedSeq[String],
      start: Int,
      ordered: Boolean,
      depth: Int
  ): (Block, Int) = {
    val marker                = if (ordered) orderedPattern else unorderedPattern
    val margin                = indentation(lines(start)) + 2
    def isBelow(line: String) = indentation(line) >= margin
    val items                 = mutable.ArrayBuffer.empty[ListItem]
    var index                 = start
    var isOpen                = true
    while (isOpen) {
      val marker(value) = lines(index): @unchecked
      index += 1
      val below = mutable.ArrayBuffer.empty[String]
      var next  = nextText(lines, index)
      while (next < lines.length && isBelow(lines(next))) {
        below ++= lines.slice(index, next + 1)
        index = next + 1
        next = nextText(lines, index)
      }
      val inner = below.filter(_.trim.nonEmpty).map(indentation).minOption.getOrElse(0)
      items += ListItem(value, parseBlocks(below.map(outdent(_, inner)).mkString("\n"), depth + 1))
      isOpen = next < lines.length && marker.matches(lines(next)) && !isHorizontalRule(lines(next))
      if (isOpen) index = next
    }
    (ListBlock(ordered, items.toSeq), index)
  }

  private def nextText(lines: IndexedSeq[String], from: Int): Int = {
    val next = lines.indexWhere(_.trim.nonEmpty, from)
    if (next < 0) lines.length else next
  }

  private def indentation(line: String): Int =
    line.takeWhile(_.isWhitespace).map(char => if (char == '\t') 4 else 1).sum

  private def outdent(line: String, by: Int): String = {
    val left = indentation(line)
    if (left < by) "" else " " * (left - by) + line.dropWhile(_.isWhitespace)
  }

  private def startsBlock(lines: IndexedSeq[String], index: Int): Boolean = {
    val line = lines(index)
    line match {
      case fencePattern(_, _) | headingPattern(_, _) | unorderedPattern(_) | orderedPattern(_) =>
        true
      case value if value.trim.startsWith(">") || isHorizontalRule(value) => true
      case _ if isTableStart(lines, index)                                => true
      case _                                                              => false
    }
  }

  private def isHorizontalRule(line: String): Boolean = {
    val marks = line.filterNot(_.isWhitespace)
    marks.length >= 3 && "*-_".contains(marks.head) && marks.forall(_ == marks.head) &&
    indentation(line) <= 3
  }

  /** A heading without the `#` that may close it, as `## Heading ##`. */
  private def withoutClosing(heading: String): String = {
    val value = heading.reverse.dropWhile(_.isWhitespace)
    val text  = value.dropWhile(_ == '#')
    (if (text.headOption.forall(_.isWhitespace)) text.dropWhile(_.isWhitespace) else value).reverse
  }

  private def isTableStart(lines: IndexedSeq[String], index: Int): Boolean =
    index + 1 < lines.length && lines(index).contains("|") && {
      val separators = splitTableRow(lines(index + 1))
      separators.nonEmpty && separators.forall(cell => tableSeparatorCell.matches(cell.trim))
    }

  private def splitTableRow(line: String): Seq[String] = {
    val source  = line.trim.stripPrefix("|").stripSuffix("|")
    val cells   = mutable.ArrayBuffer.empty[String]
    val current = new StringBuilder
    var escaped = false
    source.foreach { character =>
      if (character == '|' && !escaped) {
        cells += current.result().trim
        current.clear()
      } else {
        current.append(character)
        escaped = character == '\\' && !escaped
      }
      if (character != '\\') escaped = false
    }
    cells += current.result().trim
    cells.toSeq.map(unescapeTableCell)
  }

  private def unescapeTableCell(value: String): String =
    value.replace("\\|", "|").replace("\\\\", "\\")

  private def renderBlock(block: Block)(using AbstractComponent, MediaUrlPolicy): Unit =
    block match {
      case Heading(level, value) =>
        element(s"h$level") {
          classes = Seq(EditorStyles.heading(level))
          renderInline(value)
        }
      case Paragraph(value) =>
        element("p") {
          classes = Seq(EditorStyles.paragraph)
          renderInline(value)
        }
      case Quote(blocks) =>
        element("blockquote") {
          classes = Seq(EditorStyles.quote)
          blocks.foreach(renderBlock)
        }
      case ListBlock(ordered, items) =>
        val tag = if (ordered) "ol" else "ul"
        element(tag) {
          classes = Seq(if (ordered) EditorStyles.orderedList else EditorStyles.unorderedList)
          items.foreach { item =>
            element("li") {
              classes = Seq(EditorStyles.listItem)
              renderInline(item.value)
              item.blocks.foreach(renderBlock)
            }
          }
        }
      case CodeBlock(language, value) =>
        element("pre") {
          classes = Seq("scalajs-ui-editor-code")
          element("code") {
            classes = Seq("scalajs-ui-editor-code__content")
            if (language.nonEmpty) setAttribute("data-language", language)
            text(value) {}
          }
        }
      case TableBlock(header, alignments, rows) =>
        // Resolved with the `using AttributeDsl` in scope at each call site (the freshly opened
        // th/td), not the table's own -- an explicit clause, unlike a captured closure, is looked
        // up again per call.
        def align(index: Int)(using AttributeDsl): Unit =
          alignments.lift(index).flatten.foreach(setAttribute("align", _))
        element("table") {
          element("thead") {
            element("tr") {
              header.zipWithIndex.foreach { (cell, index) =>
                element("th") { align(index); renderInline(cell) }
              }
            }
          }
          element("tbody") {
            rows.foreach { row =>
              element("tr") {
                row.zipWithIndex.foreach { (cell, index) =>
                  element("td") { align(index); renderInline(cell) }
                }
              }
            }
          }
        }
      case HorizontalRule => element("hr") { classes = Seq(EditorStyles.horizontalRule) }
    }

  private def renderInline(value: String)(using AbstractComponent, MediaUrlPolicy): Unit = {
    val plain         = new StringBuilder
    def flush(): Unit = if (plain.nonEmpty) {
      text(plain.result()) {}
      plain.clear()
    }
    def mark(tag: String, inner: String): Unit = element(tag) { renderInline(inner) }

    var index = 0
    inline.findAllMatchIn(value).foreach { matched =>
      plain ++= value.substring(index, matched.start)
      index = matched.end
      def group(number: Int): Option[String] = Option(matched.group(number))
      group(1) match {
        case Some(character) => plain ++= character
        case None            =>
          flush()
          if (group(3).nonEmpty)
            MarkdownImages.parse(matched.matched, summon[MediaUrlPolicy]).foreach { image =>
              element("img") {
                setAttribute("src", image.src)
                setAttribute("alt", image.alt)
                image.title.foreach(setAttribute("title", _))
                image.widthPx.foreach(value => setAttribute("width", value.toString))
              }
            }
          group(6).foreach { inner =>
            element("a") {
              setAttribute(
                "href",
                MarkdownSecurity.safeLinkUrl(MarkdownImages.address(matched.group(7)))
              )
              renderInline(inner)
            }
          }
          group(9).foreach(code => element("code") { text(code) {} })
          group(10).orElse(group(11)).foreach(mark("strong", _))
          group(12).foreach(mark("s", _))
          group(13).foreach(mark("mark", _))
          group(14).foreach(mark("u", _))
          group(15).orElse(group(16)).foreach(mark("em", _))
      }
    }
    plain ++= value.substring(index)
    flush()
  }

}
