package ember.editor.profiles

import ember.editor.core.*
import ember.editor.format.*
import ember.editor.image.{ImageNode, MediaReference, MediaUrlPolicy, PositivePixels}
import ember.editor.link.{LinkNode, LinkTarget, LinkUrlPolicy}
import ember.editor.list.{ListItemNode, ListKind, ListNode, ListNumbering}
import ember.editor.richtext.{HeadingLevel, HeadingNode, ParagraphNode, StandardMarks}
import ember.editor.section.{SectionNode, SectionStart}
import ember.editor.table.{TableCellNode, TableNode, TableRowNode}

/** A page of a web site as an Ember document, for the measurements of the display (M1 of the CMS
  * plan): a heading with a lead and a picture, then bands of a heading, two paragraphs with marks
  * and a link, three columns, a list and a picture beside text.
  */
object PageSample:

  private def pt(value: Int): Length = Length.points(value)

  /** The page with `bands` bands after its opening. */
  def document(schema: Schema, bands: Int): Document =
    val generator      = NodeIdGenerator.sequential("p")
    val nodes          = Vector.newBuilder[EditorNode]
    def next(): NodeId = generator.next(_ => false)
    val root           = next()
    val head           = next()

    def add(node: EditorNode): NodeId =
      nodes += node
      node.id

    def run(text: String, marks: TextMark*): NodeId =
      add(TextNode(next(), text, MarkSet.of(marks*)))

    def paragraph(format: FormatSet, inlines: NodeId*): NodeId =
      add(ParagraphNode(next(), inlines.toVector, format))

    def heading(level: HeadingLevel, value: String): NodeId =
      add(HeadingNode(next(), Vector(run(value)), level))

    def link(value: String, target: String): NodeId =
      add(LinkNode(next(), Vector(run(value)), LinkTarget(LinkUrlPolicy.default.unsafe(target))))

    def picture(alt: String): NodeId =
      add(
        ImageNode(
          next(),
          MediaReference(MediaUrlPolicy.default.unsafe("/media/landscape.webp")),
          alt = alt,
          width = Some(PositivePixels(640)),
          height = Some(PositivePixels(360))
        )
      )

    def columns(cells: Vector[NodeId]*): NodeId =
      val row = add(
        TableRowNode(next(), cells.toVector.map(children => add(TableCellNode(next(), children))))
      )
      add(TableNode(next(), Vector(row), header = false))

    def band(index: Int): Vector[NodeId] =
      Vector(
        add(SectionNode.of(next(), SectionStart.Continuous)),
        heading(HeadingLevel.H2, s"Abschnitt $index: Was hier angeboten wird"),
        paragraph(
          FormatSet.empty,
          run("Ein Absatz, wie er auf einer Seite steht, mit "),
          run("hervorgehobenen Stellen", StandardMarks.Strong),
          run(", einem "),
          link("Verweis auf eine andere Seite", "/de/kontakt"),
          run(" und genug Text, dass er auf jedem Gerät über mehrere Zeilen läuft. "),
          run("Farbe", TextColor(Color.rgb(0x2f5496))),
          run(" trägt er auch.")
        ),
        paragraph(
          FormatSet.of(Alignment(Align.Center), SpaceAfter(pt(12))),
          run("Ein zweiter Absatz, mittig gesetzt, mit Abstand zum nächsten Block.")
        ),
        columns(
          Vector.tabulate(3)(column =>
            Vector(
              heading(HeadingLevel.H3, s"Spalte ${column + 1}"),
              paragraph(
                FormatSet.empty,
                run("Kurz beschrieben, was diese Spalte sagt, in zwei bis drei Zeilen Text.")
              )
            )
          )*
        ),
        add(
          ListNode(
            next(),
            Vector.tabulate(4)(item =>
              add(
                ListItemNode(
                  next(),
                  Vector(paragraph(FormatSet.empty, run(s"Punkt ${item + 1} der Aufzählung")))
                )
              )
            ),
            ListKind.Unordered,
            format = FormatSet.of(ListNumbering(DefaultTemplate.Bullets))
          )
        ),
        columns(
          Vector(paragraph(FormatSet.empty, picture("Landschaft am Abend"))),
          Vector(
            paragraph(
              FormatSet.empty,
              run(
                "Der Text neben dem Bild erzählt, was darauf zu sehen ist, und warum es hier steht."
              )
            )
          )
        )
      )

    val blocks = Vector(
      heading(HeadingLevel.H1, "Eine Seite als Dokument"),
      paragraph(
        FormatSet.of(ParagraphStyle(StyleId("Subtitle"))),
        run("Der Vorspann sagt in einem Satz, worum es geht.")
      ),
      paragraph(FormatSet.empty, picture("Das Titelbild der Seite"))
    ) ++ (1 to bands).flatMap(band)

    nodes += RootNode(root, blocks)
    Document.unsafe(
      schema,
      root,
      nodes.result() ++ (DefaultTemplate.headOf(head) +: DefaultTemplate.nodes),
      Some(head)
    )
