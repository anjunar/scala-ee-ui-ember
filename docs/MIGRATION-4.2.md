# Moving from scala-ee-ui-ember 4.1 to 4.2

4.2 breaks nothing an application calls: code that compiles against 4.1 compiles against 4.2, and an application changes
its version only. It is built on what 4.1 is built on, and needs Scala EE UI 2.0.

## 1. What an application gets

**The tools of the small editor stay in one row.** The editor for Markdown, as a control of a form (`ember-control`) and as
an island (`ember-control-client`), had its ribbon in every window wider than 640 px. In a dialog or a column it stood
there in two or three rows, higher than the text below it. Now it goes by the width that the editor itself has:

| Form | When | What it is |
| --- | --- | --- |
| The ribbon | where it has room in one row | as in 4.1 |
| Menus | where the ribbon has none | undo, redo, bold, italic and code as buttons, and a menu for each other group: "Paragraph", "Lists", "Insert", "Table". A group of one tool is that tool |
| Fewer menus | where those have none | undo, redo, bold and italic as buttons, "Aa" for all that gives the text its form, "Insert", and "Table" |
| The buttons for a phone | where those have none, and always in a window of up to 640 px | as in 4.1 |

A menu opens below its button, with a symbol and words in each row, and closes with Escape, its button, or a click beside
it. Escape closes the menu alone and not a dialog of the page around the editor. The arrow keys go through it. While the
tools are menus, the choice of the view looks like one of them.

The editor chooses again when its width changes, when it is shown after it was hidden, and when a font of the page has arrived.
What is written, the selection and the history stay as they are.

The page editor (`ember-page-editor`, `ember-ribbon`) goes by its own width since 3.5 and is unchanged.

## 2. What to change

Nothing, with the style sheet of the island. An application that brings its own sheet for the small editor gives the new
forms their look:

* `.scalajs-ui-editor__menubar` is the toolbar in the two forms with menus. Its menus are the buttons with
  `aria-haspopup`, and the open one has `aria-expanded="true"`.
* `.scalajs-ui-editor__mobile-panel--menu` is a menu that is open, beside the class that the panels for a phone have.
* `.scalajs-ui-editor__toolbar-frame:has(.scalajs-ui-editor__menubar)` is the row with the tools and the choice of the
  view. It should not wrap.

A test that looks for a tool by its `data-command` in an editor that is narrower than the ribbon finds it in its menu
only, once that is open.

## 3. What is stored

The format of the stored JSON and the Markdown are those of 4.1, in both directions.

## 4. API

Nothing is new and nothing is gone. MiMa compared the artifacts of 4.1.0 with 4.2.0: see
[RELEASE-4.2.0.md](RELEASE-4.2.0.md).
