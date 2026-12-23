package ember.editor.languages

import com.anjunar.scalaee.ui.i18n.RuntimeMessage
import ember.editor.actions.ActionText
import ember.editor.control.EditorTranslations

/** Ember's words in German. The labels are in the modules themselves, beside the English ones. */
object German extends EditorLanguage:

  val tag: String = "de"

  def labels: Map[String, String] = Map.empty

  override def text: ActionText = ActionText.German

  /** Those of the control itself, which is in German without this module. */
  lazy val messages: Vector[(RuntimeMessage, String)] = EditorTranslations.german
