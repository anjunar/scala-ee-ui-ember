package ember.editor.documentcontrol

import ember.editor.actions.DocumentStructure
import org.scalajs.dom

import scala.scalajs.js

/** Leaves a chosen level for the caret before something is written there.
  *
  * It hears of a key, a paste and a press of the pointer before everything else in the surface,
  * puts the caret back where it was and shows it to the browser, whose own typing and moving then
  * begin there.
  */
private[documentcontrol] final class LevelLeaving(
    surface: dom.Element,
    structure: DocumentStructure,
    write: () => Unit
):

  private def leave(shows: Boolean): Unit =
    if structure.path.chosen.isDefined && structure.inward().exists(_.wasHandled) && shows then
      write()

  private val keys: js.Function1[dom.KeyboardEvent, Unit] = event =>
    if LevelLeaving.isAtCaret(event) then leave(shows = true)

  private val pastes: js.Function1[dom.Event, Unit] = _ => leave(shows = true)

  // The browser puts the caret where the pointer is, also where it was.
  private val presses: js.Function1[dom.MouseEvent, Unit] = event =>
    if event.button == 0 then leave(shows = false)

  surface.addEventListener("keydown", keys, useCapture = true)
  surface.addEventListener("paste", pastes, useCapture = true)
  surface.addEventListener("mousedown", presses, useCapture = true)

  def dispose(): Unit =
    surface.removeEventListener("keydown", keys, useCapture = true)
    surface.removeEventListener("paste", pastes, useCapture = true)
    surface.removeEventListener("mousedown", presses, useCapture = true)

private[documentcontrol] object LevelLeaving:

  // What an input method and a dead key tell of the letter to come.
  private val Composing = Set("Process", "Dead", "Unidentified")

  private val Moving =
    Set("ArrowLeft", "ArrowRight", "ArrowUp", "ArrowDown", "Home", "End", "PageUp", "PageDown")

  /** Whether a key writes or moves at the caret, and is no command about what is selected. */
  def isAtCaret(event: dom.KeyboardEvent): Boolean =
    val composes = event.keyCode == 229 || Composing(event.key)
    val types    =
      event.key.length == 1 &&
        (!(event.ctrlKey || event.metaKey) || event.getModifierState("AltGraph"))
    composes || types || Moving(event.key)
