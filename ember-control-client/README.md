# scala-ee-ui-ember-control-client

The program in the element beside an [`Editor`](../ember-control/README.md) with an `EditorProgram`: the same control once
more, in the browser, set up as the page says, over the Markdown that is the element's value
([docs/MARKDOWN-ISLAND.md](../docs/MARKDOWN-ISLAND.md)).

| | |
| --- | --- |
| sbt ID | `ember-control-client` |
| Artifact | `com.anjunar:scala-ee-ui-ember-control-client` |
| Platforms | Scala.js (`_sjs1_3`) |
| Scala package | `ember.editor.control.client` |
| Production dependencies | `scala-ee-ui-ember-control`, `-icons` |

## Most applications do not need this module

The program is linked and in the JAR of `ember-control` for the JVM. The module is for an application that has a program of
its own on its pages and wants one file instead of two:

```scala
import ember.editor.control.client.MarkdownIsland

@main def program(): Unit = MarkdownIsland.define()
```

## How it is made

| | |
| --- | --- |
| `MarkdownIsland` | The element: takes the place of the text area, makes the editor of what the page gives, and tells the page what is new to it |
| `MarkdownBox` | One editor in the element, an `Editor` with the page's plug-ins, tools and words |
| `AuthorsPlace` | Where the author is, as a text: view, cursor and selection survive a page that is built again |
| `ModalWindows` | The dialogs of the control as `dialog` elements |
| `PostedPictures` | Sends the pictures of an author to the application |

`ember-control-client/fullLinkJS` links it with Closure into `target/ember-markdown-editor/main.js`, as one classic
script. [`markdown-editor.css`](src/main/css/markdown-editor.css) is its one style sheet.

## Tests

`sbt --server "ember-control-client/test"`, and `ember-integration/browser/test/markdown-island.spec.mjs` with the program
as it is linked for the JAR.

Available from 3.8.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-control-client" % "3.8.0"
```
