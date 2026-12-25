# scala-ee-ui-ember-browser-sdt

A page's regions in the document editor: an author writes, places, hides, splits and joins them, sees which region the
caret is in, and is asked before one goes for good. The regions themselves, the rules that keep a page one while it is
edited and the commands are [`ember-sdt`](../ember-sdt/README.md)'s.

| | |
| --- | --- |
| sbt ID | `ember-browser-sdt` (JVM row `ember-browser-sdtJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-browser-sdt` |
| Platforms | Scala.js (`_sjs1_3`); from 3.8 on also the JVM (`_3`), for a server that renders the page |
| Scala package | `ember.editor.browsersdt` |
| Production dependencies | `scala-ee-ui-ember-sdt`, `-document-control`, `-page`, `-actions`, `-ribbon-core` |

## Use

```scala
val profile = new DocumentProfile(additions = Vector(PageEditing.profile))

for page <- Regions.compose(layout, content) yield
  DocumentEditor.mount(element, Some(json(page)), DocumentEditorOptions(
    view = DocumentViewOption.FlowOnly,
    profile = profile,
    additions = Vector(PageEditing, EditorRibbon.addition())
  ))
```

To save, take the page apart again: `Regions.split(editor.session.document)` answers the layout and the content, and
`Regions.changes` what the other layouts and languages have to follow.

## What an author sees

| | |
| --- | --- |
| Ribbon (Insert › Content) or toolbar | New content, place content, split, join with next, back to the other content, hide on this device, delete everywhere |
| The region with the caret | A frame in each place it stands, named by its first words; only where the layout places it |
| The rest | A line above it with its name, where the layout has more than the rest |
| A region whose place was deleted | A bar below the document: it is in the other content now; delete it on every device and in every language? |

A page whose layout is nothing but the rest shows none of this: it is written like any other document.

Nothing is drawn into the document's elements, so an author sees the page as its readers do. The frames stand in a layer
over it (`ViewLayer` in `ember-document-control`). `--ember-handle` is their colour.

The words are in English and German (`PageText`); an application's own `ActionText` entries win.

## Tests

`ember-integration/browser/test/regions.spec.mjs`, in three engines.

## Related modules

- [`ember-sdt`](../ember-sdt/README.md) — regions, the rules of a page, the commands.
- [`ember-browser-addin`](../ember-browser-addin/README.md) — the parts of add-ins, which may stand in a region.

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-browser-sdt" % "3.9.0"
```
