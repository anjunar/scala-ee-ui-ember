# Moving from scala-ee-ui-ember 3.7 to 3.8

3.8 is not released yet; this guide grows with `master`. So far it breaks nothing an application calls: code that
compiles against 3.7 compiles against 3.8.

## 1. What an application gets

**The editor names its member as every other field does.** In a form over a model `editor` takes a selector, in the
browser (`ember-control`) and on JavaFX (`ember-fx-control`), as `input(_.title)` of Scala EE UI does:

```scala
form(post) {
  input(_.title) {}
  editor(_.content) { basePlugin(); headingPlugin() }
}
```

A member the model does not have was found when the page was shown and is a compile error now, and so is a member that
holds no text:

```
value contnt is not a member of BlogPost
An editor's value is Markdown text: it edits a member that holds String or Option[String], not Long.
```

**A server on the JVM renders the editor.** The ten modules of the browser's view (`ember-ui`, `ember-browser`,
`ember-browser-decoration`, `ember-browser-support`, `ember-code-highlighting`, `ember-clipboard`, `ember-forms`,
`ember-standard`, `ember-toolbar` and `ember-control`) have a JVM row, on Scala EE UI 1.2. A page with an editor, read-only
or not, is rendered by a server on the JVM or in a native image with the markup Node.js writes, and the browser takes it
over. The page's sources are the same; the page's module gets a JVM row in the build:

```scala
libraryDependencies += "com.anjunar" %% "scala-ee-ui-ember-control" % "3.8.0"   // on both rows
```

## 2. What to change

Nothing has to change. `editor("content")` still binds by name, and stays for a form whose fields are not known at
compile time and for an editor without a form (`standalone = true`). In a form over a model, write
`editor(_.content)` instead: the name in the page, the binding and the server's messages for the field are the same.

* The braces after a selector have to be there: `editor(_.content) {}`.
* A selector names one member of the form's own model. The editor of a nested model stands in a `subForm`, whose model
  it then names.
* A member of a type of the application's own, with a `Converter` to `String`, cannot be edited: `input` finds such a
  converter, the editor does not. Before 3.8 it did not bind either.
