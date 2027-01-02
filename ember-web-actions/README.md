# scala-ee-ui-ember-web-actions

What an author does to a web page's layout: the ribbon's Layout tab, or the same as a toolbar's groups, with the dialogs
of bands, grids and looks. The page itself is [`ember-web`](../ember-web/README.md)'s.

| | |
| --- | --- |
| sbt ID | `ember-web-actions` (JVM row `ember-web-actionsJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-web-actions` |
| Platforms | Scala.js (`_sjs1_3`) and JVM (`_3`) |
| Scala package | `ember.editor.webactions` |
| Production dependencies | `scala-ee-ui-ember-web`, `-actions`, `-ribbon-core`, `-toolbar-core` |

## Use

```scala
DocumentEditorOptions(
  view = DocumentViewOption.FlowOnly,
  profile = new DocumentProfile(additions = Vector(WebProfile.addition(options))),
  additions = Vector(new WebAddition(), EditorRibbon.addition())
)
```

## What an author sees

| Group | Items |
| --- | --- |
| Bands | New band, Band… (part of the page, width, height, spaces, background), move up, move down, delete |
| Grid | Insert grid, Grid… (a table as a grid, the columns' shares, the gaps, the cells' colour, space, corners and shadow) |
| Look | Look… (corners, shadow, width, links as buttons, a heading that opens and closes) |
| Structure | Show structure: a frame with its name around every band, grid and cell |

The bands, the grids in them and their cells are the page's levels (`StructureAddition` of
[`ember-actions`](../ember-actions/README.md)): the document editor shows the way to the caret and frames the chosen one,
and the inspector has the fields of one level at a time: a paragraph's, a cell's, a grid's with its rows, columns and all
its cells, or a band's. A band is called by its style, else by its part of the page or its name for links, a grid by its
table style.

Lengths are shown in pixels; centimetres, inches and points are read too. `WebAddition(media)` says which addresses of
pictures a band takes. The words are in English and German (`WebText`); an application's own `ActionText` entries win.

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-web-actions" % "3.9.0"
```
