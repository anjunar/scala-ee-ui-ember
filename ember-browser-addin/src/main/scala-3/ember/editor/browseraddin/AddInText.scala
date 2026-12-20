package ember.editor.browseraddin

/** The words of the add-ins' items in an editor, in English and German. An application's own
  * entries win (`ActionText.orElse`).
  */
object AddInText:

  private val entries: Vector[(String, String, String)] = Vector(
    ("addins", "Add-ins", "Add-ins"),
    ("part-insert", "Add-ins", "Add-ins"),
    ("part-settings", "Settings…", "Einstellungen…"),
    ("part-delete", "Delete", "Löschen"),
    ("part-tab", "Add-in", "Add-in"),
    ("part-group", "Add-in", "Add-in"),
    // The inspector: what is selected, and its sections.
    ("part-subject", "Add-in “%s”", "Add-in „%s“"),
    ("part-content", "Content", "Inhalt"),
    ("part-actions", "Actions", "Aktionen"),
    ("pane-group", "Panes", "Bereiche"),
    ("pane-close", "Close pane", "Bereich schließen"),
    ("no-part", "No add-in is selected.", "Es ist kein Add-in ausgewählt."),
    ("no-settings", "This add-in has no settings.", "Dieses Add-in hat keine Einstellungen."),
    (
      "no-place",
      "The add-in cannot stand here.",
      "Hier kann das Add-in nicht stehen."
    ),
    ("part-frame", "Selected add-in", "Ausgewähltes Add-in"),
    (
      "part-keys",
      "Enter opens the settings, Delete removes it.",
      "Die Eingabetaste öffnet die Einstellungen, Entf löscht es."
    ),
    ("apply", "OK", "OK"),
    ("cancel", "Cancel", "Abbrechen"),
    ("not-available", "Not available now.", "Gerade nicht verfügbar."),
    // The ribbon's help lines and tips, by the form of their key.
    (
      "tip.part-insert",
      "Insert a list, a form or another part of this website.",
      "Eine Liste, ein Formular oder einen anderen Baustein dieser Website einfügen."
    ),
    (
      "tip.part-settings",
      "Choose what the selected add-in shows.",
      "Festlegen, was das ausgewählte Add-in zeigt."
    ),
    (
      "tip.part-delete",
      "Remove the selected add-in from the page.",
      "Das ausgewählte Add-in von der Seite entfernen."
    )
  )

  def forLanguage(language: String): Map[String, String] =
    val german = language.toLowerCase.startsWith("de")
    entries.map((key, en, de) => key -> (if german then de else en)).toMap
