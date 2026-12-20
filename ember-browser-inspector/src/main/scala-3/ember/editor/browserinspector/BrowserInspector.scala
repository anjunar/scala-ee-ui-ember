package ember.editor.browserinspector

import ember.editor.actions.*
import ember.editor.core.*
import ember.editor.documentcontrol.*
import ember.editor.ribbon.RibbonFragment
import ember.editor.toolbar.*
import org.scalajs.dom

import scala.collection.mutable

/** The inspector of a document editor in the browser: the pane with everything there is to set
  * about the selection. An application names it among the editor's additions
  * (`DocumentEditorOptions.additions`), where the order does not matter.
  *
  * Its sections come from the options' base, [[DocumentInspector.word]], and from every other
  * addition that is an [[InspectorAddition]] or an `InspectorPanelAddition`. It brings one command,
  * `inspector`, which shows and closes the pane: in a ribbon beside undo and redo, or in a group of
  * the toolbar's. `Alt+Enter` goes into the pane from the document, and `Escape` back.
  */
final class BrowserInspector(options: InspectorOptions = InspectorOptions())
    extends EditorInspectorAddition
    with RibbonAddition:

  private def item(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): ToolbarItem =
    val link = InspectorLink.of(session)
    ToolbarAction(
      "inspector",
      InspectorText.over(text)("inspector"),
      () => CommandState(available(), Some(link.isShown.toString)),
      () =>
        link.toggle()
        Right(())
      ,
      icon = Some("view_sidebar")
    )

  override def groups(
      session: EditorSession,
      text: ActionText,
      available: () => Boolean
  ): Vector[ToolbarGroup] =
    Vector(
      ToolbarGroup(
        InspectorText.over(text)("inspector"),
        Vector(item(session, text, available))
      )
    )

  override def ribbonItems(parts: EditorParts): Vector[ToolbarItem] =
    Vector(item(parts.session, parts.text, parts.available))

  override def ribbonTexts(language: String): Map[String, String] =
    InspectorText.forLanguage(language)

  def ribbon(parts: EditorParts): RibbonFragment =
    RibbonFragment.empty.withQuickAccess("inspector")

  def inspector(host: EditorChromeHost): EditorInspector =
    new InspectorPane(host, options, InspectorLink.of(host.editor.session))

object BrowserInspector:

  /** The inspector of an editor, if it has one. */
  def of(editor: DocumentEditor): Option[InspectorPane] =
    editor.inspector.collect { case pane: InspectorPane => pane }

  /** The stylesheet, `ember-inspector.css`. */
  val css: String = InspectorCss.text

  private val StylesId = "ember-inspector-styles"

  /** Puts the stylesheet into the document's head once, first, so that a page's own rules win. A
    * page whose content security policy refuses styles in the page links `ember-inspector.css`
    * itself, with the id `ember-inspector-styles`, and nothing is written.
    */
  def install(document: dom.Document): Unit =
    if document.getElementById(StylesId) == null then
      Option(document.asInstanceOf[dom.HTMLDocument].head).foreach { head =>
        val style = document.createElement("style")
        style.id = StylesId
        style.textContent = css
        head.insertBefore(style, head.firstChild)
      }

/** What the command of one session shares with the pane that shows it: the command is there before
  * the pane is.
  */
private[browserinspector] final class InspectorLink private ():

  private var pane = Option.empty[InspectorPane]

  def isShown: Boolean = pane.exists(_.isShown)

  def toggle(): Unit = pane.foreach(pane => if pane.isShown then pane.hide() else pane.show(false))

  /** Lets a pane answer the command until the answer is disposed. */
  def to(shown: InspectorPane): Subscription =
    pane = Some(shown)
    Subscription(() => if pane.exists(_ eq shown) then pane = None)

private[browserinspector] object InspectorLink:

  private val known = mutable.ArrayBuffer.empty[(EditorSession, InspectorLink)]

  /** The link over `session`: the same for all who ask. */
  def of(session: EditorSession): InspectorLink =
    known.filterInPlace((known, _) => !known.isDisposed)
    known.find(_._1 eq session).map(_._2).getOrElse {
      val link = new InspectorLink()
      known += session -> link
      link
    }
