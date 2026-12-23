package ember.editor.island.client

import com.anjunar.scalaee.ui.component.AbstractComponent
import ember.editor.addin.*
import ember.editor.browseraddin.*
import ember.editor.core.{Document, NodeId}
import ember.editor.island.Setup
import ember.editor.json.JsonValue

import scala.collection.mutable

/** The parts of the page's add-ins as this editor has them: their settings are JSON it does not
  * read, what they show comes from the page, and so does what a change of their settings makes.
  *
  * @param beside
  *   add-ins whose code is in this program, in the place of those the page describes
  */
private[client] final class PageParts(
    setup: Setup,
    beside: Vector[BrowserAddIn],
    previews: PagePreviews,
    settings: PageSettings
):

  // A part's words are written by the page. A command writes a part anew from its settings.
  private val words = mutable.HashMap.empty[(PartKey, JsonValue.Obj), String]

  /** Remembers what the page calls a part with these settings. */
  def learn(payload: PartPayload): Unit =
    words(payload.key -> payload.settings) = payload.alt

  def learn(document: Document): Unit = PartNode.all(document).foreach(part => learn(part.payload))

  private final class Part(of: Setup.Part) extends PartType[JsonValue.Obj]:
    val key: PartKey                        = of.start.key
    override val version: Int               = of.start.version
    val placement: Placement                = of.placement
    def title: String                       = of.title
    val defaults: JsonValue.Obj             = of.start.settings
    val codec: SettingsCodec[JsonValue.Obj] =
      SettingsCodec.versioned[JsonValue.Obj](identity)((_, settings, _) => Right(settings))

    // The page has checked what it answered; what a part starts with it has said before.
    override def check(settings: JsonValue.Obj): Vector[PartProblem] =
      if settings == defaults then of.problems.map(PartProblem(_)) else Vector.empty

    def text(settings: JsonValue.Obj): String = words.getOrElse(key -> settings, of.title)

  private final class View(val part: Part, of: Setup.Part) extends PartView[JsonValue.Obj]:

    def show(settings: JsonValue.Obj, context: PartContext): AbstractComponent =
      new PartPreview(context.node, part.title, part.placement, previews)

    override def form(
        settings: JsonValue.Obj,
        context: PartContext
    ): Option[PartForm[JsonValue.Obj]] =
      def payload = context.document
        .node(context.node)
        .collect { case part: PartNode => part.payload }
      of.form match
        case Setup.FormKind.None   => None
        case Setup.FormKind.Window => Some(new WindowForm(context.node))
        case Setup.FormKind.Fields =>
          payload.map(PageParts.this.settings.form(context.node, _, learn))

  private final class PageAddIn(val manifest: AddInManifest, known: Vector[Setup.Part])
      extends AddIn
      with BrowserAddIn:
    private val both                        = known.map(part => part -> new Part(part))
    def addIn: AddIn                        = this
    override val parts: Vector[PartType[?]] = both.map(_._2)
    val views: Vector[PartView[?]]          =
      both.collect { case (known, part) if known.isShown => new View(part, known) }

  /** The add-ins for the editor's profile and its catalogue. */
  val addIns: BrowserAddIns =
    val own     = beside.map(_.addIn.manifest.id).toSet
    val offered = setup.parts.filter(_.isOffered).map(_.start.key).toSet
    val theirs  = setup.parts
      .filterNot(part => own(part.addIn.id))
      .groupBy(_.addIn.id)
    val all = setup.parts.map(_.addIn.id).distinct.flatMap { id =>
      theirs.get(id).map(parts => new PageAddIn(parts.head.addIn, parts)) ++
        beside.filter(_.addIn.manifest.id == id)
    }
    val rest = beside.filterNot(addIn => all.exists(_.addIn.manifest.id == addIn.addIn.manifest.id))
    setup.parts.foreach(part => learn(part.start))
    BrowserAddIns.of(
      all ++ rest,
      (addIn, part) => offered(part.key) || rest.exists(_.addIn eq addIn)
    )
