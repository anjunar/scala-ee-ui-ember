package ember.editor.webactions

import ember.editor.actions.*

/** The sections of the inspector about a web page's layout, each at the level it is about: the
  * looks of the selected picture or paragraphs, a cell, a grid, a band. They show the fields of the
  * module's dialogs, and of the table's where a grid has them too, a detail only where there is
  * something it is a detail of.
  */
private[webactions] object WebInspector:

  import InspectorLine.*

  private type Values = Map[String, String]

  private def has(key: String)(values: Values): Boolean =
    values.get(key).exists(value => value.trim.nonEmpty && value != "none")

  private def on(key: String)(values: Values): Boolean = values.get(key).contains("true")

  def sections(word: ActionText, here: WebActions): Vector[InspectorSection] =
    Vector(
      looks("looks-picture", word, InspectorOrder.Thing).showing(here.onPicture),
      // The cell itself before its rows and columns, which every table has.
      InspectorSection("grid-cell", word("level-cell"), InspectorOrder.Table - 10)(
        vertical,
        fields("grid-setup", "cell-fill", "cell-space", "looks-corners", "looks-shadow"),
        buttons(
          InspectorButton("merge-cells"),
          InspectorButton("split-cell").withIcon("split_scene")
        )
      ).showing(here.inTable).at(LevelKind.GridCell),
      InspectorSection("cell-looks", word("web-looks"), InspectorOrder.Table)(
        fields("grid-setup", "cell-space", "looks-corners", "looks-shadow")
      ).showing(here.inTable).at(LevelKind.Cell),
      InspectorSection("grid", word("grid-title"), InspectorOrder.Table)(
        fields("grid-setup", "grid-on", "grid-columns", "grid-column-gap", "grid-row-gap")
          .only("grid-column-gap", "grid-row-gap")(on("grid-on"))
      ).showing(here.inTable).at(LevelKind.Grid, LevelKind.Table),
      InspectorSection("grid-format", word("grid-format"), InspectorOrder.Table)(
        value("table-style"),
        buttons(
          InspectorButton("delete-table")
            .withIcon("delete")
            .withLabel(word("grid-delete"))
            .removing
        )
      ).showing(here.inTable).at(LevelKind.Grid),
      // Nothing that deletes here: the rows and columns of a chosen grid are all there are.
      InspectorSection("grid-lines", word("ribbon-group-rows-columns"), InspectorOrder.Table)(
        buttons(
          "insert-row-above",
          "insert-row-below",
          "insert-column-left",
          "insert-column-right"
        )
      ).showing(here.inTable).at(LevelKind.Grid, LevelKind.Table),
      InspectorSection("grid-cells", word("grid-cells"), InspectorOrder.Table)(
        vertical,
        fields("grid-setup", "cell-fill", "cell-space", "looks-corners", "looks-shadow")
      ).showing(here.inTable).at(LevelKind.Grid, LevelKind.Table),
      looks("looks", word, InspectorOrder.Paragraph).showing(here.onText),
      InspectorSection("band", word("band-title"), InspectorOrder.Around)(
        buttons(
          InspectorButton("band-up"),
          InspectorButton("band-down"),
          InspectorButton("band-insert"),
          InspectorButton("band-delete").removing
        ),
        fields(
          "band-setup",
          "band-style",
          "band-role",
          "band-content",
          "band-own-width",
          "band-height",
          "band-align",
          "band-sticky",
          "band-anchor"
        ).only("band-own-width")(_.get("band-content").contains("own"))
      ).showing(here.inBand).at(LevelKind.Band),
      InspectorSection("band-space", word("band-space"), InspectorOrder.Around)(
        fields(
          "band-setup",
          "band-space-top",
          "band-space-bottom",
          "band-space-start",
          "band-space-end"
        )
      ).showing(here.inBand).at(LevelKind.Band),
      InspectorSection("band-behind", word("band-behind"), InspectorOrder.Around)(
        fields(
          "band-setup",
          "band-fill",
          "band-fill-to",
          "band-angle",
          "band-picture",
          "band-description",
          "band-focus",
          "band-area",
          "band-area-size",
          "band-fade",
          "band-fade-reach",
          "band-dimmed"
        )
          .only("band-fill-to")(has("band-fill"))
          .only("band-angle")(values => has("band-fill")(values) && has("band-fill-to")(values))
          .only("band-description", "band-focus", "band-area", "band-fade", "band-dimmed")(
            has("band-picture")
          )
          .only("band-area-size")(values =>
            has("band-picture")(values) && !values.get("band-area").contains("whole")
          )
          .only("band-fade-reach")(values =>
            has("band-picture")(values) && has("band-fade")(values)
          )
      ).showing(here.inBand).at(LevelKind.Band)
    )

  private def vertical: Fields = fields("table-properties", "cell-vertical").withIcons(
    "cell-vertical",
    "top"    -> "vertical_align_top",
    "center" -> "vertical_align_center",
    "bottom" -> "vertical_align_bottom"
  )

  // All the fields of the dialog, which has others for a picture than for a paragraph.
  private def looks(id: String, word: ActionText, order: Int): InspectorSection =
    InspectorSection(id, word("looks-title"), order)(
      fields("looks-setup")
        .only("looks-sheet-color")(has("looks-sheet"))
        .only("looks-cut-focus")(has("looks-cut"))
        .only("looks-ornament-color")(has("looks-ornament"))
        .only(
          "looks-button-fill",
          "looks-button-outline",
          "looks-button-text",
          "looks-button-whole"
        )(on("looks-button"))
    )
