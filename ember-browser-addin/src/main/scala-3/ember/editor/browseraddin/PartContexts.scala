package ember.editor.browseraddin

import ember.editor.addin.{AddInId, PartKey, PartNode}
import ember.editor.core.EditorSession
import ember.editor.ribbon.{ContextSelect, RibbonContext}

/** The contexts of contextual tabs that show while a part is selected, for an add-in's own ribbon
  * ([[BrowserAddIn.ribbon]]): `PartContexts.of(parts.session, PartKey("shop.products"))`.
  */
object PartContexts:

  /** The part that is selected, if one is. */
  def selected(session: EditorSession): Option[PartNode] =
    if session.isDisposed then None else PartNode.selected(session.document, session.selection)

  /** While any part is selected: the context of the editor's own tab for parts. */
  def any(session: EditorSession): RibbonContext =
    new RibbonContext("part", () => selected(session).isDefined, ContextSelect.OnActivate)

  /** While a part of this kind is selected. */
  def of(session: EditorSession, key: PartKey): RibbonContext =
    new RibbonContext(
      s"part:$key",
      () => selected(session).exists(_.payload.key == key),
      ContextSelect.OnActivate
    )

  /** While a part of this add-in is selected. */
  def of(session: EditorSession, addIn: AddInId): RibbonContext =
    new RibbonContext(
      s"addin:${addIn.value}",
      () => selected(session).exists(_.payload.key.addIn == addIn),
      ContextSelect.OnActivate
    )
