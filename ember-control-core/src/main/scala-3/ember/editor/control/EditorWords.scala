package ember.editor.control

import com.anjunar.scalaee.ui.i18n.*

/** The words of an editor whose program does not know the page's catalogue: the ones the program
  * has itself ([[EditorTranslations]]), and what the page's catalogue says instead.
  */
private[editor] object EditorWords {

  private val keys: Vector[MessageKey] = EditorTranslations.german.map(_._1.key)

  private def translation(catalog: MessageCatalog, key: MessageKey, locale: I18nLocale) =
    catalog
      .entryFor(key)
      .flatMap(entry => LocaleFallback(locale).chain.flatMap(entry.value.at).headOption)
      .map(_.value)

  /** What the page has for `locale` and the program has not, a line each: `own` are the words of
    * this one editor, which win over those of the page's catalogue.
    */
  def write(
      page: I18nResolver,
      locale: I18nLocale,
      own: Seq[(RuntimeMessage, String)] = Seq.empty
  ): String = {
    val said = own.map((message, text) => message.key.source -> text).toMap
    keys
      .flatMap { key =>
        said
          .get(key.source)
          .orElse(translation(page.catalog, key, locale))
          .filterNot(translation(EditorTranslations.catalog, key, locale).contains)
          .map(text => s"${key.source}\t${text.replaceAll("\\s+", " ")}")
      }
      .mkString("\n")
  }

  /** The program's catalogue with those of the page's. */
  def read(from: String, locale: I18nLocale): I18nResolver = {
    val said = from
      .split('\n')
      .iterator
      .map(_.split("\t", 2))
      .collect { case Array(source, text) =>
        source -> text
      }
      .toMap
    val own = keys.flatMap(key =>
      said.get(key.source).map(text => I18n.entry(key).translations(locale -> text))
    )
    new I18nResolver(EditorTranslations.catalog ++ MessageCatalog(own*))
  }
}
