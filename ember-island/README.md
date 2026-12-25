# scala-ee-ui-ember-island

Ember's editor for web pages as a field of a page: a component on the side of the page, which may run on a server, and
an element in the browser that [`ember-island-client`](../ember-island-client/README.md)'s program fills. How to use the
two is in [docs/ISLAND.md](../docs/ISLAND.md).

| | |
| --- | --- |
| sbt ID | `ember-island` (JVM row `ember-islandJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-island` |
| Platforms | Scala.js (`_sjs1_3`) and JVM (`_3`) |
| Scala package | `ember.editor.island` |
| Production dependencies | `scala-ee-ui-ember-core`, `-json`, `-html`, `-addin`, `-browser-addin`, `-document-formats`, `-toolbar-core`, `-ribbon-core`, `-actions`, `-field`, `-sdt`, `-web`, `-ui`; `scala-ee-ui-browser-forms` |

## Overview

| | |
| --- | --- |
| `PageFormat` | What may stand in the documents, as data: bands and grids, merge fields, regions. Both halves make their profile of it |
| `PageDocuments` | The documents of a format: read and checked, written, and an empty one to begin with. One for all requests |
| `PageEditor`, `pageEditor(_.content, …)` | The field. It has the document, the selected part and its region, and says what is to happen in the document |
| `PageEditorOptions` | The page's words and tools: languages, the site's classes and colours, record fields, commands, sections of the inspector, windows, the address for pictures |
| `PageEditor.Program`, `PageEditor.Styles` | The resources beside the class in the JAR for the JVM: the program and its style sheet |

The page has the add-ins. Their parts are components of it in a hidden element, whose look the editor shows at the
places of the parts; their settings are read and checked by the part, on the page's side.

The JAR for the JVM carries the program of `ember-island-client` with the ribbon's icons, which are Google's Material
Symbols under the Apache License 2.0 (`META-INF/licenses`).

## Tests

`ember-islandJVM/test` and `ember-island/test`: what the two halves say to each other, the page's half without a browser,
and `EveryPageSpec`, four pages with every node, mark and property whose JSON and HTML are those of Ember 3.7.0
([`tools/ember-3.7`](../tools/ember-3.7/build.sbt)). On the JVM also many readers at once.

`ember-integration/browser/test/island.spec.mjs`: both halves in a browser, as two programs.

## Related modules

- [`ember-island-client`](../ember-island-client/README.md) — the editor's half.
- [`ember-browser-addin`](../ember-browser-addin/README.md) — the add-ins and their parts as components.
- [`ember-web`](../ember-web/README.md), [`ember-sdt`](../ember-sdt/README.md) — bands and grids, and the regions of a page.
- [`ember-control`](../ember-control/README.md) — the small editor with Markdown as its value.

Available from 3.8.0:

```scala
libraryDependencies += "com.anjunar" %% "scala-ee-ui-ember-island" % "3.9.0"
```
