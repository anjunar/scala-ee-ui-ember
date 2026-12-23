package ember.editor.core

/** For how many documents [[DocumentAnswers]] keeps an answer: on a server as many as it is likely
  * to draw at the same moment. More of them are drawn as well, only not as fast.
  */
private[core] object KeptDocuments:
  val count: Int = 16
