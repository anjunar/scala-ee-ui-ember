package ember.editor.island

import com.anjunar.scalaee.property.{Property, ReadOnlyProperty}
import ember.editor.browseraddin.PartWindows
import ember.editor.ribbon.{Place, RibbonTheme}

/** What a [[PageEditor]] is like beside its document. Other options make another editor in the
  * browser, with the document as it is and the cursor where it was; what a command or a section
  * says of itself (`enabled`, `on`, `shown`) and the [[theme]] change in the editor that is there.
  *
  * @param label
  *   what a screen reader calls the document
  * @param language
  *   the language of the editor itself, its ribbon and its inspector: `de` or `en`
  * @param contentLanguage
  *   the language of the document, for its spelling and its hyphens
  * @param surface
  *   classes of the element that shows the document, so that the site's styles for a page reach it
  * @param writing
  *   what this author may change
  * @param pictures
  *   an address of the application's that takes the pictures an author chooses from a file: it gets
  *   a `POST` with the picture, its type as `Content-Type` and its name, percent-encoded, as
  *   `X-File-Name`, and answers with the address for the document, as text. Without one an author
  *   can only name pictures that have an address already
  * @param fields
  *   what the records have that this page is written for, in the order an author finds it in. The
  *   format has [[PageFormat.fields]]
  * @param look
  *   where the site has its colours, to offer them to authors
  * @param tabs
  *   tabs of the page's own behind those of the editor
  * @param groups
  *   groups of the page's own in tabs the editor has
  * @param sections
  *   what the inspector shows of the page's own while a part is selected
  * @param windows
  *   the windows of the page for settings whose form is no
  *   [[ember.editor.browseraddin.FieldsForm]]; without one of the page's the editor has a plain one
  */
final case class PageEditorOptions(
    label: String = "Document",
    language: String = "en",
    contentLanguage: Option[String] = None,
    surface: Vector[String] = Vector.empty,
    writing: PageWriting = PageWriting.Everything,
    pictures: Option[String] = None,
    fields: Vector[PageField] = Vector.empty,
    look: Option[SiteLook] = None,
    tabs: Vector[PageTab] = Vector.empty,
    groups: Vector[PlacedGroup] = Vector.empty,
    sections: Vector[PageSection] = Vector.empty,
    windows: PartWindows = PartWindows.none,
    theme: RibbonTheme = RibbonTheme.Auto
):

  /** Every control of the page's own, each once: one may stand in the ribbon and in a section. */
  private[island] def controls: Vector[PageControl] =
    (tabs.flatMap(_.groups).flatMap(_.commands) ++ groups.flatMap(_.group.commands) ++
      sections.flatMap(_.controls).collect { case control: PageControl => control })
      .distinctBy(_.id)

/** What an author changes. */
enum PageWriting:

  /** The page: its layout and its content. */
  case Everything

  /** The text of its regions. The layout is locked, and nothing is offered that would change it. */
  case Content

/** Something a record has.
  *
  * @param value
  *   what the record says that the page is shown with, if it is shown with one
  */
final case class PageField(name: String, title: String, value: Option[String] = None)

/** How the site's styles name its colours and what stands behind them, so that the editor's tools
  * offer an author the site's own and a page wears the colours of its design as it does for its
  * visitors. The fonts on offer are those that the site's styles load.
  *
  * Neither gets into a document that did not have it: a theme is offered to the author and taken
  * out again before the page hears of the document, unless the author changed it.
  *
  * @param colours
  *   the custom property (`--ink`) of a slot of the theme (`text1`, `ThemeNode.slots`)
  */
final case class SiteLook(colours: Vector[(String, String)])

// -------------------------------------------------------------------------------------------------
// The page's own commands
// -------------------------------------------------------------------------------------------------

/** What an author uses in the editor and the page does. Its ids are the page's: one starts with a
  * word of the application's, so that it meets none of the editor's.
  */
sealed trait PageControl:
  def id: String
  def name: String
  def enabled: ReadOnlyProperty[Boolean]

/** A button.
  *
  * @param tip
  *   the line of help under its name
  * @param icon
  *   its picture, by the name it has among the editor's icons (`EmberIcons`)
  * @param large
  *   whether it stands alone in its column, with its name below its picture
  * @param on
  *   whether it is on, for one that switches something on and off
  * @param run
  *   what the page does. The page has the document as it was when the author used it
  *   ([[PageEditor.document]], [[PageEditor.selection]])
  */
final case class PageCommand(
    id: String,
    name: String,
    icon: String,
    tip: String = "",
    large: Boolean = true,
    enabled: ReadOnlyProperty[Boolean] = PageControl.Always,
    on: Option[ReadOnlyProperty[Boolean]] = None
)(val run: () => Unit)
    extends PageControl

/** One of a few values, for the inspector.
  *
  * @param values
  *   each with its name
  */
final case class PageChoice(
    id: String,
    name: String,
    values: Vector[(String, String)],
    value: ReadOnlyProperty[String],
    enabled: ReadOnlyProperty[Boolean] = PageControl.Always
)(val choose: String => Unit)
    extends PageControl

object PageControl:
  val Always: ReadOnlyProperty[Boolean] = Property(true)

/** A group of buttons in the ribbon; `icon` stands for it where there is no room for them. */
final case class PageGroup(id: String, name: String, icon: String, commands: Vector[PageCommand])

/** A tab of the ribbon. */
final case class PageTab(id: String, name: String, groups: Vector[PageGroup])

/** A group in a tab of the editor's, such as `insert` or `part`. */
final case class PlacedGroup(tab: String, group: PageGroup, place: Place = Place.Last)

/** What the inspector shows while a part is selected, beside its settings.
  *
  * @param controls
  *   what is in it: controls of the page's, and commands of the editor by their ids, such as
  *   `region-up`
  * @param above
  *   whether it stands before them, as what says for whom they hold, or behind them
  */
final case class PageSection(
    id: String,
    name: String,
    controls: Vector[PageControl | String],
    above: Boolean = false,
    shown: ReadOnlyProperty[Boolean] = PageControl.Always
)
