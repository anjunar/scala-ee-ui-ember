# Moving from scala-ee-ui-ember 4.0 to 4.1

4.1 breaks nothing an application calls: code that compiles against 4.0 compiles against 4.1, and an application changes
its version only. It is built on what 4.0 is built on, and needs Scala EE UI 2.0.

## 1. What an application gets

**The page editor shows what a page is made of.** A web page is bands, grids in them, cells, and grids in those again.
Until now the editor knew the text at the caret and the innermost grid. Now:

* The status bar shows the way to the caret, such as "Band · Main content › Grid › Cell 2 › Paragraph". A click on a step
  chooses that level, and Escape goes one level out. `Delete` takes a chosen grid or band away, and what is typed still
  goes to the caret.
* The chosen level has a frame with its name, and its parts have thin ones.
* **Show structure**, in the status bar and on the ribbon's Layout tab, frames every level of the page, empty cells too. A
  click on a name chooses its level. It stays on when a site opens another editor in the same browser page, for the other
  device or language.
* The inspector is about the chosen level alone: a grid's fields for a grid, a band's for a band. Buttons above them change
  the level.
* A web page is measured in pixels. Documents on sheets of paper keep centimetres, inches and points.

Frames follow when something else on the page moves the document, such as a picture that is loaded or a pane that opens.

## 2. What to change

Nothing. What an addition brings to the inspector of a web page may say which levels it is about:
`InspectorSection.at(LevelKind.Grid)` in `ember-actions`. A section that says nothing belongs to the content, as the
paragraph's do.

The colour of the frames is `--ember-handle`, as it is that of a picture's handles. Without it they are blue, and lighter on
a page whose `color-scheme` is dark. The status bar of the island takes the page's own `Canvas` and `CanvasText`, and stays
at the bottom of the window.

## 3. What is stored

The format of the stored JSON is that of 4.0, in both directions. Which level is chosen is no part of a document.

## 4. API

New are `PageLevels` and `LevelCommands` (`ember-web`), `StructureAddition`, `DocumentStructure` and `LevelKind`
(`ember-actions`), and `structure`, `chooseLevel` and `outlineStructure` of `DocumentEditor` (`ember-document-control`).
MiMa compared the artifacts of 4.0.0 with 4.1.0: see [RELEASE-4.1.0.md](RELEASE-4.1.0.md).
