package ember.editor.webactions

import ember.editor.actions.ActionText

/** The words of the Layout tab's bands, grids and looks, in English and German. An application's
  * own entries win (`ActionText.orElse`).
  */
object WebText:

  private val entries: Vector[(String, String, String)] = Vector(
    ("web-layout", "Layout", "Layout"),
    ("bands", "Bands", "Bänder"),
    ("band-insert", "New band", "Neues Band"),
    ("band-up", "Move up", "Nach oben"),
    ("band-down", "Move down", "Nach unten"),
    ("band-delete", "Delete band", "Band löschen"),
    ("band-setup", "Band…", "Band…"),
    ("band-title", "Band", "Band"),
    ("band-style", "Style", "Stil"),
    ("band-style-none", "None", "Keiner"),
    ("band-role", "Part of the page", "Teil der Seite"),
    ("band-role-none", "None in particular", "Kein besonderer"),
    ("band-role-header", "Head", "Kopf"),
    ("band-role-navigation", "Navigation", "Navigation"),
    ("band-role-main", "Main content", "Hauptinhalt"),
    ("band-role-footer", "Foot", "Fuß"),
    ("band-anchor", "Name for links (#name)", "Name für Links (#name)"),
    (
      "band-not-an-anchor",
      "“%s” is no name for links: letters from a to z, digits, hyphens and underscores, beginning with a letter.",
      "„%s“ ist kein Name für Links: Buchstaben von a bis z, Ziffern, Binde- und Unterstriche, am Anfang ein Buchstabe."
    ),
    ("band-content", "Width of the content", "Breite des Inhalts"),
    ("band-content-site", "As the website says", "Wie die Website"),
    ("band-content-full", "The whole window", "Ganzes Fenster"),
    ("band-content-own", "A width of its own", "Eigene Breite"),
    ("band-own-width", "Own width", "Eigene Breite"),
    ("band-height", "Least height", "Mindesthöhe"),
    ("band-align", "Content stands", "Inhalt steht"),
    ("band-align-top", "At the top", "Oben"),
    ("band-align-center", "In the middle", "In der Mitte"),
    ("band-align-bottom", "At the bottom", "Unten"),
    ("band-sticky", "Stays in view", "Bleibt sichtbar"),
    ("band-sticky-none", "No", "Nein"),
    ("band-sticky-top", "At the top", "Oben"),
    ("band-sticky-bottom", "At the bottom", "Unten"),
    ("band-space", "Space inside", "Innenabstand"),
    ("band-space-top", "Above", "Oben"),
    ("band-space-bottom", "Below", "Unten"),
    ("band-space-start", "Left", "Links"),
    ("band-space-end", "Right", "Rechts"),
    ("band-behind", "Background", "Hintergrund"),
    ("band-fill", "Colour", "Farbe"),
    ("band-fill-to", "Runs into", "Läuft über in"),
    ("band-angle", "Direction", "Richtung"),
    ("band-angle-180", "Downwards", "Nach unten"),
    ("band-angle-90", "To the right", "Nach rechts"),
    ("band-angle-0", "Upwards", "Nach oben"),
    ("band-angle-270", "To the left", "Nach links"),
    ("band-angle-135", "Down to the right", "Nach rechts unten"),
    ("band-angle-45", "Up to the right", "Nach rechts oben"),
    ("band-picture", "Picture (address)", "Bild (Adresse)"),
    ("band-focus", "Part of the picture to keep", "Wichtiger Teil des Bildes"),
    ("band-focus-center", "The middle", "Die Mitte"),
    ("band-focus-top", "The top", "Oben"),
    ("band-focus-bottom", "The bottom", "Unten"),
    ("band-focus-start", "The left", "Links"),
    ("band-focus-end", "The right", "Rechts"),
    ("band-dimmed", "Darkened", "Abgedunkelt"),
    ("band-area", "The picture stands", "Das Bild steht"),
    ("band-area-whole", "Behind the whole band", "Hinter dem ganzen Band"),
    ("band-area-end", "On the right", "Rechts"),
    ("band-area-start", "On the left", "Links"),
    ("band-area-above", "Above the content", "Über dem Inhalt"),
    ("band-area-size", "Its width (%) or height", "Seine Breite (%) oder Höhe"),
    (
      "band-area-wrong",
      "A picture at a side takes 10 to 90 % of the band.",
      "Ein Bild an der Seite nimmt 10 bis 90 % des Bands ein."
    ),
    ("band-fade", "Fades out", "Läuft aus"),
    ("band-fade-none", "Nowhere", "Nirgends"),
    ("band-fade-start", "To the left", "Nach links"),
    ("band-fade-end", "To the right", "Nach rechts"),
    ("band-fade-top", "Upwards", "Nach oben"),
    ("band-fade-bottom", "Downwards", "Nach unten"),
    ("band-fade-reach", "Over", "Über"),
    ("band-description", "What the picture shows", "Was das Bild zeigt"),
    (
      "band-needs-fill",
      "A gradient needs a first colour.",
      "Ein Verlauf braucht eine erste Farbe."
    ),
    ("grid", "Grid", "Raster"),
    ("grid-insert", "Insert grid", "Raster einfügen"),
    ("grid-setup", "Grid…", "Raster…"),
    ("grid-title", "Grid", "Raster"),
    ("grid-on", "Show the table as a grid", "Tabelle als Raster zeigen"),
    ("grid-columns", "Shares of the columns", "Anteile der Spalten"),
    ("grid-column-gap", "Between columns", "Zwischen Spalten"),
    ("grid-row-gap", "Between rows", "Zwischen Zeilen"),
    ("grid-cell", "The selected cells", "Die ausgewählten Zellen"),
    ("cell-fill", "Colour", "Farbe"),
    ("cell-space", "Space inside", "Innenabstand"),
    (
      "grid-shares-wrong",
      "The columns need %s numbers, such as 1 : 2 : 1.",
      "Die Spalten brauchen %s Zahlen, zum Beispiel 1 : 2 : 1."
    ),
    ("web-looks", "Look", "Aussehen"),
    ("looks-setup", "Look…", "Aussehen…"),
    ("looks-title", "Look", "Aussehen"),
    ("looks-corners", "Rounded corners", "Abgerundete Ecken"),
    ("looks-shadow", "Shadow", "Schatten"),
    ("looks-shadow-low", "Light", "Leicht"),
    ("looks-shadow-medium", "Medium", "Mittel"),
    ("looks-shadow-high", "Strong", "Stark"),
    ("looks-width", "No wider than", "Höchstens so breit"),
    ("looks-sheet", "Sheet behind it", "Fläche dahinter"),
    ("looks-sheet-none", "None", "Keine"),
    ("looks-sheet-end-below", "Down to the right", "Nach rechts unten"),
    ("looks-sheet-start-below", "Down to the left", "Nach links unten"),
    ("looks-sheet-end-above", "Up to the right", "Nach rechts oben"),
    ("looks-sheet-start-above", "Up to the left", "Nach links oben"),
    ("looks-sheet-color", "Colour of the sheet", "Farbe der Fläche"),
    ("looks-colour-usual", "The usual one", "Die übliche"),
    ("looks-picture", "Picture", "Bild"),
    ("looks-cut", "Cut to (width : height)", "Zugeschnitten auf (Breite : Höhe)"),
    ("looks-cut-focus", "Part of the picture to keep", "Wichtiger Teil des Bildes"),
    (
      "looks-cut-wrong",
      "The shape of a picture is two numbers, such as 16 : 9.",
      "Die Form eines Bilds sind zwei Zahlen, zum Beispiel 16 : 9."
    ),
    ("looks-words", "Words", "Schrift"),
    ("looks-weight", "How bold", "Schriftstärke"),
    ("looks-weight-none", "As its style says", "Wie die Vorlage"),
    ("looks-weight-300", "Light", "Leicht"),
    ("looks-weight-400", "Normal", "Normal"),
    ("looks-weight-500", "Medium", "Mittel"),
    ("looks-weight-600", "Semi-bold", "Halbfett"),
    ("looks-weight-700", "Bold", "Fett"),
    ("looks-ornament", "Short line", "Schmucklinie"),
    ("looks-ornament-none", "None", "Keine"),
    ("looks-ornament-above", "Above", "Darüber"),
    ("looks-ornament-below", "Below", "Darunter"),
    ("looks-ornament-before", "Before the words", "Vor den Wörtern"),
    ("looks-ornament-color", "Colour of the line", "Farbe der Linie"),
    ("looks-links", "Links", "Links"),
    ("looks-button", "Links as buttons", "Links als Knöpfe"),
    ("looks-button-fill", "Colour of the button", "Farbe des Knopfs"),
    ("looks-button-outline", "Outline only", "Nur Umriss"),
    ("looks-button-text", "Colour of its text", "Farbe des Texts"),
    ("looks-button-plain", "One that can be read", "Gut lesbar"),
    ("looks-button-whole", "As wide as there is room", "So breit wie der Platz"),
    ("looks-plain", "Links look as the text", "Links sehen aus wie der Text"),
    ("looks-heading", "Heading", "Überschrift"),
    ("looks-fold", "Opens and closes", "Auf- und zuklappen"),
    ("looks-fold-no", "No", "Nein"),
    ("looks-fold-closed", "Closed at first", "Anfangs zu"),
    ("looks-fold-open", "Open at first", "Anfangs offen"),
    ("web-none", "None", "Keine"),
    ("web-not-a-share", "%s: a whole number from 0 to 100", "%s: eine ganze Zahl von 0 bis 100"),
    ("web-not-an-address", "This address cannot be used: %s", "Diese Adresse geht nicht: %s"),
    ("web-not-here", "That cannot be done here.", "Das geht an dieser Stelle nicht."),
    // Shorter in the inspector's narrow pane.
    ("inspector.band-delete", "Delete band", "Band löschen"),
    ("inspector.band-anchor", "Name for links", "Name für Links"),
    ("inspector.band-focus", "Keep in view", "Wichtiger Teil"),
    ("inspector.band-picture", "Picture", "Bild"),
    ("inspector.band-description", "It shows", "Das Bild zeigt"),
    ("inspector.looks-cut", "Cut to", "Zuschnitt"),
    ("inspector.looks-cut-focus", "Keep in view", "Wichtiger Teil"),
    ("inspector.looks-corners", "Corners", "Ecken"),
    // The ribbon's help lines, by the form of their key.
    (
      "tip.band-insert",
      "A band across the page after this one, with a background and spaces of its own.",
      "Ein Band über die ganze Seite nach diesem, mit eigenem Hintergrund und eigenen Abständen."
    ),
    (
      "tip.band-setup",
      "Background, width, height and spaces of the band at the caret.",
      "Hintergrund, Breite, Höhe und Abstände des Bands an der Schreibmarke."
    ),
    (
      "tip.band-delete",
      "Delete the band with everything in it.",
      "Das Band mit allem darin löschen."
    ),
    (
      "tip.grid-insert",
      "Columns beside each other, as many and as wide as you like.",
      "Spalten nebeneinander, so viele und so breit wie gewünscht."
    ),
    (
      "tip.grid-setup",
      "The shares of the columns, the gaps between them and how the cells look.",
      "Die Anteile der Spalten, ihre Abstände und das Aussehen der Zellen."
    ),
    (
      "tip.looks-setup",
      "Corners, shadow, width and lines of the selected paragraphs, how a picture is cut, links as buttons.",
      "Ecken, Schatten, Breite und Linien der ausgewählten Absätze, der Zuschnitt eines Bilds, Links als Knöpfe."
    )
  )

  /** The words of a language: German for `de`, English for every other. */
  def forLanguage(language: String): Map[String, String] =
    val german = language.toLowerCase.startsWith("de")
    entries.map((key, english, deutsch) => key -> (if german then deutsch else english)).toMap

  /** An editor's words with these under them. */
  def over(text: ActionText): ActionText = text.orElse(forLanguage(text.language))
