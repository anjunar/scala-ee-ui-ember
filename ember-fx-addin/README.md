# scala-ee-ui-ember-fx-addin

The parts of add-ins ([`ember-addin`](../ember-addin/README.md)) in the JavaFX document editor
([`ember-fx-document-control`](../ember-fx-document-control/README.md)): a placeholder with the part's name and its
words, or a view of its own where an add-in has one for JavaFX.

| | |
| --- | --- |
| sbt ID | `ember-fx-addin` |
| Artifact | `com.anjunar:scala-ee-ui-ember-fx-addin` |
| Platforms | JVM (`_3`), JavaFX 25 |
| Scala package | `ember.editor.fxaddin` |
| Production dependencies | `scala-ee-ui-ember-addin`, `-fx`, `-fx-document-control`, `-document-formats`, `-core` |

## Overview

| Type | Role |
| --- | --- |
| `FxAddIns` | The add-ins of an application: `profile` for its documents, and itself the addition an `FxDocumentEditor` gets |
| `FxPartView[S]` | How a part looks with its settings, as a JavaFX node |

A part is one unit here as in the browser: it is selected, copied, moved and deleted like a picture, and a file
written by the JavaFX editor holds it as it was read. A part that is unknown, switched off (`AddInFilter`) or has
settings that cannot be read is a placeholder too, whatever view it has.

The catalogue, the settings dialog and the panes are the browser's
([`ember-browser-addin`](../ember-browser-addin/README.md)). An application that inserts or changes parts here uses
the commands of `AddInCommands`.

## Example

```scala
import ember.editor.addin.AddInRegistry
import ember.editor.document.DocumentProfile
import ember.editor.fxaddin.FxAddIns
import ember.editor.fxdocumentcontrol.{FxDocumentEditor, FxDocumentEditorOptions}

val addIns = FxAddIns(AddInRegistry(ShopAddIn))

FxDocumentEditor.create(
  Some(json),
  FxDocumentEditorOptions(
    profile = new DocumentProfile(additions = Vector(addIns.profile)),
    additions = Vector(addIns)
  )
)
```

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %% "scala-ee-ui-ember-fx-addin" % "3.8.0"
```
