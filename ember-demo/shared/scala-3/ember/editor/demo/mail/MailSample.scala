package ember.editor.demo.mail

import ember.editor.core.*
import ember.editor.document.DocumentProfile
import ember.editor.format.*
import ember.editor.json.DocumentJson
import ember.editor.richtext.{ParagraphNode, StandardMarks}
import ember.editor.table.{TableCellNode, TableNode, TableRowNode}

/** The message of the mail composer's page in both demos (RB4): a few lines and a small table, in
  * the document editor without pages, under the mail ribbon of one tab (docs/RIBBON-PLAN.md, 6.4).
  * With the caret in the table its chip stands at the line's end. The browser demo (`ember-demo`)
  * and the JavaFX demo (`ember-fx-demo`) compile this one file, so both show the same message.
  */
object MailSample:

  /** The mail composer's profile: the Word profile's formatting, no pages (5.12). */
  def profile: DocumentProfile = new DocumentProfile()

  /** Whom the message is for, shown above it. */
  val to: String = "anna.berger@example.org"

  /** What the message is about, shown above it. */
  val subject: String = "Summer party on Thursday"

  /** The message as Ember JSON. */
  def json: Either[String, String] =
    val chosen    = profile
    val generator = NodeIdGenerator.sequential("m")
    for
      resolved <- ExtensionResolver
        .resolve(chosen.extensions(generator))
        .left
        .map(_.map(_.render).mkString("; "))
      document <- this
        .document(resolved.schema, generator)
        .left
        .map(_.map(_.render).mkString("; "))
      text <- DocumentJson
        .encodeToString(document, chosen.json)
        .left
        .map(_.map(_.message).mkString("; "))
    yield text

  /** The message under `schema`, its ids from `generator`. */
  def document(schema: Schema, generator: NodeIdGenerator): Either[Vector[Violation], Document] =
    val nodes          = Vector.newBuilder[EditorNode]
    def next(): NodeId = generator.next(_ => false)
    val root           = next()
    val head           = next()

    def run(text: String, marks: TextMark*): NodeId =
      val id = next()
      nodes += TextNode(id, text, MarkSet.of(marks*))
      id

    def paragraph(runs: NodeId*): NodeId =
      val id = next()
      nodes += ParagraphNode(id, runs.toVector, FormatSet.empty)
      id

    def text(value: String): NodeId = paragraph(run(value))

    def cell(value: String, header: Boolean = false): NodeId =
      val id = next()
      nodes += TableCellNode(id, Vector(text(value)), header = header)
      id

    // Who brings what: a table of three columns under a row of headings, in Word's grid style.
    def table(): NodeId =
      val id   = next()
      val rows = Vector(
        Vector(cell("What", header = true), cell("Who", header = true), cell("By", header = true)),
        Vector(cell("Cakes and salads"), cell("Anna"), cell("Wednesday")),
        Vector(cell("Drinks"), cell("Ben"), cell("Thursday, noon")),
        Vector(cell("Music"), cell("still open"), cell("Tuesday"))
      ).map { cells =>
        val row = next()
        nodes += TableRowNode(row, cells)
        row
      }
      nodes += TableNode(
        id,
        rows,
        header = true,
        format = FormatSet.of(
          TableStyle(DefaultTemplate.GridTable4),
          TableStyleOptions(TableLook.word)
        )
      )
      id

    val blocks = Vector(
      text("Hello Anna,"),
      paragraph(
        run("The summer party is on "),
        run("Thursday from 5 p.m.", StandardMarks.Strong),
        run(" in the courtyard. The table says who brings what; feel free to add yourself.")
      ),
      table(),
      paragraph(
        run("The commands stand in "),
        run("one", StandardMarks.Emphasis),
        run(
          " line above the message. The arrow after a group opens all of it, and with the caret in " +
            "the table the line ends in a chip with the table's commands."
        )
      ),
      text("Best regards"),
      text("Ben")
    )

    nodes += RootNode(root, blocks)
    nodes += DefaultTemplate.headOf(head)
    // The template's style sheet says the message's language: English is its default.
    nodes ++= DefaultTemplate.nodes
    Document.build(schema, root, nodes.result(), Some(head))
