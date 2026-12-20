package ember.editor.documentcontrol

import ember.editor.actions.EditorAddition
import ember.editor.toolbar.ToolbarItem
import org.scalajs.dom

/** An addition that brings an inspector, the pane beside the document with everything there is to
  * set about the selection. With one among its additions a [[DocumentEditor]] mounts it once its
  * command surface is there; of two the last one counts. `BrowserInspector` of
  * `ember-browser-inspector` is one.
  */
trait EditorInspectorAddition extends EditorAddition:

  /** Draws the inspector into `host.element`, which stands after the document in the editor's
    * element and is laid out by the inspector's own styles. Called once: the inspector stays over a
    * switch between pages and the continuous surface.
    */
  def inspector(host: EditorChromeHost): EditorInspector

/** The inspector of an editor, as the editor and its additions drive it. */
trait EditorInspector:

  /** Whether the user sees it. */
  def isShown: Boolean

  /** Shows it, with what is selected now.
    *
    * @param focus
    *   whether its first field gets the focus: for a command that asks for the settings of what is
    *   selected
    */
  def show(focus: Boolean): Unit

  /** Takes it away until it is shown again. */
  def hide(): Unit

  /** The items its sections run, the first of an id counts: for a menu that shows a few of them and
    * leads to the inspector for the rest.
    */
  def items: Vector[ToolbarItem]

  /** Reads the selection and the states again, after a change the session does not tell of. */
  def refresh(): Unit

  /** Takes it out of the editor. */
  def dispose(): Unit

/** An addition with a component of its own for the inspector, where fields and buttons over the
  * editor's items do not do ([[ember.editor.actions.InspectorAddition]]): the form of an add-in's
  * part.
  */
trait InspectorPanelAddition extends EditorAddition:

  /** What the addition has for the selection as it is now; asked again after each change. */
  def inspectorPanel(editor: DocumentEditor): Option[InspectorPanel]

/** A section of an inspector that an addition draws.
  *
  * @param id
  *   the section's name, by which an inspector remembers whether it is folded
  * @param key
  *   what it is about: while it stays the same, so does the component
  * @param order
  *   where it stands among the sections ([[ember.editor.actions.InspectorOrder]])
  * @param mount
  *   builds it into an element that is in the page
  */
final class InspectorPanel(
    val id: String,
    val key: String,
    val title: String,
    val order: Int,
    val mount: dom.html.Element => InspectorPanelView
)

/** The component of an [[InspectorPanel]]. */
trait InspectorPanelView:

  /** The document changed, or the selection, and the panel is still about the same. */
  def refresh(): Unit

  /** Takes over what is typed and not taken over yet. */
  def commit(): Unit

  /** Whether something is typed that is not taken over yet: undo is the field's then, and the
    * document's else.
    */
  def isTyping: Boolean

  /** Puts the focus into its first field; answers whether it has one. */
  def focus(): Boolean

  /** Goes, with everything it mounted. */
  def dispose(): Unit
