package ember.editor.island

import ember.editor.addin.*
import ember.editor.browseraddin.{BrowserAddIns, FieldsForm}
import ember.editor.core.*
import ember.editor.html.RenderProfile
import ember.editor.json.JsonValue
import ember.editor.ribbon.Place

import scala.util.Try

/** What an editor in the browser is made with: what of a page's format, its add-ins and its options
  * is not about what is in the document.
  */
private[island] final case class Setup(
    format: PageFormat,
    label: String,
    language: String,
    contentLanguage: Option[String],
    surface: Vector[String],
    writing: PageWriting,
    pictures: Option[String],
    fields: Vector[PageField],
    look: Option[SiteLook],
    tabs: Vector[Setup.Tab],
    groups: Vector[(String, Setup.Group, Place)],
    choices: Vector[Setup.Choice],
    sections: Vector[Setup.Section],
    parts: Vector[Setup.Part]
):
  import Protocol.*

  def json: JsonValue = obj(
    "format" -> obj(
      "web" -> format.web.map(widths =>
        obj("content" -> widths.content.toEmu, "side" -> widths.side.toEmu)
      ),
      "fields"  -> format.fields,
      "regions" -> format.regions
    ),
    "label"           -> label,
    "language"        -> language,
    "contentLanguage" -> contentLanguage,
    "surface"         -> texts(surface),
    "content"         -> (writing == PageWriting.Content),
    "pictures"        -> pictures,
    "fields"          -> arr(fields)(field =>
      obj("name" -> field.name, "title" -> field.title, "value" -> field.value)
    ),
    "look"   -> look.map(look => arr(look.colours)((slot, name) => texts(Seq(slot, name)))),
    "tabs"   -> arr(tabs)(_.json),
    "groups" -> arr(groups)((tab, group, at) =>
      obj("tab" -> tab, "group" -> group.json, "place" -> place(at))
    ),
    "choices"  -> arr(choices)(_.json),
    "sections" -> arr(sections)(_.json),
    "parts"    -> arr(parts)(_.json)
  )

private[island] object Setup:
  import Protocol.*

  final case class Button(id: String, name: String, tip: String, icon: String, large: Boolean):
    def json: JsonValue =
      obj("id" -> id, "name" -> name, "tip" -> tip, "icon" -> icon, "large" -> large)

  final case class Group(id: String, name: String, icon: String, buttons: Vector[Button]):
    def json: JsonValue =
      obj("id" -> id, "name" -> name, "icon" -> icon, "buttons" -> arr(buttons)(_.json))

  final case class Tab(id: String, name: String, groups: Vector[Group]):
    def json: JsonValue = obj("id" -> id, "name" -> name, "groups" -> arr(groups)(_.json))

  final case class Choice(id: String, name: String, values: Vector[(String, String)]):
    def json: JsonValue =
      obj(
        "id"     -> id,
        "name"   -> name,
        "values" -> arr(values)((value, name) => texts(Seq(value, name)))
      )

  /** @param lines
    *   the ids of what is in it, each with whether it is a choice
    * @param buttons
    *   the page's buttons that stand in no tab
    */
  final case class Section(
      id: String,
      name: String,
      above: Boolean,
      lines: Vector[(String, Boolean)],
      buttons: Vector[Button]
  ):
    def json: JsonValue = obj(
      "id"      -> id,
      "name"    -> name,
      "above"   -> above,
      "lines"   -> arr(lines)((id, isChoice) => obj("id" -> id, "choice" -> isChoice)),
      "buttons" -> arr(buttons)(_.json)
    )

  /** How an author sets a part. */
  enum FormKind:

    /** It has no settings. */
    case None

    /** Plain fields, which the editor shows itself. */
    case Fields

    /** Any component, for which the page has a window. */
    case Window

  /** A part the application knows, as its catalogue and its placeholders need it. The part itself,
    * its check and its look, is on the server.
    */
  final case class Part(
      addIn: AddInManifest,
      start: PartPayload,
      placement: Placement,
      title: String,
      isOffered: Boolean,
      isShown: Boolean,
      form: FormKind,
      problems: Vector[String]
  ):
    def json: JsonValue = obj(
      "addIn"     -> addIn.id.value,
      "addInName" -> addIn.name,
      "version"   -> addIn.version,
      "start"     -> payload(start),
      "inline"    -> (placement == Placement.Inline),
      "title"     -> title,
      "offered"   -> isOffered,
      "shown"     -> isShown,
      "form"      -> form.ordinal,
      "problems"  -> texts(problems)
    )

  /** What the browser gets of these options. */
  def of(format: PageFormat, addIns: BrowserAddIns, options: PageEditorOptions): Setup =
    def button(of: PageCommand) = Button(of.id, of.name, of.tip, of.icon, of.large)
    def group(of: PageGroup)    = Group(of.id, of.name, of.icon, of.commands.map(button))
    val inRibbon                =
      (options.tabs.flatMap(_.groups) ++ options.groups.map(_.group)).flatMap(_.commands).map(_.id)
    Setup(
      format,
      options.label,
      options.language,
      options.contentLanguage,
      options.surface,
      options.writing,
      options.pictures,
      options.fields,
      options.look,
      options.tabs.map(tab => Tab(tab.id, tab.name, tab.groups.map(group))),
      options.groups.map(placed => (placed.tab, group(placed.group), placed.place)),
      options.controls.collect { case choice: PageChoice =>
        Choice(choice.id, choice.name, choice.values)
      },
      options.sections.map(section =>
        Section(
          section.id,
          section.name,
          section.above,
          section.controls.map {
            case id: String           => id         -> false
            case choice: PageChoice   => choice.id  -> true
            case command: PageCommand => command.id -> false
          },
          section.controls.collect {
            case command: PageCommand if !inRibbon.contains(command.id) => button(command)
          }
        )
      ),
      partsOf(addIns)
    )

  private def partsOf(addIns: BrowserAddIns): Vector[Part] = for
    addIn <- addIns.registry.addIns
    part  <- addIn.parts
  yield partOf(addIns, addIn, part)

  private def partOf[S](addIns: BrowserAddIns, addIn: AddIn, part: PartType[S]): Part =
    val start = PartPayload.of(part)
    Part(
      addIn.manifest,
      start,
      part.placement,
      part.title,
      addIns.filter.offers(addIn, part),
      addIns.view(part.key).isDefined,
      formOf(addIns, start, part.placement),
      part.check(part.defaults).map(_.message)
    )

  // What a form is of is not known before it is made: that of the settings a part starts with says
  // it for all of them.
  private def formOf(addIns: BrowserAddIns, start: PartPayload, placement: Placement): FormKind =
    val id   = NodeId("part")
    val node = placement match
      case Placement.Block  => PartBlockNode(id, start)
      case Placement.Inline => PartInlineNode(id, start)
    addIns
      .view(start.key)
      .flatMap(_ => Try(addIns.formOf(node, Blank)).toOption.flatten)
      .fold(FormKind.None) {
        case _: FieldsForm[?] => FormKind.Fields
        case _                => FormKind.Window
      }

  /** Of a document there is none yet. */
  private val Blank: Document = Document
    .build(Schema.unsafe(RootNode), NodeId("root"), Vector(RootNode.empty(NodeId("root"))))
    .fold(errors => throw EditorContractViolation(errors.mkString("; ")), identity)

  def read(from: JsonValue.Obj): Setup =
    def pairs(items: Vector[JsonValue]): Vector[(String, String)] = items.collect {
      case JsonValue.Arr(Vector(JsonValue.Str(a), JsonValue.Str(b))) => a -> b
    }
    def button(from: JsonValue.Obj) = Button(
      from.text("id").getOrElse(""),
      from.text("name").getOrElse(""),
      from.text("tip").getOrElse(""),
      from.text("icon").getOrElse(""),
      from.isOn("large")
    )
    def group(from: JsonValue.Obj) = Group(
      from.text("id").getOrElse(""),
      from.text("name").getOrElse(""),
      from.text("icon").getOrElse(""),
      from.inners("buttons").map(button)
    )
    val format = from.inner("format").getOrElse(obj())
    Setup(
      PageFormat(
        format
          .inner("web")
          .map(widths =>
            PageWidths(
              widths.number("content").fold(PageWidths().content)(Length.emu),
              widths.number("side").fold(PageWidths().side)(Length.emu)
            )
          ),
        format.isOn("fields"),
        format.isOn("regions")
      ),
      from.text("label").getOrElse(""),
      from.text("language").getOrElse("en"),
      from.text("contentLanguage"),
      from.texts("surface"),
      if from.isOn("content") then PageWriting.Content else PageWriting.Everything,
      from.text("pictures"),
      from
        .inners("fields")
        .flatMap(field =>
          field
            .text("name")
            .map(name => PageField(name, field.text("title").getOrElse(name), field.text("value")))
        ),
      from.get("look").map(_ => SiteLook(pairs(from.all("look")))),
      from
        .inners("tabs")
        .map(tab =>
          Tab(
            tab.text("id").getOrElse(""),
            tab.text("name").getOrElse(""),
            tab.inners("groups").map(group)
          )
        ),
      from
        .inners("groups")
        .flatMap(placed =>
          for
            tab   <- placed.text("tab")
            shown <- placed.inner("group")
            at    <- placed.inner("place")
          yield (tab, group(shown), place(at))
        ),
      from
        .inners("choices")
        .map(choice =>
          Choice(
            choice.text("id").getOrElse(""),
            choice.text("name").getOrElse(""),
            pairs(choice.all("values"))
          )
        ),
      from
        .inners("sections")
        .map(section =>
          Section(
            section.text("id").getOrElse(""),
            section.text("name").getOrElse(""),
            section.isOn("above"),
            section
              .inners("lines")
              .flatMap(line => line.text("id").map(_ -> line.isOn("choice"))),
            section.inners("buttons").map(button)
          )
        ),
      from.inners("parts").flatMap(partFrom)
    )

  private def partFrom(from: JsonValue.Obj): Option[Part] = for
    addIn <- from.text("addIn").flatMap(AddInId.parse)
    start <- from.inner("start").flatMap(payload)
  yield Part(
    AddInManifest(
      addIn,
      from.text("version").getOrElse(""),
      from.text("addInName").getOrElse(addIn.value)
    ),
    start,
    if from.isOn("inline") then Placement.Inline else Placement.Block,
    from.text("title").getOrElse(start.key.value),
    from.isOn("offered"),
    from.isOn("shown"),
    from
      .number("form")
      .flatMap(at => FormKind.values.lift(at))
      .getOrElse(FormKind.None),
    from.texts("problems")
  )
