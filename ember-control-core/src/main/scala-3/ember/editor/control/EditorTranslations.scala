package ember.editor.control

import com.anjunar.scalaee.ui.i18n.{I18nLocale, MessageCatalog, RuntimeMessage}

/** The words of [[EditorMessages]] in German, for an application whose catalogue has none of its
  * own. Further languages are in `ember-languages`.
  */
object EditorTranslations {

  val german: Vector[(RuntimeMessage, String)] = {
    import EditorMessages.*
    Vector(
      history             -> "Verlauf",
      undo                -> "Rückgängig",
      redo                -> "Wiederholen",
      text                -> "Text",
      bold                -> "Fett",
      italic              -> "Kursiv",
      inlineCode          -> "Code im Text",
      paragraph           -> "Absatz",
      heading1            -> "Überschrift 1",
      heading2            -> "Überschrift 2",
      heading3            -> "Überschrift 3",
      quote               -> "Zitat",
      unquote             -> "Zitat aufheben",
      lists               -> "Listen",
      bulletList          -> "Aufzählung",
      orderedList         -> "Nummerierte Liste",
      indent              -> "Einzug vergrößern",
      outdent             -> "Einzug verkleinern",
      insert              -> "Einfügen",
      link                -> "Link",
      editImage           -> "Bild bearbeiten",
      codeBlock           -> "Codeblock",
      insertTable         -> "Tabelle einfügen",
      uploadImage         -> "Bild hochladen",
      rule                -> "Horizontale Linie",
      table               -> "Tabelle",
      rowAbove            -> "Zeile darüber einfügen",
      rowBelow            -> "Zeile darunter einfügen",
      columnBefore        -> "Spalte davor einfügen",
      columnAfter         -> "Spalte danach einfügen",
      deleteRow           -> "Zeile löschen",
      deleteColumn        -> "Spalte löschen",
      deleteTable         -> "Tabelle löschen",
      editText            -> "Text bearbeiten",
      editLink            -> "Link bearbeiten",
      address             -> "Adresse",
      title               -> "Titel",
      removeLink          -> "Link entfernen",
      insertImage         -> "Bild einfügen",
      imageAddress        -> "Adresse des Bildes",
      alternativeText     -> "Alternativtext",
      imageWidth          -> "Breite in Pixeln (leer für die Originalgröße)",
      invalidWidth        -> "Geben Sie eine Bildbreite zwischen 1 und 100000 ein.",
      invalidImageAddress -> "Die Adresse des Bildes ist nicht erlaubt.",
      invalidLinkAddress -> "Diese Adresse ist nicht erlaubt. Möglich ist eine wie https://example.org oder /seite.",
      selectLinkText   -> "Wählen Sie zuerst den Text für den Link aus.",
      missingUploader  -> "Es ist kein Hochladen von Bildern eingerichtet.",
      closeDialog      -> "Schließen Sie zuerst den offenen Dialog.",
      noLongerEditable -> "Der Editor lässt sich nicht mehr bearbeiten.",
      apply            -> "Übernehmen",
      cancel           -> "Abbrechen",
      edit             -> "Bearbeiten",
      readonly         -> "Schreibgeschützt",
      visual           -> "Visuell",
      markdown         -> "Markdown",
      view             -> "Ansicht des Editors",
      toolbar          -> "Symbolleiste des Editors",
      formatting       -> "Formatierung",
      moreTools        -> "Weitere Werkzeuge",
      closeTools       -> "Werkzeuge schließen",
      invalidImages -> "Bilder brauchen eine interne URL und auf Wunsch eine positive Breite in Pixeln.",
      unavailable -> "Der visuelle Editor ist nicht verfügbar.",
      unsupportedMarkdown -> "HTML und weitere Textauszeichnungen werden im Markdown-Quelltext bearbeitet.",
      unsupportedImageWidth -> "Die Bildbreite liegt außerhalb des erlaubten Bereichs.",
      invalidImageReference -> "Adresse oder Breite des Bildes ist ungültig.",
      imageRefused("")      -> "Das Bild „{name}“ konnte nicht gespeichert werden.",
      uploading(0)          -> "Bilder werden hochgeladen: {count}…",
      markdownFallback("")  -> "Markdown-Ansicht: {reason}"
    )
  }

  val catalog: MessageCatalog = MessageCatalog.translations(I18nLocale.De -> german)
}
