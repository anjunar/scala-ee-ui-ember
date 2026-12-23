package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.html.TextComponent
import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.document.ProfileAddition
import ember.editor.html.*
import ember.editor.ui.ComponentSemantics

import scala.concurrent.{ExecutionContext, Future}
import scala.util.{Failure, Success, Try}

/** The add-ins of an application in the browser: what its documents know ([[profile]]) and what its
  * editor offers ([[editing]]).
  *
  * {{{
  * val addIns  = BrowserAddIns(shop, blog)
  * val profile = new DocumentProfile(additions = Vector(addIns.profile))
  *
  * // A page: the parts are the add-ins' components.
  * DocumentView.mountChild(session, parent, DocumentViews.of(profile), RenderProfile.Content)
  *
  * // An editor.
  * DocumentEditor.mountFor(owner, element, Some(json), DocumentEditorOptions(
  *   profile = profile,
  *   additions = Vector(addIns.editing, EditorRibbon.addition())
  * ))
  * }}}
  *
  * A reader sees the parts this application offers and can show. For any other -- of an add-in that
  * is unknown or switched off, with settings that cannot be read -- a page has an empty, hidden
  * element in its place, and an editor a placeholder with the part's name and its words.
  */
final class BrowserAddIns private (
    val addIns: Vector[BrowserAddIn],
    val registry: AddInRegistry,
    val filter: AddInFilter,
    byKey: Map[PartKey, PartView[?]],
    made: Map[NodeId, () => AbstractComponent] = Map.empty
):

  /** The view of a part, if an add-in has one for it. */
  def view(key: PartKey): Option[PartView[?]] = byKey.get(key)

  /** The parts an author finds in the catalogue: those that are offered and have a view. */
  def offered: Vector[PartType[?]] =
    registry.offered(filter).map(_._2).filter(part => byKey.contains(part.key))

  /** The add-ins that are switched on: those of which a part is offered, or that have none. */
  private[browseraddin] def active: Vector[BrowserAddIn] = addIns.filter { own =>
    own.addIn.parts.isEmpty || own.addIn.parts.exists(filter.offers(own.addIn, _))
  }

  /** What is wrong with the settings of a part, as the part itself checks them. */
  def problems(payload: PartPayload): Vector[PartProblem] = registry.read(payload) match
    case PartReading.Known(part, settings) => part.check(settings)
    case _                                 => Vector.empty

  /** A view with the settings it is to show, where the part can be shown. */
  private[browseraddin] def ready(payload: PartPayload): Option[ReadyPart[?]] =
    byKey
      .get(payload.key)
      .filter(view => registry.addInOf(payload.key).exists(filter.offers(_, view.part)))
      .flatMap(readyWith(_, payload))

  private def readyWith[S](view: PartView[S], payload: PartPayload): Option[ReadyPart[S]] =
    PartReading.settingsOf(view.part, payload).toOption.map(new ReadyPart(view, _))

  /** These add-ins with what the parts of this document load ([[PartView.load]]), for one page that
    * shows it: with their [[profile]] every part is there at once, not later than the text around
    * it. A part that could not be loaded is shown as if nobody had tried, and says so itself.
    *
    * @param query
    *   what the address of the page asks for by a name
    */
  def loaded(document: DocumentRead, query: String => Option[String] = _ => None)(using
      ExecutionContext
  ): Future[BrowserAddIns] =
    val loading = for
      node <- PartNode.all(document)
      part <- ready(node.payload)
      make <- Try(part.load(new PartRequest(node.id, document, query))) match
        case Success(answer) => answer
        case Failure(error)  => Some(Future.failed(error))
    yield make.transform(answer => Success(answer.toOption.map(node.id -> _)))
    if loading.isEmpty then Future.successful(this)
    else
      Future
        .sequence(loading)
        .map(parts => new BrowserAddIns(addIns, registry, filter, byKey, parts.flatten.toMap))

  /** The component of a part of a page. */
  private[browseraddin] def component(
      part: ReadyPart[?],
      context: PartContext
  ): AbstractComponent =
    made.get(context.node).filterNot(_ => context.editing).fold(part.show(context))(_())

  /** The component that shows a part of a document, made anew and not mounted yet: for a program
    * that shows the parts of a document apart from it, as a page on a server does for an editor in
    * the browser (`ember-island`). `None` for a part this application cannot show.
    */
  def show(
      part: PartNode,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[AbstractComponent] =
    ready(part.payload).map(component(_, new PartContext(profile, part.id, document)))

  /** The form of a part of a document, made anew; `None` for a part that cannot be shown or has
    * none. To change the part with it, see [[settings]].
    */
  def formOf(part: PartNode, document: DocumentRead): Option[PartForm[?]] =
    settings(part, document)(_ => Right(())).map(_.form)

  /** The settings of a part of a document with the form an author changes them with, apart from an
    * editor. `None` for a part that cannot be shown or has no form.
    *
    * @param submit
    *   takes over what [[PartSettings.apply]] finds good
    * @param whenClosed
    *   told once the window with them is gone
    */
  def settings(part: PartNode, document: DocumentRead)(
      submit: PartPayload => Either[EditorError, Unit],
      whenClosed: () => Unit = () => ()
  ): Option[PartSettings[?]] =
    ready(part.payload).flatMap(
      settingsOf(_, new PartContext(RenderProfile.Editor, part.id, document), submit, whenClosed)
    )

  private def settingsOf[S](
      ready: ReadyPart[S],
      context: PartContext,
      submit: PartPayload => Either[EditorError, Unit],
      whenClosed: () => Unit
  ): Option[PartSettings[S]] = ready
    .form(context)
    .map { form =>
      val part = ready.view.part
      new PartSettings(part, form, settings => submit(PartPayload.of(part, settings)), whenClosed)
    }

  /** The parts as components, and the HTML of the nodes the add-ins bring of their own. */
  val html: HtmlSupport = registry.addIns
    .map(_.html)
    .foldLeft(
      HtmlSupport.of(
        new PartSemantics(AddInHtml.blockHtml(registry), "div", this),
        new PartSemantics(AddInHtml.inlineHtml(registry), "span", this)
      )
    )(_ ++ _)

  /** The add-ins in a document profile: their nodes, the commands, their JSON, and their views in
    * every view of the profile.
    */
  val profile: ProfileAddition =
    ProfileAddition("addins", AddInExtension.all(registry, _), AddInJson.of(registry), html)

  /** What the editor gets: the catalogue, the settings, the add-ins' ribbon and panes. */
  def editing: AddInEditing = editing(PartWindows.none)

  /** The same in an application that opens the settings of parts in windows of its own. */
  def editing(windows: PartWindows): AddInEditing = new AddInEditing(this, windows)

object BrowserAddIns:

  /** The add-ins of an application. `filter` says which parts it offers now.
    *
    * Beyond what [[AddInRegistry.of]] refuses, two views of one part and a view of a part its
    * add-in does not have are mistakes of the application and throw.
    */
  def of(
      addIns: Iterable[BrowserAddIn],
      filter: AddInFilter = AddInFilter.all
  ): BrowserAddIns =
    val all      = addIns.toVector
    val registry = AddInRegistry.of(all.map(_.addIn))
    val views    = all.flatMap(_.views)
    val keys     = views.map(_.part.key)

    val problems =
      keys.diff(keys.distinct).distinct.map(key => s"the part `$key` has two views") ++
        all.flatMap(own =>
          own.views
            .map(_.part.key)
            .filterNot(key => own.addIn.parts.exists(_.key == key))
            .map(key => s"`${own.addIn.manifest.id.value}` has a view of `$key`, not its own part")
        )
    if problems.nonEmpty then
      throw EditorContractViolation(
        problems.mkString("The add-ins do not fit together: ", ", ", ".")
      )

    new BrowserAddIns(all, registry, filter, views.map(view => view.part.key -> view).toMap)

  def apply(addIns: BrowserAddIn*): BrowserAddIns = of(addIns)

/** A part that can be shown: its view and its settings. */
private[browseraddin] final class ReadyPart[S](val view: PartView[S], val settings: S):

  def show(context: PartContext): AbstractComponent = view.show(settings, context)

  def load(request: PartRequest): Option[Future[() => AbstractComponent]] =
    view.load(settings, request)

  def form(context: PartContext): Option[PartForm[S]] = view.form(settings, context)

/** A part as the component of its add-in. Without components -- in an export, a mail, on the
  * clipboard -- it is its words, as `base` says.
  */
private final class PartSemantics[N <: PartNode](
    base: HtmlSemantics[N],
    tag: String,
    addIns: BrowserAddIns
) extends ComponentSemantics[N]:

  def nodeType: NodeType[N] = base.nodeType

  def shapeOf(node: N, profile: RenderProfile): HtmlShape = base.shapeOf(node, profile)

  def frameIn(node: N, document: DocumentRead, profile: RenderProfile): HtmlShape.Element =
    val known = addIns.ready(node.payload).isDefined
    profile match
      case RenderProfile.Content if known => new HtmlShape.Element(tag)
      case RenderProfile.Content          =>
        new HtmlShape.Element(tag, Vector(HtmlAttribute("hidden", "")))
      case RenderProfile.Editor =>
        val (attributes, look) = base.shapeOf(node, profile) match
          case HtmlShape.TextRun(_, _, attributes, _, look) => (attributes, look)
          case HtmlShape.Element(_, attributes, _, _, look) => (attributes, look)
        new HtmlShape.Element(
          tag,
          attributes,
          presentation = if known then Vector.empty else look
        )

  def componentIn(
      node: N,
      document: DocumentRead,
      profile: RenderProfile
  ): Option[AbstractComponent] =
    addIns.ready(node.payload) match
      case Some(part) => Some(addIns.component(part, new PartContext(profile, node.id, document)))
      case None       =>
        Option.when(profile == RenderProfile.Editor)(
          new TextComponent(AddInHtml.label(addIns.registry, node.payload))
        )

  override def nameIn(node: N, document: DocumentRead): Option[String] =
    Some(AddInHtml.label(addIns.registry, node.payload))

  // The block's format and the marks of a line are the element's around it.
  override def sameComponent(before: N, after: N): Boolean = before.payload == after.payload
