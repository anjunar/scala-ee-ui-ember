# scala-ee-ui-ember-island-client

The program in the element of a [`PageEditor`](../ember-island/README.md): Ember's document editor over the document that
is the element's value, with the ribbon, the inspector, the handles, the add-ins and the regions, set up as the page says
([docs/ISLAND.md](../docs/ISLAND.md)).

| | |
| --- | --- |
| sbt ID | `ember-island-client` |
| Artifact | `com.anjunar:scala-ee-ui-ember-island-client` |
| Platforms | Scala.js (`_sjs1_3`) |
| Scala package | `ember.editor.island.client` |
| Production dependencies | `scala-ee-ui-ember-island`, `-document-control`, `-ribbon`, `-browser-inspector`, `-browser-handles`, `-browser-addin`, `-browser-sdt`, `-web-actions`, `-review`, `-icons` |

## Most applications do not need this module

The program is linked and in the JAR of `ember-island` for the JVM. The module is for an application whose parts need code
of their own in the editor: groups in the ribbon, panes, nodes of their own, a chart that is drawn there. It links a program with those add-ins and
serves it in the place of the other:

```scala
import ember.editor.island.client.PageIsland

@main def editor(): Unit = PageIsland.define(new ChartsAddIn())
```

A part whose add-in is given here is shown and set by it, in the browser. All others are the page's.

## How it is made

| | |
| --- | --- |
| `PageIsland` | The element: makes the editor of what the page gives, tells the page what the author does, carries out what the page wants |
| `PageParts` | The page's catalogue as add-ins of an editor. What has no code here is shown as the page shows it |
| `PagePreviews` | The page's components beside the element, copied to the places of the parts, again whenever one changes |
| `PageSettings`, `PageWindows` | The settings of a part as fields in the inspector, whose values the page reads; and those the page has a window for |
| `PageControls`, `PageTools`, `PageLook` | The page's commands and sections, the ribbon for a page of a site, the site's colours and fonts |
| `PageHead` | What the editor needs in the head of the document while it is open, put there and taken out again |

`ember-island-client/fullLinkJS` links it with Closure into `target/ember-page-editor/main.js`, as one classic script. Its
style sheets are Ember's own ones and [`page-editor.css`](src/main/css/page-editor.css), joined in the JAR as
`page-editor.css`.

## Tests

`ember-integration/browser/test/island.spec.mjs`, with the program as it is linked for the JAR.

Available from 3.8.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-island-client" % "3.9.0"
```
