# scala-ee-ui-ember-browser-inspector

The inspector of the browser's document editor ([`ember-document-control`](../ember-document-control/README.md)): a
pane beside the document with every field and command of what is selected. A table's cell shows its background, its
alignment and the height of its row; a picture its alternative text and its size; an add-in's part its settings. A
change shows in the document at once and is one step of the history. Where the document has no
room beside it, on a phone or with another pane open, it is a sheet from below.

| | |
| --- | --- |
| sbt ID | `ember-browser-inspector` (JVM row `ember-browser-inspectorJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-browser-inspector` |
| Platforms | Scala.js (`_sjs1_3`); from 3.8 on also the JVM (`_3`), for a server that renders the page |
| Scala package | `ember.editor.browserinspector` |
| Production dependencies | `scala-ee-ui-ember-document-control`, `-actions`, `-ribbon-core`, `-toolbar-core`, `-browser`, `-input`, `-core` |

## Overview

| Type | Role |
| --- | --- |
| `BrowserInspector` | The addition an application hands to `DocumentEditorOptions.additions`, with its command `inspector` for a ribbon or a toolbar |
| `InspectorPane` | The pane as the editor has it: `DocumentEditor.inspector`, to show it, to close it and to ask whether it is shown |
| `InspectorOptions` (`ember-actions`) | What an application chooses: the sections every document has, what is left out, the drawings, the theme, what is remembered |
| `InspectorAddition` (`ember-actions`) | An addition that brings sections: `WebActions` has those of bands and grids, `PageEditing` those of a region |
| `InspectorPanelAddition` (`ember-document-control`) | An addition with a component of its own for the pane, as the settings of a part |

A section names items of the editor and fields of their dialogs by id, as a tab of the ribbon does
([`InspectorSection`](../ember-actions/README.md)). So a command is written once: the toolbar, the ribbon, a context menu
and the inspector run the same item. A section for which the editor has no item is left out,
and a button that two open sections name stands in the upper one.

What is typed is taken over with Enter, with Tab and when the author goes on; a value the document does not take stays
in its field with the reason below it, and Escape brings the document's value back. Undo in a field takes back what is
typed there, and then the document's last change. `Alt+Enter` goes from the document into the pane, `Escape` back.

**With an inspector, two things change in an editor.** The settings of an add-in's part stand in the pane and not in a
dialog ([`ember-browser-addin`](../ember-browser-addin/README.md)). The context menus of
[`ember-browser-handles`](../ember-browser-handles/README.md) are short: the clipboard, the commands used most, and
"Open in Inspector". Without one both are as before.

## Example

```scala
import ember.editor.actions.InspectorOptions
import ember.editor.browserhandles.BrowserHandles
import ember.editor.browserinspector.BrowserInspector
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.icons.EmberIcons
import ember.editor.ribbon.EditorRibbon

DocumentEditor.mount(
  element,
  None,
  DocumentEditorOptions(
    additions = Vector(
      EditorRibbon.addition(),
      new BrowserHandles(),
      new BrowserInspector(
        InspectorOptions()
          .withIcons(EmberIcons)
          .withHidden("table-indent")
      )
    )
  )
)
```

A section of an application's own, over items it has:

```scala
import ember.editor.actions.*

object ShopActions extends InspectorAddition:
  def inspector(parts: EditorParts): InspectorFragment =
    new InspectorFragment().withSections(
      InspectorSection("shop", "Shop", InspectorOrder.Around)(
        InspectorLine.buttons("shop-insert-offer")
      ).showing(parts.session.selection.nonEmpty)
    )
```

## Styles

The module writes its stylesheet into the page's head, first, so that a page's own rules win. A page whose content
security policy refuses that links `ember-inspector.css` with the id `ember-inspector-styles`. The colours are custom
properties on `.ember-inspector`, with the names the ribbon has: `--ember-inspector-panel`, `-ink`, `-muted`, `-line`,
`-hover`, `-accent`, `-accent-soft`, `-accent-line`, `-field`, `-field-line`, `-disabled`, `-danger`. On the editor's
element `--ember-inspector-width` sets the width of the pane.

Without an `IconSet` a button shows the name of its icon in a font of ligatures (`material-icons`), as the ribbon does;
`EmberIcons` of [`ember-icons`](../ember-icons/README.md) has the drawings.

## Installation

Available from 3.7.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-browser-inspector" % "3.8.0"
```
