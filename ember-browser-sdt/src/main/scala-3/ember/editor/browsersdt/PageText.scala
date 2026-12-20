package ember.editor.browsersdt

/** The words of a page's regions in an editor, in English and German. An application's own entries
  * win (`ActionText.orElse`).
  */
object PageText:

  private val entries: Vector[(String, String, String)] = Vector(
    ("regions", "Content", "Inhalte"),
    ("region", "This content", "Dieser Inhalt"),
    ("region-insert", "New content", "Neuer Inhalt"),
    ("region-place", "Place content", "Inhalt platzieren"),
    ("region-up", "Move up", "Nach oben"),
    ("region-down", "Move down", "Nach unten"),
    ("region-split", "Split", "Teilen"),
    ("region-join", "Join with next", "Mit dem nächsten verbinden"),
    ("region-release", "Back to other content", "Zu den übrigen Inhalten"),
    ("region-hide", "Hide on this device", "Auf diesem Gerät ausblenden"),
    ("region-delete", "Delete everywhere…", "Überall löschen…"),
    ("region-rest", "Other content", "Übrige Inhalte"),
    ("region-blank", "Empty content", "Leerer Inhalt"),
    ("region-state-placed", "placed", "platziert"),
    ("region-state-hidden", "hidden", "ausgeblendet"),
    ("region-none", "There is no content at the caret.", "An der Schreibmarke steht kein Inhalt."),
    ("region-not-here", "That cannot be done here.", "Das geht an dieser Stelle nicht."),
    (
      "region-delete-title",
      "Delete this content?",
      "Diesen Inhalt löschen?"
    ),
    (
      "region-delete-question",
      "“%s” will be gone on every device and in every language.",
      "„%s“ ist dann auf allen Geräten und in allen Sprachen weg."
    ),
    ("region-delete-yes", "Delete", "Löschen"),
    ("region-delete-no", "Cancel", "Abbrechen"),
    (
      "region-returned",
      "“%s” is in the other content now. Delete it on every device and in every language?",
      "„%s“ steht jetzt bei den übrigen Inhalten. Auf allen Geräten und in allen Sprachen löschen?"
    ),
    ("region-returned-keep", "Keep", "Behalten"),
    ("region-returned-delete", "Delete", "Löschen"),
    // Shorter in the inspector's narrow pane.
    ("inspector.region-join", "Join with next", "Mit nächstem verbinden"),
    ("inspector.region-release", "To other content", "Zu den übrigen"),
    ("inspector.region-hide", "Hide here", "Hier ausblenden"),
    ("inspector.region-delete", "Delete everywhere", "Überall löschen"),
    // The ribbon's help lines, by the form of their key.
    (
      "tip.region-insert",
      "Begin a piece of content of its own, which each device can put elsewhere.",
      "Einen eigenen Inhalt beginnen, den jedes Gerät an eine andere Stelle setzen kann."
    ),
    (
      "tip.region-place",
      "Put a piece of the page's content here on this device.",
      "Einen Inhalt der Seite auf diesem Gerät hierhin setzen."
    ),
    (
      "tip.region-up",
      "Put this content in front of what stands above it, on this device.",
      "Diesen Inhalt auf diesem Gerät vor das setzen, was über ihm steht."
    ),
    (
      "tip.region-down",
      "Put this content behind what stands below it, on this device.",
      "Diesen Inhalt auf diesem Gerät hinter das setzen, was unter ihm steht."
    ),
    (
      "tip.region-split",
      "Make the content behind the caret one of its own.",
      "Aus dem Inhalt hinter der Schreibmarke einen eigenen machen."
    ),
    (
      "tip.region-join",
      "Join this content and the one below it, on every device and in every language.",
      "Diesen Inhalt und den darunter verbinden, auf allen Geräten und in allen Sprachen."
    ),
    (
      "tip.region-release",
      "Take the content out of this device's layout: it is shown with the other content.",
      "Den Inhalt aus dem Layout dieses Geräts nehmen: Er steht dann bei den übrigen Inhalten."
    ),
    (
      "tip.region-hide",
      "Leave the content out on this device.",
      "Den Inhalt auf diesem Gerät nicht zeigen."
    ),
    (
      "tip.region-delete",
      "Delete the content on every device and in every language.",
      "Den Inhalt auf allen Geräten und in allen Sprachen löschen."
    )
  )

  def forLanguage(language: String): Map[String, String] =
    val german = language.toLowerCase.startsWith("de")
    entries.map((key, en, de) => key -> (if german then de else en)).toMap
