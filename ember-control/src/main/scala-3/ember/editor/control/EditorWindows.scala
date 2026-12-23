package ember.editor.control

import com.anjunar.scalaee.property.ReadOnlyProperty
import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.viewport.Viewport

/** Where the dialogs of the control open: in the viewport of the application around it, unless
  * there is none.
  */
private[editor] trait EditorWindows {

  /** Opens a window over `owner`, the editor.
    *
    * @param fields
    *   how many fields it has
    * @param closed
    *   what happens when the user closes it as any window; it may be called more than once
    * @return
    *   what takes the window away
    */
  def open(title: ReadOnlyProperty[String], fields: Int, closed: () => Unit)(
      body: AbstractComponent ?=> Unit
  )(using owner: AbstractComponent): () => Unit
}

private[editor] object EditorWindows {

  val ofViewport: EditorWindows = new EditorWindows {
    def open(title: ReadOnlyProperty[String], fields: Int, closed: () => Unit)(
        body: AbstractComponent ?=> Unit
    )(using owner: AbstractComponent): () => Unit = {
      val conf = new Viewport.WindowConf(
        body = body,
        widthPx = 520,
        heightPx = if (fields > 2) 460 else 360,
        onClose = Some(_ => closed())
      )
      conf.title = title
      Viewport.addWindow(conf)
      () => Viewport.closeWindow(conf)
    }
  }
}
