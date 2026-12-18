package ember.editor.table

import ember.editor.core.*
import ember.editor.richtext.*

/** The size of a new table. The first row is a header row unless `header` says otherwise. */
final case class TableSize(rows: Int, columns: Int, header: Boolean = true)

/** A new table with a format of its own, for one that is more than cells: a page's grid (3.6). */
final case class TableInsert(size: TableSize, format: FormatSet)
