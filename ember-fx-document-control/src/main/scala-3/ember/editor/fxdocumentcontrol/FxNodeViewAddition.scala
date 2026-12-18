package ember.editor.fxdocumentcontrol

import ember.editor.actions.EditorAddition
import ember.editor.fx.FxViewSupport

/** An editor addition that shows nodes, such as the parts of add-ins (`ember-fx-addin`). Its views
  * count before the editor's own, in pages, in the continuous view, in headers and in notes.
  *
  * A profile may bring nodes of an application's own (`ProfileAddition`). Their HTML is part of the
  * profile; their JavaFX views are not, since a profile knows no platform. An [[FxDocumentEditor]]
  * gets them here.
  */
trait FxNodeViewAddition extends EditorAddition:

  def views: FxViewSupport
