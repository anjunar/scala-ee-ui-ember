package ember.editor.handles

import ember.editor.core.*
import ember.editor.toolbar.*

/** One line of a context menu (WL11): a command, a choice with its options below it, or a
  * separator. A menu host draws it; what it runs is the item's own action, so that the menu does
  * what the toolbar's or the ribbon's button with the same id does.
  *
  * @param checked
  *   whether it is ticked, for a command that is on or an option that is chosen
  */
final case class MenuEntry(
    id: String,
    label: String,
    enabled: Boolean = true,
    checked: Boolean = false,
    children: Vector[MenuEntry] = Vector.empty,
    run: () => Either[EditorError, Unit] = () => Right(())
):
  def separator: Boolean = id == MenuEntry.Separator

object MenuEntry:

  /** The id of a separator. */
  val Separator: String = "-"

  val separatorEntry: MenuEntry = MenuEntry(Separator, "", enabled = false)

/** A short context menu, for an editor that shows everything else in an inspector: the clipboard's
  * commands beside each other, and a few lines below them.
  *
  * @param row
  *   the commands that stand beside each other, each a drawing over its word
  * @param lines
  *   the others, under each other
  * @param icons
  *   the name of an entry's drawing (`IconSet`), by the entry's id
  * @param removing
  *   the ids of the entries that take something away, which a renderer shows in a colour of its own
  */
final class ShortMenu(
    val row: Vector[MenuEntry],
    val lines: Vector[MenuEntry],
    val icons: Map[String, String],
    val removing: Set[String]
):

  /** All of it under each other, for a menu host that knows no row. */
  def entries: Vector[MenuEntry] =
    if row.isEmpty || lines.isEmpty then row ++ lines
    else (row :+ MenuEntry.separatorEntry) ++ lines

  /** This menu with every entry changed. */
  def map(change: MenuEntry => MenuEntry): ShortMenu =
    new ShortMenu(row.map(change), lines.map(change), icons, removing)

/** The context menus of a picture and of a table, from the ids of items the editor has (D-WL273): a
  * menu runs the same items a toolbar or a ribbon shows, found by id among them. An id the editor
  * has no item for is left out, and so is a separator that would stand at an end or beside another.
  */
object ContextMenus:

  /** The picture's menu, in Word's order. */
  val picture: Vector[String] = Vector(
    "cut",
    "copy",
    "paste",
    MenuEntry.Separator,
    "image-crop",
    "image-rotate-right",
    "image-rotate-left",
    "image-reset-size",
    MenuEntry.Separator,
    "wrap-text",
    MenuEntry.Separator,
    "alt-text",
    "replace-picture"
  )

  /** The table's menu, in Word's order. */
  val table: Vector[String] = Vector(
    "cut",
    "copy",
    "paste",
    MenuEntry.Separator,
    "insert-row-above",
    "insert-row-below",
    "insert-column-left",
    "insert-column-right",
    MenuEntry.Separator,
    "delete-row",
    "delete-column",
    "delete-table",
    MenuEntry.Separator,
    "merge-cells",
    "split-cell",
    MenuEntry.Separator,
    "table-select",
    "table-properties"
  )

  /** The row every short menu begins with. */
  val shortRow: Vector[String] = Vector("cut", "copy", "paste")

  /** A picture's lines in a short menu: what one does with the mouse in the document. */
  val shortPicture: Vector[String] = Vector("image-crop", "replace-picture")

  /** A cell's lines in a short menu: the ones used most. */
  val shortTable: Vector[String] = Vector("insert-row-below", "insert-column-right", "delete-row")

  /** The lines for anything else that is selected as a whole, such as an add-in's part. */
  val shortThing: Vector[String] = Vector("part-delete")

  private val shortIcons: Map[String, String] = Map(
    "cut"                 -> "content_cut",
    "copy"                -> "content_copy",
    "paste"               -> "content_paste",
    "image-crop"          -> "crop",
    "replace-picture"     -> "image_arrow_up",
    "insert-row-below"    -> "add_row_below",
    "insert-column-right" -> "add_column_right",
    "delete-row"          -> "delete",
    "part-delete"         -> "delete"
  )

  private val shortRemoving: Set[String] = Set("delete-row", "part-delete")

  /** A short menu: the clipboard, the lines of `ids` that can be run now, and `last` behind a
    * separator.
    *
    * @param words
    *   labels in place of the items' own, by id: what is clear under a ribbon's heading may need
    *   another word in a menu
    * @param last
    *   the line that leads to everything else, and the name of its drawing
    */
  def short(
      ids: Vector[String],
      items: Vector[ToolbarItem],
      dialog: String => Either[EditorError, Unit],
      words: Map[String, String],
      last: (MenuEntry, String)
  ): ShortMenu =
    val lines = entries(ids, items, dialog)
      .filter(line => line.enabled && !line.separator)
      .map(line => line.copy(label = words.getOrElse(line.id, line.label), checked = false))
    new ShortMenu(
      entries(shortRow, items, dialog),
      tidy(lines :+ MenuEntry.separatorEntry :+ last._1),
      shortIcons + (last._1.id -> last._2),
      shortRemoving
    )

  /** The menu of `ids` over `items`, the first item of each id; `dialog` opens a dialog item's
    * dialog by its id, as the editor does for its buttons.
    */
  def entries(
      ids: Vector[String],
      items: Vector[ToolbarItem],
      dialog: String => Either[EditorError, Unit]
  ): Vector[MenuEntry] =
    val byId  = items.reverseIterator.map(item => item.id -> item).toMap
    val lines = ids.flatMap { id =>
      if id == MenuEntry.Separator then Some(MenuEntry.separatorEntry)
      else byId.get(id).flatMap(entry(_, dialog))
    }
    tidy(lines)

  private def entry(
      item: ToolbarItem,
      dialog: String => Either[EditorError, Unit]
  ): Option[MenuEntry] =
    item match
      case action: ToolbarAction =>
        val state = action.state()
        Some(
          MenuEntry(
            action.id,
            action.label,
            state.enabled,
            state.pressed.contains("true"),
            run = action.activate
          )
        )
      case open: ToolbarDialog =>
        Some(MenuEntry(open.id, open.label, open.state().enabled, run = () => dialog(open.id)))
      case choice: ToolbarChoice[?] => Some(options(choice))
      case _                        => None

  private def options[A](choice: ToolbarChoice[A]): MenuEntry =
    val state = choice.state()
    MenuEntry(
      choice.id,
      choice.label,
      state.enabled,
      children = choice.options.map { option =>
        MenuEntry(
          s"${choice.id}:${choice.options.indexOf(option)}",
          option.label,
          state.enabled,
          state.current.contains(option.value),
          run = () => choice.choose(option.value)
        )
      }
    )

  // No separator at an end or beside another.
  private def tidy(lines: Vector[MenuEntry]): Vector[MenuEntry] =
    lines
      .foldLeft(Vector.empty[MenuEntry]) { (kept, line) =>
        if line.separator && (kept.isEmpty || kept.last.separator) then kept else kept :+ line
      }
      .reverse
      .dropWhile(_.separator)
      .reverse
