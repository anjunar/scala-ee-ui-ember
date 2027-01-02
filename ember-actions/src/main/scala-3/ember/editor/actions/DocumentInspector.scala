package ember.editor.actions

import ember.editor.core.*
import ember.editor.format.StyleId
import ember.editor.image.ImageNode
import ember.editor.link.Links
import ember.editor.table.{CellContext, Tables}
import ember.editor.toolbar.{ToolbarGallery, ToolbarItem}

/** The sections every document's inspector has: the selected picture, the table the selection is
  * in, the link, the text and the paragraphs. They are over the items of the Word profile's ribbon
  * ([[DocumentRibbon]]); what an editor does not have, such as the wrapping of a picture without
  * the page module, is left out.
  */
object DocumentInspector:

  import InspectorLine.*

  val word: InspectorAddition = new InspectorAddition:

    override def inspectorItems(parts: EditorParts): Vector[ToolbarItem] =
      parts.actions.ribbonItems(parts.links, parts.media) ++ new ShellActions(parts).items

    override def inspectorTexts(language: String): Map[String, String] =
      InspectorText.forLanguage(language)

    def inspector(parts: EditorParts): InspectorFragment =
      val found = new Found(parts)
      new InspectorFragment(
        pictures(parts.text, found) ++ tables(parts.text, found) ++ words(parts.text, found),
        Vector(
          new InspectorSubject(InspectorOrder.Thing, "image", () => found.pictureName),
          new InspectorSubject(
            InspectorOrder.Table,
            "table",
            () => found.tableName,
            Set(LevelKind.Cell, LevelKind.Table)
          ),
          new InspectorSubject(InspectorOrder.Text, "text_fields", () => found.textName),
          new InspectorSubject(
            InspectorOrder.Paragraph,
            "format_paragraph",
            () => found.paragraphName
          )
        )
      )

  private def pictures(text: ActionText, found: Found): Vector[InspectorSection] = Vector(
    InspectorSection("picture", text("ribbon-tab-picture"), InspectorOrder.Thing)(
      fields("alt-text", "picture-alt"),
      buttons(
        "replace-picture",
        "image-crop",
        "image-rotate-left",
        "image-rotate-right",
        "image-reset-size"
      )
    ),
    InspectorSection("picture-size", text("ribbon-group-picture-size"), InspectorOrder.Thing)(
      value("picture-width"),
      value("picture-height")
    ),
    InspectorSection("picture-place", text("inspector-place"), InspectorOrder.Thing)(
      value("wrap-text"),
      value("position")
    )
  ).map(_.showing(found.picture.isDefined))

  private def tables(text: ActionText, found: Found): Vector[InspectorSection] = Vector(
    InspectorSection("table-grid", text("ribbon-group-rows-columns"), InspectorOrder.Table)(
      buttons(
        InspectorButton("insert-row-above"),
        InspectorButton("insert-row-below"),
        InspectorButton("insert-column-left"),
        InspectorButton("insert-column-right"),
        InspectorButton("delete-row").withIcon("delete").removing,
        InspectorButton("delete-column").withIcon("delete").removing
      )
    ).at(LevelKind.Cell, LevelKind.GridCell),
    InspectorSection("table-cell", text("table-cell"), InspectorOrder.Table)(
      fields("table-properties", "cell-vertical", "cell-shading").withIcons(
        "cell-vertical",
        "top"    -> "vertical_align_top",
        "center" -> "vertical_align_center",
        "bottom" -> "vertical_align_bottom"
      ),
      buttons(
        InspectorButton("merge-cells"),
        InspectorButton("split-cell").withIcon("split_scene")
      )
    ).at(LevelKind.Cell),
    InspectorSection("table-row-column", text("inspector-row-column"), InspectorOrder.Table)(
      fields("table-properties", "row-height", "row-rule", "column-width", "row-break")
    ).at(LevelKind.Cell),
    InspectorSection("table", text("table"), InspectorOrder.Table)(
      value("table-style"),
      fields("table-properties", "table-width", "table-place", "table-indent").withIcons(
        "table-place",
        "start"  -> "align_horizontal_left",
        "center" -> "align_horizontal_center",
        "end"    -> "align_horizontal_right"
      ),
      value("header-row"),
      buttons(InspectorButton("delete-table").withIcon("delete").removing)
    ).at(LevelKind.Table)
  ).map(_.showing(found.cell.isDefined))

  private def words(text: ActionText, found: Found): Vector[InspectorSection] = Vector(
    InspectorSection("link", text("link"), InspectorOrder.Text)(
      fields("link", "link-address", "link-title"),
      buttons(InspectorButton("remove-link").removing)
    ).showing(found.inLink),
    InspectorSection("text", text("ribbon-group-text"), InspectorOrder.Text)(
      value("font-family"),
      value("font-size"),
      toggles(
        text("inspector-marks"),
        "bold",
        "italic",
        "underline",
        "strike",
        "superscript",
        "subscript"
      ),
      value("text-color"),
      value("highlight"),
      buttons("clear-formatting", "font-dialog")
    ).showing(found.inText),
    InspectorSection("paragraph", text("paragraph"), InspectorOrder.Paragraph)(
      value("style"),
      value("alignment"),
      toggles(text("inspector-lists"), "bullets", "numbering"),
      value("line-spacing"),
      value("paragraph-space-before"),
      value("paragraph-space-after"),
      value("paragraph-indent-start"),
      value("paragraph-indent-end"),
      buttons("paragraph-dialog")
    ).showing(found.inText)
  )

  /** What the selection is about. */
  private final class Found(parts: EditorParts):

    private val text = parts.text

    private def session: EditorSession = parts.session

    private lazy val styles: Option[ToolbarGallery[StyleId]] =
      parts.actions.groups
        .flatMap(_.items)
        .collectFirst { case gallery: ToolbarGallery[?] if gallery.id == "style" => gallery }
        .map(_.asInstanceOf[ToolbarGallery[StyleId]])

    /** A picture selected as a whole. */
    def picture: Option[ImageNode] = session.selection match
      case Some(nodes: NodeSelection) if nodes.nodes.size == 1 =>
        nodes.nodes.headOption.flatMap(session.document.node).collect { case image: ImageNode =>
          image
        }
      case _ => None

    def cell: Option[CellContext] = Tables.contextAt(session.document, session.selection)

    def inText: Boolean = session.selection.exists {
      case _: NodeSelection => false
      case _                => true
    }

    def inLink: Boolean = session.selection
      .collect { case range: RangeSelection => range.focus }
      .flatMap(Links.linkAt(session.document, _))
      .isDefined

    def pictureName: Option[String] = picture.map(_ => text("ribbon-tab-picture"))

    def tableName: Option[String] =
      Tables.coveredAt(session.document, session.selection).map { (_, rows, columns) =>
        def counted(one: String, some: String, covered: Range) =
          if covered.size <= 1 then text(one, (covered.start + 1).toString)
          else text(some, s"${covered.start + 1}–${covered.last + 1}")
        Vector(
          text("table"),
          counted("inspector-row", "inspector-rows", rows),
          counted("inspector-column", "inspector-columns", columns)
        ).mkString(", ")
      }

    def textName: Option[String] = session.selection.collect {
      case range: RangeSelection if !range.isCollapsed => text("inspector-selected-text")
    }

    def paragraphName: Option[String] =
      Option.when(inText)(styles).flatten.map { gallery =>
        gallery.state().current.flatMap(style => gallery.entries().find(_.value == style)) match
          case Some(entry) => RibbonText.named(text)("style", entry.label)
          case None        => text("paragraph")
      }
