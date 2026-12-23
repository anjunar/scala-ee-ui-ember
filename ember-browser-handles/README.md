# scala-ee-ui-ember-browser-handles

The handles of pictures and tables in the browser's document editor
([`ember-document-control`](../ember-document-control/README.md)): a selected picture's frame with eight handles
and a rotate handle above it, crop mode with crop handles and the whole picture faintly around the part shown, a
floating picture dragged over the pages, a table's move handle, resize handle, row edges and "+" to insert a row or
a column, and the context menus of a picture and a table. What they do is
[`ember-handles`](../ember-handles/README.md)'s.

| | |
| --- | --- |
| sbt ID | `ember-browser-handles` (JVM row `ember-browser-handlesJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-browser-handles` |
| Platforms | Scala.js (`_sjs1_3`); from 3.8 on also the JVM (`_3`), for a server that renders the page |
| Scala package | `ember.editor.browserhandles` |
| Production dependencies | `scala-ee-ui-ember-handles`, `-document-control`, `-page`, `-browser`, `-actions`, `-toolbar-core`, `-table`, `-image` |

This is part of phase WL11 of [the Word-level plan](../docs/WORD-LEVEL-PLAN.md) (section 5.14, appendix X).

## Overview

| Type | Role |
| --- | --- |
| `BrowserHandles` | The `EditorAddition` and `DocumentViewAddition` an application hands to `DocumentEditorOptions.additions`: its commands as a toolbar group, and on the editor's view the handles |
| `MenuHost` | Where a context menu shows: `MenuHost.native`, the page's own popup, by default, `MenuHost.withIcons` with the drawings of an icon set; an application may pass its own, a menu of its UI library, to `BrowserHandles` |

Nothing is written into the editor's DOM: the handles stand in a layer of `position: fixed` at the end of the page's
body (`data-ember-handles`), clipped to the part of the window the editor shows, drawn again after a change, a
layout, a scroll and a resize. A dragged handle shows the frame it makes as a dashed outline; letting go makes the
edit. The handles are buttons with names a screen reader reads, and every gesture has its keys
([`HandleKeys`](../ember-handles/README.md)); Shift+F10 and the menu key open the context menu at the picture or the
caret. A context menu shows where the spelling menu did not take the event; with Shift the right button gives the
browser's own menu, with its spelling suggestions. `--ember-handle` sets the handles' colour.

In an editor with an inspector ([`ember-browser-inspector`](../ember-browser-inspector/README.md)) the menus are short:
cut, copy and paste beside each other, the commands used most, and "Open in Inspector". An add-in's part has one too,
and text keeps the browser's own. `--ember-menu-panel`, `-ink`, `-line`, `-hover`, `-danger` and `-focus` set the
colours. A `MenuHost` of an application draws them once it overrides `showShort`; until then it gets their entries under
each other.

## Example

```scala
import ember.editor.browserhandles.BrowserHandles
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.page.PageViews
import ember.editor.pageactions.PageActions

DocumentEditor.mount(
  element,
  None,
  DocumentEditorOptions(
    pages = Some(PageViews.pages()),
    additions = Vector(PageActions, new BrowserHandles())
  )
)
```

## Installation

Available from 3.5.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-browser-handles" % "3.7.0"
```
