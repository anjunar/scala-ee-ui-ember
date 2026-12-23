# scala-ee-ui-ember-browser-addin

Add-ins in the browser and on a server that renders for it: the parts of [`ember-addin`](../ember-addin/README.md) as
components of Scala EE UI, and for the document editor
([`ember-document-control`](../ember-document-control/README.md)) their catalogue, their settings, a frame around the
selected part and panes beside the document.

| | |
| --- | --- |
| sbt ID | `ember-browser-addin` (JVM row `ember-browser-addinJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-browser-addin` |
| Platforms | Scala.js (`_sjs1_3`); from 3.8 on also the JVM (`_3`), for a server that renders the page |
| Scala package | `ember.editor.browseraddin` |
| Production dependencies | `scala-ee-ui-ember-addin`, `-document-control`, `-document`, `-page`, `-browser`, `-ui`, `-toolbar`, `-actions`, `-ribbon-core`, `-toolbar-core` |

## Overview

| Type | Role |
| --- | --- |
| `BrowserAddIn` | What an add-in shows: the views of its parts, its ribbon, its panes. Beside the `AddIn`, which has no view |
| `PartView[S]` | How a part looks with its settings, as a component, and the form that sets them |
| `PartContext` | Where a part is shown: editor or page, its node, the document. The language, the device and services come from the component tree |
| `PartForm[S]` | The form of the settings: any component, or plain fields with `PartForm.fields`, `PartForm.loading` where a field offers something to be loaded first |
| `PartWindows`, `PartSettings` | The application's own windows for the settings, `addIns.editing(windows)`: a form that opens a window itself, to crop a picture in, cannot stand in the editor's modal dialog |
| `PaneType`, `PaneContext` | A pane beside the document, and what it can do there: insert, change, see the selected part |
| `BrowserAddIns` | The add-ins of an application: `profile` for its documents, `editing` for its editor |
| `PartContexts` | The contexts of an add-in's own contextual ribbon tabs |

A part is the same component in the editor, on a page a server renders and on the page in the browser that takes it
over. In the editor its element is one unit for the caret and what is in it is `inert`: a click selects the part and
presses no button of it. A part that throws while it is built leaves its element empty and is told to the tree's error
handler; the page goes on.

Readers see the parts that the application offers (`AddInFilter`) and has a view for. For any other a page has an empty,
hidden element, and the editor a placeholder with the part's name and its words, so nothing of a document is lost.

In the editor a part is inserted from the gallery under Insert; one whose settings are incomplete (`PartType.check`)
asks for them at once. A click selects it, a double click or Enter opens its settings, Delete removes it. Every change
is one step of the history.

In an editor with an inspector ([`ember-browser-inspector`](../ember-browser-inspector/README.md)) the same form stands in
its pane as soon as a part is selected, and no dialog opens: a choice is taken over at once, a text with Enter, Tab or
when the author goes on, and what the part refuses stays in the form with the reason below it. A form hears
`PartForm.placed()` there and not `shown()`: it must not take the focus. An application whose window does more than show
a form says so with `PartWindows.takes`; its settings keep opening in that window, from a button in the pane.

## Example

```scala
import ember.editor.browseraddin.*
import ember.editor.document.{DocumentProfile, DocumentViews}
import ember.editor.documentcontrol.{DocumentEditor, DocumentEditorOptions}
import ember.editor.toolbar.{FormField, FormSection}

object ShopViews extends BrowserAddIn:
  def addIn = ShopAddIn
  val views = Vector(ProductListView)

object ProductListView extends PartView[Products]:
  val part = ShopAddIn.ProductList

  def show(settings: Products, context: PartContext) = new ProductList(settings.category, settings.limit)

  override def form(settings: Products, context: PartContext) = Some(
    PartForm.fields[Products](
      FormSection("", Vector(FormField.Text("category", "Category", settings.category)))
    )(values => Right(settings.copy(category = values("category"))))
  )

val addIns  = BrowserAddIns(ShopViews)
val profile = new DocumentProfile(additions = Vector(addIns.profile))

// A page, inside a component of the application.
DocumentView.show(document, this, DocumentViews.of(profile))

// The editor, for a component of the application: the parts, the forms and the panes are in its tree.
DocumentEditor.mountFor(
  this,
  element,
  Some(json),
  DocumentEditorOptions(profile = profile, additions = Vector(addIns.editing, EditorRibbon.addition()))
)
```

The editor's stylesheet is installed by the module, or linked by the page as `ember-addin.css` with the id
`ember-addin-styles`, where a content security policy refuses styles written by scripts. `--ember-handle` sets the
colour of the frame and `--ember-part-pane-width` the width of a pane. The dialog of the settings wears the classes of
the editor's own dialogs (`ember-toolbar.css`).

## Installation

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-browser-addin" % "3.8.0"
```
