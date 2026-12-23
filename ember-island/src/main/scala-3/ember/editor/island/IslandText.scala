package ember.editor.island

import ember.editor.actions.ActionText

/** What the page's editor says beside the words of the editor it is made of. */
private[island] object IslandText:

  private val english = Map(
    "page-fields"      -> "Record",
    "page-field"       -> "Field",
    "tip.page-field"   -> "Puts into the text what every record has, such as its title.",
    "page-field-none"  -> "This page has no such field.",
    "window-apply"     -> "Apply",
    "window-cancel"    -> "Cancel",
    "document-refused" -> "This document cannot be shown.",
    "region-gone"      -> "The page has no such part any more.",
    "not-here"         -> "This cannot be done here."
  )

  private val german = Map(
    "page-fields"      -> "Datensatz",
    "page-field"       -> "Feld",
    "tip.page-field"   -> "Setzt in den Text, was jeder Datensatz hat, etwa seinen Titel.",
    "page-field-none"  -> "Diese Seite hat kein solches Feld.",
    "window-apply"     -> "Übernehmen",
    "window-cancel"    -> "Abbrechen",
    "document-refused" -> "Dieses Dokument kann nicht angezeigt werden.",
    "region-gone"      -> "Diesen Teil hat die Seite nicht mehr.",
    "not-here"         -> "Das geht an dieser Stelle nicht."
  )

  def entries(language: String): Map[String, String] =
    if language.toLowerCase.startsWith("de") then german else english

  def forLanguage(language: String): ActionText = new ActionText(entries(language), language)
