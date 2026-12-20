package ember.editor.actions

/** The words of the inspector, in English and German. They go under an editor's [[ActionText]],
  * whose own entries win. `inspector.<id>` is what the inspector calls an item or a dialog's field
  * where its own label is too long for a narrow pane, or says less there than it does in a ribbon's
  * group.
  */
object InspectorText:

  private val entries: Vector[(String, String, String)] = Vector(
    ("inspector", "Inspector", "Inspector"),
    ("inspector-close", "Close inspector", "Inspector schließen"),
    ("inspector-size", "Larger or smaller", "Größer oder kleiner"),
    (
      "inspector-nothing",
      "There is nothing to set for this selection.",
      "Für diese Auswahl gibt es nichts einzustellen."
    ),
    (
      "inspector-note",
      "Changes show at once. Undo takes them back.",
      "Änderungen sind sofort zu sehen. Rückgängig nimmt sie zurück."
    ),
    ("inspector-selected-text", "Selected text", "Ausgewählter Text"),
    ("inspector-selected-paragraphs", "Selected paragraphs", "Ausgewählte Absätze"),
    ("inspector-row", "row %s", "Zeile %s"),
    ("inspector-rows", "rows %s", "Zeilen %s"),
    ("inspector-column", "column %s", "Spalte %s"),
    ("inspector-columns", "columns %s", "Spalten %s"),
    ("inspector-row-column", "Row and column", "Zeile und Spalte"),
    ("inspector-more-colours", "More colours", "Weitere Farben"),
    ("inspector-own-colour", "Own colour", "Eigene Farbe"),
    ("inspector-marks", "Style", "Stil"),
    ("inspector-lists", "List", "Liste"),
    ("inspector-place", "Arrangement", "Anordnung"),
    ("inspector.insert-row-above", "Row above", "Zeile darüber"),
    ("inspector.insert-row-below", "Row below", "Zeile darunter"),
    ("inspector.insert-column-left", "Column left", "Spalte links"),
    ("inspector.insert-column-right", "Column right", "Spalte rechts"),
    ("inspector.delete-row", "Delete row", "Zeile löschen"),
    ("inspector.delete-column", "Delete column", "Spalte löschen"),
    ("inspector.split-cell", "Split cell", "Zelle teilen"),
    ("inspector.cell-vertical", "Alignment", "Ausrichtung"),
    ("inspector.cell-shading", "Background", "Hintergrund"),
    ("inspector.row-height", "Row height", "Zeilenhöhe"),
    ("inspector.row-rule", "The height is", "Die Höhe gilt"),
    ("inspector.column-width", "Column width", "Spaltenbreite"),
    ("inspector.table-style", "Format", "Format"),
    ("inspector.table-width", "Width", "Breite"),
    ("inspector.table-indent", "Indent left", "Einzug links"),
    ("inspector.header-row", "First row is the header", "Erste Zeile ist der Kopf"),
    ("inspector.picture-alt", "Alternative text", "Alternativtext"),
    ("inspector.image-rotate-right", "Turn right", "Rechts drehen"),
    ("inspector.image-rotate-left", "Turn left", "Links drehen"),
    ("inspector.image-reset-size", "Reset", "Zurücksetzen"),
    ("inspector.paragraph-space-before", "Space before", "Abstand davor"),
    ("inspector.paragraph-space-after", "Space after", "Abstand danach"),
    ("inspector.paragraph-indent-start", "Indent left", "Einzug links"),
    ("inspector.paragraph-indent-end", "Indent right", "Einzug rechts"),
    ("inspector.text-color", "Colour", "Farbe"),
    ("inspector.highlight", "Highlight", "Hervorhebung"),
    ("inspector.clear-formatting", "Clear", "Zurücksetzen"),
    ("inspector.font-dialog", "More…", "Mehr…"),
    ("inspector.paragraph-dialog", "More…", "Mehr…"),
    ("tip.inspector", "Everything there is to set.", "Alles, was sich einstellen lässt.")
  )

  private def table(pick: ((String, String, String)) => String): Map[String, String] =
    entries.map(entry => entry._1 -> pick(entry)).toMap

  /** The words in English. */
  lazy val English: Map[String, String] = table(_._2)

  /** The words in German. */
  lazy val German: Map[String, String] = table(_._3)

  /** The words of a language: German for `de`, English for every other. */
  def forLanguage(language: String): Map[String, String] =
    if language.toLowerCase.startsWith("de") then German else English

  /** `text` with the words of its language beneath it. */
  def over(text: ActionText): ActionText = text.orElse(forLanguage(text.language))
