package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.AbstractComponent
import ember.editor.actions.RibbonAddition
import ember.editor.addin.{AddIn, PartType}
import ember.editor.core.{DocumentRead, NodeId}
import ember.editor.html.RenderProfile

import scala.concurrent.Future

/** What an add-in shows in the browser and on a server that renders for it: the views of its parts,
  * and for the editor its commands and its panes.
  *
  * The add-in itself ([[AddIn]]) has no view, so that a server that checks documents needs none.
  */
trait BrowserAddIn:

  def addIn: AddIn

  /** The views of the add-in's parts, one for each part that shows anything. A part without one
    * stays a placeholder for authors, and readers do not see it.
    */
  def views: Vector[PartView[?]]

  /** What the add-in adds to an editor's ribbon: a tab of its own, a group of the Insert tab, or a
    * contextual tab that shows while one of its parts is selected ([[PartContexts]]).
    */
  def ribbon: Vector[RibbonAddition] = Vector.empty

  /** Panes an author may open beside the document, such as one to look for a product. */
  def panes: Vector[PaneType] = Vector.empty

/** How a part looks, and the form an author sets it with.
  *
  * The same view serves the editor, a page a server renders and the page in the browser that takes
  * it over. It is a component of Scala EE UI like any other: it asks its tree for a bean
  * (`inject[T]`), for the language, for what the application provides.
  *
  * @tparam S
  *   the settings of the part
  */
trait PartView[S]:

  def part: PartType[S]

  /** The part with these settings, as a component made anew and not mounted yet. Other settings get
    * another component. A part in a line of text shows what may stand in one (`span`, `a`, `img`),
    * since the page's HTML would not survive a block there.
    */
  def show(settings: S, context: PartContext): AbstractComponent

  /** Loads what the part shows, for a page that is complete when its readers see it
    * ([[BrowserAddIns.loaded]]): the answer makes what [[show]] makes, with what there is to show
    * already in it. `None` for a part that has nothing to load, or that fills itself on the page.
    */
  def load(settings: S, request: PartRequest): Option[Future[() => AbstractComponent]] = None

  /** The form an author changes the settings with; `None` for a part without settings. */
  def form(settings: S, context: PartContext): Option[PartForm[S]] = None

/** Where a part is shown. It holds what only the document knows; the language, the device and an
  * application's services are the component tree's, where a component asks for them.
  *
  * @param profile
  *   whether an editor shows the part or a page its readers see
  * @param document
  *   the document as it was when the part was shown
  */
final class PartContext(
    val profile: RenderProfile,
    val node: NodeId,
    val document: DocumentRead
):

  /** Whether the part is shown to an author. Nothing in it can be used there, so a part that has
    * nothing to show without its readers' input may say what it is.
    */
  def editing: Boolean = profile == RenderProfile.Editor

/** What a part is loaded for, while there is no page yet and no component tree to ask.
  *
  * @param query
  *   what the address of the page asks for by this name, as `2` for `page` in `/news?page=2`
  */
final class PartRequest(
    val node: NodeId,
    val document: DocumentRead,
    val query: String => Option[String]
)
