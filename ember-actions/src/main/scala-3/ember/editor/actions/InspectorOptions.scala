package ember.editor.actions

import ember.editor.ribbon.RibbonTheme
import ember.editor.toolbar.IconSet

/** How an application wants its inspector. A final class with `with…` methods, so that it can gain
  * members in 3.x (D-RB4).
  *
  * @param base
  *   the sections every document has: [[DocumentInspector.word]], or an application's own
  * @param hidden
  *   what the inspector leaves out, by id: whole sections, single items, fields of dialogs
  * @param icons
  *   the drawings, as a ribbon's
  * @param pictures
  *   where a picture file goes the user chose
  * @param theme
  *   its light or dark colours
  * @param state
  *   what the inspector remembers from before
  * @param onState
  *   called with what it remembers after each change, for an application that stores it
  */
final class InspectorOptions private (
    val base: InspectorAddition,
    val hidden: Set[String],
    val icons: IconSet,
    val pictures: Option[PictureStore],
    val theme: RibbonTheme,
    val state: InspectorState,
    val onState: InspectorState => Unit
):

  private def copy(
      base: InspectorAddition = base,
      hidden: Set[String] = hidden,
      icons: IconSet = icons,
      pictures: Option[PictureStore] = pictures,
      theme: RibbonTheme = theme,
      state: InspectorState = state,
      onState: InspectorState => Unit = onState
  ): InspectorOptions = new InspectorOptions(base, hidden, icons, pictures, theme, state, onState)

  def withBase(base: InspectorAddition): InspectorOptions             = copy(base = base)
  def withHidden(ids: String*): InspectorOptions                      = copy(hidden = hidden ++ ids)
  def withIcons(icons: IconSet): InspectorOptions                     = copy(icons = icons)
  def withPictures(store: PictureStore): InspectorOptions             = copy(pictures = Some(store))
  def withTheme(theme: RibbonTheme): InspectorOptions                 = copy(theme = theme)
  def withState(state: InspectorState): InspectorOptions              = copy(state = state)
  def withOnState(listener: InspectorState => Unit): InspectorOptions = copy(onState = listener)

object InspectorOptions:

  /** The inspector of the Word profile with every default. */
  def apply(): InspectorOptions = new InspectorOptions(
    DocumentInspector.word,
    Set.empty,
    IconSet.empty,
    None,
    RibbonTheme.Light,
    new InspectorState(),
    _ => ()
  )

/** What an inspector remembers, for an application that stores it: whether it is shown, and the
  * sections that were folded or opened by hand.
  *
  * @param shown
  *   whether it was shown or closed by hand; none where it was neither, and the room decides
  * @param sections
  *   whether a section is open, by its id, for those somebody folded or opened
  */
final class InspectorState(
    val shown: Option[Boolean] = None,
    val sections: Map[String, Boolean] = Map.empty
):

  def withShown(shown: Option[Boolean]): InspectorState = new InspectorState(shown, sections)

  def withSection(id: String, open: Boolean): InspectorState =
    new InspectorState(shown, sections + (id -> open))

  /** The state as one line, for an application's storage. */
  def encode: String =
    val parts = shown.map(on => if on then "shown" else "closed").toVector ++
      sections.toVector.sortBy(_._1).map((id, open) => (if open then "+" else "-") + id)
    (InspectorState.Header +: parts).mkString(" ")

  override def equals(other: Any): Boolean = other match
    case that: InspectorState => that.shown == shown && that.sections == sections
    case _                    => false

  override def hashCode: Int = encode.hashCode

object InspectorState:

  private val Header = "ember-inspector-1"

  /** Reads what [[InspectorState.encode]] wrote; a text that is no state of an inspector answers
    * none, and a part it does not know is passed over.
    */
  def decode(text: String): Option[InspectorState] =
    val parts = text.trim.split("\\s+").toVector
    Option.when(parts.headOption.contains(Header)) {
      parts.tail.foldLeft(new InspectorState()) { (state, part) =>
        part match
          case "shown"                             => state.withShown(Some(true))
          case "closed"                            => state.withShown(Some(false))
          case id if id.length > 1 && id(0) == '+' => state.withSection(id.drop(1), open = true)
          case id if id.length > 1 && id(0) == '-' => state.withSection(id.drop(1), open = false)
          case _                                   => state
      }
    }
