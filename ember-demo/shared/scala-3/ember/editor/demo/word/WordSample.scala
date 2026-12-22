package ember.editor.demo.word

import ember.editor.autocorrect.{AutoCorrect, AutoCorrectEntry, AutoCorrectSettings}
import ember.editor.core.*
import ember.editor.decoration.SpellChecker
import ember.editor.document.{DocumentProfile, PictureCrop, PictureRotation, ProfileAddition}
import ember.editor.field.{FieldKind, FieldNode, ReferenceShow, TocNode, TocSpec}
import ember.editor.format.*
import ember.editor.image.{ImageNode, MediaReference, MediaUrl, MediaUrlPolicy, PositivePixels}
import ember.editor.json.DocumentJson
import ember.editor.layout.Pages
import ember.editor.note.{NoteKind, NoteNode}
import ember.editor.review.{Author, AuthorProvider, Change, CommentNode, CommentRefs, CommentThreadNode, CommentsNode, Deleted, Inserted, Review, ReviewSettings, Timestamp, TrackChangesNode}
import ember.editor.list.{ListItemNode, ListKind, ListNode, ListNumbering}
import ember.editor.richtext.{HeadingLevel, HeadingNode, ParagraphNode, StandardMarks}
import ember.editor.section.{FirstSectionNode, FloatAlign, FloatAxis, FloatDistances, FloatFrom, FloatWrap, Floating, HeaderFooterNode, HeaderFooterRole, Hyphenation, LineNumbering, SectionBreak, SectionNode, SectionStart, TextBoxNode}
import ember.editor.table.{ColumnSpan, Covered, TableCellNode, TableNode, TableRowNode}

/** The document of the Word editor's page in both demos (D-WL123): a short English tour of what WL2
  * to WL9 built, styles and character formatting, numbering, a table with a style and merged cells,
  * find and replace, spelling and pages; a header and a footer with page numbers, a table of
  * contents, a footnote and fields (WL6); a comment and tracked changes (WL8); a floating picture,
  * a text box, line numbers and hyphenation (WL9). The browser demo (`ember-demo`) and the JavaFX
  * demo (`ember-fx-demo`) compile this one file, so both show the same document.
  */
object WordSample:

  /** Comments and tracked changes (WL8), by the demo's one author. */
  val review: ProfileAddition =
    Review.addition(ReviewSettings(authors = AuthorProvider.fixed(Author("demo", "Demo", "DE"))))

  /** Autocorrect (WL10), with Word's symbols and a few typing errors of the demo's own; the options
    * dialog of both demos changes it for every editor.
    */
  val autoCorrect: AutoCorrect = new AutoCorrect(
    AutoCorrectSettings(
      entries = AutoCorrectSettings.symbols ++ Vector(
        AutoCorrectEntry("adn", "and"),
        AutoCorrectEntry("nto", "not"),
        AutoCorrectEntry("teh", "the"),
        AutoCorrectEntry("brgds", "Best regards")
      ),
      exceptions = abbreviations,
      language = "en-US"
    ),
    // The review cannot record a list or a link autocorrect makes: none while changes are tracked.
    document => !TrackChangesNode.isOn(document)
  )

  // The abbreviations of English alone: the settings' own list has the German ones as well.
  private def abbreviations: Vector[String] =
    ("approx. cf. Co. Corp. Dept. Dr. e.g. etc. Fig. i.e. Inc. Jr. Ltd. max. min. Mr. Mrs. Ms. No. " +
      "pp. Prof. Sr. St. vs. Jan. Feb. Mar. Apr. Aug. Sep. Sept. Oct. Nov. Dec.")
      .split(' ')
      .toVector

  /** The demos' Word profile, with the review and autocorrect; the editors add the pages. `media`
    * is the sources of pictures it accepts: the JavaFX demo shows its picture from a file.
    */
  def editorProfileWith(media: MediaUrlPolicy): DocumentProfile =
    new DocumentProfile(media = media, additions = Vector(review, autoCorrect.addition))

  /** The browser demo's profile: pictures from its own site. */
  def editorProfile: DocumentProfile = editorProfileWith(MediaUrlPolicy.default)

  /** The profile of the demos' Word editor: the Word profile with pages and the review. */
  def profile: DocumentProfile = Pages.profile(editorProfile)

  /** The floating picture of the browser demo: the landscape its site serves. */
  val picture: String = "./landscape.svg"

  /** The sample as Ember JSON for [[profile]], with its floating picture from `picture`. */
  def json: Either[String, String] = json(picture, MediaUrlPolicy.default)

  /** The sample as Ember JSON, its floating picture from `picture`, which `media` accepts. */
  def json(picture: String, media: MediaUrlPolicy): Either[String, String] =
    val chosen    = Pages.profile(editorProfileWith(media))
    val generator = NodeIdGenerator.sequential("w")
    for
      resolved <- ExtensionResolver
        .resolve(chosen.extensions(generator))
        .left
        .map(_.map(_.render).mkString("; "))
      source   <- media.parse(picture).left.map(_.render)
      document <- this
        .document(resolved.schema, generator, source)
        .left
        .map(_.map(_.render).mkString("; "))
      text <- DocumentJson
        .encodeToString(document, chosen.json)
        .left
        .map(_.map(_.message).mkString("; "))
    yield text

  /** The misspelt words of the sample, with their corrections. */
  val typos: Map[String, Vector[String]] = Map(
    "speling"  -> Vector("spelling"),
    "documnet" -> Vector("document", "documents")
  )

  /** The JavaFX demo's spell check without a dictionary: it knows the typos above, every other word
    * passes. An application hands `ember-fx-spelling`'s Hunspell checker instead.
    */
  val spelling: SpellChecker = new SpellChecker:
    def check(word: String, language: Option[String]): Option[Boolean] =
      Some(!typos.contains(word.toLowerCase))
    def suggest(word: String, language: Option[String], limit: Int): Vector[String] =
      typos.getOrElse(word.toLowerCase, Vector.empty).take(limit)

  private def pt(value: Int): Length = Length.points(value)

  // A tab stop at the end of the line with a leader of dots.
  private val leaders = FormatSet.of(TabStops.of(TabStop(pt(425), TabAlign.End, TabLeader.Dots)))

  /** The sample under `schema`, its ids from `generator`, its floating picture from `picture`. */
  def document(
      schema: Schema,
      generator: NodeIdGenerator,
      picture: MediaUrl = MediaUrlPolicy.default.unsafe(WordSample.picture)
  ): Either[Vector[Violation], Document] =
    val nodes          = Vector.newBuilder[EditorNode]
    def next(): NodeId = generator.next(_ => false)
    val root           = next()
    val head           = next()

    def run(text: String, marks: TextMark*): NodeId =
      val id = next()
      nodes += TextNode(id, text, MarkSet.of(marks*))
      id

    def paragraph(format: FormatSet, runs: NodeId*): NodeId =
      val id = next()
      nodes += ParagraphNode(id, runs.toVector, format)
      id

    def add(node: EditorNode): NodeId =
      nodes += node
      node.id

    def text(value: String, format: FormatSet = FormatSet.empty): NodeId =
      paragraph(format, run(value))

    def field(kind: FieldKind): NodeId = add(FieldNode(next(), kind))

    // A story of one paragraph: a header's, a footer's, a note's, a comment's.
    def header(role: HeaderFooterRole, inlines: NodeId*): NodeId =
      add(HeaderFooterNode(next(), role, children = Vector(paragraph(FormatSet.empty, inlines*))))

    def note(value: String): NodeId =
      add(NoteNode(next(), NoteKind.Footnote, Vector(text(value))))

    // The review's demo author, and a moment for its changes and its comment.
    val author   = Author("demo", "Demo", "DE")
    val at       = Timestamp.parse("2026-12-17T09:00:00Z")
    val thread   = next()
    val comments = add(
      CommentsNode(
        CommentsNode.fixedId,
        Vector(
          add(
            CommentThreadNode(
              thread,
              Vector(
                add(
                  CommentNode(
                    next(),
                    author,
                    at,
                    Vector(
                      text(
                        "A comment: the reviewing pane shows it with its replies."
                      )
                    )
                  )
                )
              )
            )
          )
        )
      )
    )

    // Header and footer of every page, and automatic hyphenation for the whole document (WL6, WL9).
    val first = FirstSectionNode(
      FirstSectionNode.fixedId,
      FormatSet.of(Hyphenation(auto = true)),
      Vector(
        header(HeaderFooterRole.Header, run("Ember Word editor · Sample document")),
        header(
          HeaderFooterRole.Footer,
          run("Page "),
          field(FieldKind.PageNumber),
          run(" of "),
          field(FieldKind.PageCount)
        )
      )
    )
    nodes += first

    // A picture and a text box at the right margin, the text around them (WL9).
    val right = Floating(
      FloatAxis(FloatFrom.Margin, align = Some(FloatAlign.End)),
      FloatAxis(FloatFrom.Paragraph),
      FloatWrap.Square,
      FloatDistances(start = Length.millimetres(3), end = Length.millimetres(3))
    )
    def floatingPicture(): NodeId =
      add(
        ImageNode(
          next(),
          MediaReference(picture),
          alt = "Abstract landscape in warm evening colors",
          width = Some(PositivePixels(240)),
          height = Some(PositivePixels(103)),
          format = FormatSet.of(right)
        )
      )
    // A picture in the line, turned a little and cropped to its middle: its handles' work (WL11).
    def turnedPicture(): NodeId =
      add(
        ImageNode(
          next(),
          MediaReference(picture),
          alt = "Part of the landscape, slightly rotated",
          width = Some(PositivePixels(150)),
          height = Some(PositivePixels(90)),
          format = FormatSet.of(
            PictureRotation.ofDegrees(6).get,
            PictureCrop.ofShares(0.2, 0.1, 0.2, 0.1).get
          )
        )
      )
    def textBox(): NodeId =
      add(
        TextBoxNode(
          next(),
          Length.millimetres(55),
          Length.millimetres(24),
          Vector(
            text("A text box", FormatSet.of(Alignment(Align.Center))),
            text("It stands at the right margin; click into it and write.")
          ),
          FormatSet.of(right)
        )
      )

    def styled(style: StyleId, value: String): NodeId =
      text(value, FormatSet.of(ParagraphStyle(style)))

    def heading(value: String, format: Numbering => FormatSet = FormatSet.of(_)): NodeId =
      val id = next()
      nodes += HeadingNode(
        id,
        Vector(run(value)),
        HeadingLevel.H1,
        format(Numbering.Numbered(DefaultTemplate.Headings, 0))
      )
      id

    def list(definition: NumberingId, kind: ListKind, items: (String, Vector[String])*): NodeId =
      val id       = next()
      val children = items.toVector.map { (item, nested) =>
        val itemId = next()
        val inner  = Option.when(nested.nonEmpty) {
          val listId = next()
          val inside = nested.map { value =>
            val nestedId = next()
            nodes += ListItemNode(nestedId, Vector(text(value)))
            nestedId
          }
          nodes += ListNode(listId, inside, kind, format = FormatSet.of(ListNumbering(definition)))
          listId
        }
        nodes += ListItemNode(itemId, text(item) +: inner.toVector)
        itemId
      }
      nodes += ListNode(id, children, kind, format = FormatSet.of(ListNumbering(definition)))
      id

    def cell(value: String, header: Boolean = false, format: FormatSet = FormatSet.empty): NodeId =
      val id = next()
      nodes += TableCellNode(id, Vector(text(value)), header = header, format = format)
      id

    def table(): NodeId =
      val id   = next()
      val rows = Vector(
        Vector(
          cell("Module", header = true),
          cell("Platform", header = true),
          cell("Since", header = true)
        ),
        Vector(cell("ember-document-control"), cell("Browser"), cell("WL2")),
        Vector(cell("ember-fx-document-control"), cell("JavaFX"), cell("WL2")),
        Vector(cell("ember-page"), cell("Browser"), cell("WL5")),
        Vector(cell("ember-fx-page"), cell("JavaFX"), cell("WL5")),
        Vector(
          cell(
            "Shared: ember-format, ember-layout and ember-section, on both platforms",
            format = FormatSet.of(ColumnSpan(3))
          ),
          cell("", format = FormatSet.of(Covered)),
          cell("", format = FormatSet.of(Covered))
        )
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

    val pagesHeading = heading("Pages", numbered => FormatSet.of(numbered, PageBreakBefore(true)))
    val change       = (id: String) => Change(id, author, at)

    val blocks = Vector(
      styled(StyleId("Title"), "Ember Word editor"),
      styled(
        StyleId("Subtitle"),
        "Styles, numbering, tables, search, spelling, pages, headers and footers, comments and " +
          "changes, objects"
      ),
      paragraph(FormatSet.empty, run("Contents", StandardMarks.Strong)),
      add(TocNode(next(), TocSpec(1))),
      heading("Styles and characters"),
      paragraph(
        FormatSet.empty,
        run(
          "This document is written with Ember, the editor that edits the same document in the " +
            "browser and on JavaFX. Choose a style above, or set characters in "
        ),
        run("bold", StandardMarks.Strong),
        run(", "),
        run("italic", StandardMarks.Emphasis),
        run(", "),
        run("underline", StandardMarks.Underline),
        run(", "),
        run("strikethrough", StandardMarks.Strike),
        run(", "),
        run("superscript", VerticalPosition(Script.Superscript)),
        run(" and "),
        run("subscript", VerticalPosition(Script.Subscript)),
        run(".")
      ),
      paragraph(
        FormatSet.empty,
        run("The Font dialog sets "),
        run("the font", FontFamily(FontName("Times New Roman"))),
        run(", "),
        run("the size", FontSize.points(14)),
        run(", "),
        run("the color", TextColor(Color.rgb(0xc00000))),
        run(" and "),
        run("a highlight", Highlight(Color.rgb(0xffff00))),
        run(
          "; the Paragraph dialog sets indents, spacing, line spacing and tab stops. The ruler above " +
            "the page shows the indents and tab stops of the paragraph the caret is in."
        )
      ),
      styled(StyleId("Quote"), "One document, two platforms, one model."),
      text("Platforms\tBrowser and JavaFX", leaders),
      text("Status\tWL5, pages", leaders),
      heading("Numbering"),
      text(
        "The ribbon makes lists with bullets, with numbers or as an outline; Tab and Shift+Tab " +
          "change the level. The headings of this document are numbered as well."
      ),
      list(
        DefaultTemplate.Outline,
        ListKind.Ordered,
        "Plan"   -> Vector("Collect goals", "Set dates"),
        "Write"  -> Vector.empty,
        "Review" -> Vector("Read", "Correct")
      ),
      list(
        DefaultTemplate.Bullets,
        ListKind.Unordered,
        "Bold with Ctrl+B, italic with Ctrl+I" -> Vector.empty,
        "Undo with Ctrl+Z, redo with Ctrl+Y"   -> Vector.empty
      ),
      heading("Tables"),
      text(
        "You can merge cells and split them again, drag the edges of columns, and insert and delete " +
          "rows and columns. A table style colors the header row, the first column and the bands."
      ),
      table(),
      heading("Search and spelling"),
      text(
        "Ctrl+F searches the whole document, Ctrl+H replaces; F3 and Shift+F3 go to the next and " +
          "the previous match. Try it with the word page."
      ),
      text(
        "The speling check reads every word in the language of its text. This documnet has two " +
          "typing errors on purpose: a right click on an underlined word shows the suggestions."
      ),
      heading("Headers and footers, fields and footnotes"),
      paragraph(
        FormatSet.empty,
        run(
          "The header stands at the top of every page, the footer with “Page X of Y” at the bottom: " +
            "a double click there edits them, the group Header & Footer on the Insert tab inserts " +
            "them. This sentence has a footnote."
        ),
        note("The footnote stands at the bottom of the page of its reference and moves with it."),
        run(" The chapter “Pages” begins on page "),
        field(FieldKind.CrossReference(pagesHeading, ReferenceShow.Page)),
        run(", a cross-reference; today is "),
        field(FieldKind.DateTime("MMMM d, yyyy")),
        run(
          ". The table of contents above follows the headings; the References tab inserts footnotes, " +
            "captions and cross-references."
        )
      ),
      heading("Comments and changes"),
      paragraph(
        FormatSet.empty,
        run(
          "The Review tab shows comments and changes, the reviewing pane lists them beside the " +
            "pages. "
        ),
        run("This sentence", CommentRefs(Set(thread))),
        run(" has a comment; "),
        run("this text is marked as inserted", Inserted(change("demo-1"))),
        run(", "),
        run("this one as deleted", Deleted(change("demo-2"))),
        run(
          ". With Track Changes on, every edit is marked like this; Accept keeps it and Reject takes " +
            "it back."
        )
      ),
      pagesHeading,
      text(
        "In the page view Ember lays the text out on A4 pages. This heading begins a new page " +
          "because its paragraph asks for a page break before it."
      ),
      text(
        "The status bar at the bottom shows the page of the caret and the number of words, switches " +
          "between the page view and the draft view, and zooms. Switching keeps the selection and the " +
          "history: an undo holds in both views."
      ),
      text(
        "The Layout tab sets up the page: size, orientation and margins. A paragraph that no longer " +
          "fits on a page is split; a heading stays with the paragraph that follows it, and a single " +
          "line is not left alone at the end or at the start of a page."
      ),
      text(
        "Keep typing at the end of a page, and the text flows onto the next one. Print puts the pages " +
          "out as they stand here."
      ),
      // A section of its own on a new page, with line numbers (WL9).
      add(
        SectionNode(
          next(),
          FormatSet.of(SectionBreak(SectionStart.NextPage), LineNumbering())
        )
      ),
      heading("Objects, line numbers and hyphenation"),
      paragraph(
        FormatSet.empty,
        floatingPicture(),
        run(
          "The picture floats at the right margin and the text makes room for it: it stands above and " +
            "below, not yet beside it. The Picture tab sets its position and how text wraps; “Behind " +
            "Text” puts the picture under the lines. Long words such as internationalization, " +
            "counterrevolutionaries or electroencephalographically are divided at the end of a line, " +
            "because automatic hyphenation is on for this document."
        )
      ),
      paragraph(
        FormatSet.empty,
        textBox(),
        run(
          "Above stands a text box, at the right margin as well; the Insert tab adds more. This " +
            "section begins on a new page and has line numbers at the left margin that start at 1 again " +
            "on every page: headings count, tables and text boxes do not, as in Word. " +
            "Uncharacteristically, incomprehensibilities and compartmentalization are more words that " +
            "are divided at the end of a line."
        )
      ),
      paragraph(
        FormatSet.empty,
        run(
          "A click on a picture shows its frame with eight handles: the corners change its size and keep " +
            "its proportions, freely with Shift; the round handle above turns it, in steps of 15 degrees " +
            "with Shift. “Crop” in the context menu shows the whole picture behind the part you see. This " +
            "one is turned and cropped: "
        ),
        turnedPicture(),
        run(" You can drag the picture at the right margin over the page with the mouse.")
      ),
      text(
        "A table under the pointer shows its handles: the one at the top left moves and selects it, the " +
          "one at the bottom right changes its size, the edge of a row its height, and the “+” at the side " +
          "inserts a row or a column. Without a mouse the keys do it: Shift+arrow for the size, Alt+arrow " +
          "to turn, Shift+F10 for the context menu."
      ),
      text(
        "This section has taken its header and footer from the first one, as “Link to Previous” does in " +
          "Word."
      )
    )

    nodes += RootNode(root, blocks)
    val bare = DefaultTemplate.headOf(head)
    nodes += bare.copy(children = bare.children ++ Vector(first.id, comments))
    // The template's style sheet says the document's language: English is its default.
    nodes ++= DefaultTemplate.nodes
    Document.build(schema, root, nodes.result(), Some(head))
