# Moving from scala-ee-ui-ember 3.6 to 3.7

3.7 adds an inspector to the document editor and breaks nothing an application calls: code that compiles against 3.6
compiles against 3.7. An application that does not add the inspector changes its version, and its editor works as before.

## 1. What an application gets

**The inspector.** `ember-browser-inspector` is a pane beside the document with every field and command of what is
selected: a table and its cells, a picture, a link, the text and its paragraph, a band and a grid of a web page, a region,
the settings of an add-in's part. A change shows at once and is one step of the history. On a narrow window the pane is a
sheet from below that leaves the selection in sight.

```scala
DocumentEditorOptions(
  additions = Vector(EditorRibbon.addition(), new BrowserHandles(), new BrowserInspector())
)
```

Its sections are headless: an `InspectorAddition` (`ember-actions`) names items of the editor and fields of their dialogs
by id. `WebActions` and `PageEditing` bring theirs, and an application can add its own, or hide what it does not want
(`InspectorOptions.withHidden`). An addition with a component of its own is an `InspectorPanelAddition`
(`ember-document-control`).

**Short context menus.** In an editor with an inspector a right click on a cell, a picture or a part shows the clipboard,
the commands used most and "Open in Inspector". Without an inspector the menus are the ones of 3.6, on JavaFX too.

**Up and down for a region.** `RegionCommands.Move` moves the region at the caret past its neighbour; the ribbon's group
and the inspector have it as `region-up` and `region-down`.

**The background of a cell** is a field of the table's properties now, in the dialog as in the inspector.

## 2. Modules and dependencies

New, as `com.anjunar:scala-ee-ui-ember-browser-inspector`, for Scala.js. No other module links it.

## 3. What to look at in an application that adds the inspector

* **The settings of a part** stand in the pane and no dialog opens. A form is told `PartForm.placed()` and not `shown()`:
  it may load what it needs, but not take the focus. A form that opens a window itself, or an application that opens its
  own (`PartWindows`), answers `true` in `PartWindows.takes`: the pane then has a button that opens the window as before.
* **A `MenuHost` of an application** gets the short menus as entries under each other. With `showShort` it can draw their
  row and their drawings.
* **Words.** The labels of the inspector are in the languages of `ember-languages`; an application with a language of its
  own finds the keys in `InspectorText`.
* **The pane takes room** beside the document: 20rem, or `--ember-inspector-width`, down to 18rem where a sheet of paper
  needs it. Where the document would have less than 28rem for flowing text or the sheet's width for pages, or where the
  pane of a review or of an add-in takes that room, the inspector is the sheet from below and opens on demand.

## 4. Documents

Nothing changes in documents.

## 5. API

TASTy-MiMa compared the artifacts of 3.6.0 with 3.7.0: see [RELEASE-3.7.0.md](RELEASE-3.7.0.md).
