# Moving from scala-ee-ui-ember 3.7 to 3.8

3.8 breaks nothing an application calls: code that compiles against 3.7 compiles against 3.8. It needs Scala EE UI 1.3,
and what it stores can be read by 3.7 (section 3).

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

**A server on the JVM renders every view.** All modules that render with Scala EE UI have a JVM row: those of the Markdown
editor (`ember-ui`, `-browser`, `-browser-decoration`, `-browser-support`, `-code-highlighting`, `-clipboard`, `-forms`,
`-standard`, `-toolbar`, `-control`) and those of the document editor and of web pages (`-document`,
`-document-control`, `-page`, `-ribbon`, `-browser-addin`, `-browser-sdt`, `-browser-inspector`, `-browser-handles`,
`-browser-review`, and in `-addin-cdi` the `BrowserAddIns`). The sources are the same; the page's module gets a JVM row in
the build:

```scala
libraryDependencies += "com.anjunar" %% "scala-ee-ui-ember-control" % "3.8.0"   // on both rows
```

* A page with the Markdown editor, read-only or not, is rendered by a server on the JVM or in a native image with the
  markup Node.js writes, and the browser takes it over.
* A document of the Word profile, or one that is a web page, is written on the JVM as Ember wrote it in the browser and on
  Node.js until now, character by character, with the parts of add-ins as components (`DocumentView.renderToHtml`).
* `DocumentView.show` makes a document a part of a page of components, without a session.
* One profile serves all requests. Threads may render different documents with it at the same time.

**The editor for web pages is an island of a page that may run on a server.** `pageEditor(_.content, …)` of the new module
`ember-island` is a field of the page's form, and the editor behind it a program of its own in the browser. The page has
the add-ins, whose parts and forms need no Scala.js any more. [ISLAND.md](ISLAND.md) has the whole of it.

**The Markdown editor is an island, too.** `editor(_.content) { editorProgram = program; … }` has the browser show the control
with a program of its own (1.9 MB, 0.52 MB with gzip) on a page that runs on a server. Everything else in the page's code
stays, and without the program there is the text area. [MARKDOWN-ISLAND.md](MARKDOWN-ISLAND.md) has the whole of it.

**A text for its readers needs no editor.** `markdownText(offer.description) {}` shows Markdown as plain HTML, on a server and
in the browser, with the checks of the control.

**A text cannot hold up the page that shows it.** Up to 3.7 a visitor could write Markdown whose reading took minutes, a
heading with some thousand blanks in it for example, or on the JVM more stack than a thread has. Now the time grows with the
length, for the control, for the view of its readers and for the parser (`ember-markdown`). How long a text may be is still
the application's to say, with a check of its model.

**The control's words are there in German** (`EditorTranslations`, in `ember-control-core`), its toolbar takes drawings in
place of an icon font (`EditorToolbar(…, icons = EmberIcons)`), and a policy for pictures may be an expression
(`MediaUrlPolicy.matching`).

**A form of plain fields says what it is made of.** What `PartForm.fields` and `PartForm.loading` make is a `FieldsForm`
(`case form: FieldsForm[?] =>`), whose sections and whose reading of values are data. `PartSettings.take` takes settings that were read in another way than from
the form's component.

**The editors run where nobody may write styles into a page.** Under a content security policy without `'unsafe-inline'`
for styles, an application links the sheets of the editor it shows, each with the id by which the editor finds it, and the
editor writes none itself. To those of the ribbon and the inspector come four more, files of their modules' JARs:

| File | Module | `id` of the link |
| --- | --- | --- |
| `ember-labels.css` | `ember-document` | `ember-label-styles` |
| `ember-addin.css` | `ember-browser-addin` | `ember-addin-styles` |
| `ember-regions.css` | `ember-browser-sdt` | `ember-region-styles` |
| `ember-context-menu.css` | `ember-browser-handles` | `ember-context-menu-styles` |

Rules that change while an editor runs, such as those of the selected cells, are then in a sheet the program makes. The
island of a page has all of them in its one file.

## 2. What to change

Scala EE UI has to be 1.3 or later. Nothing else has to change. `editor("content")` still binds by name, and stays for a form whose fields are not known at
compile time and for an editor without a form (`standalone = true`). In a form over a model, write
`editor(_.content)` instead: the name in the page, the binding and the server's messages for the field are the same.

* The braces after a selector have to be there: `editor(_.content) {}`.
* A selector names one member of the form's own model. The editor of a nested model stands in a `subForm`, whose model
  it then names.
* `editable = …` in the block of an `editor` that stands in a form now holds. The form had overruled it before, unlike that
  of any other field. An editor whose block says so and that could be written in all the same is read-only from 3.8 on.
* A read-only text on a server has nested lists as nested lists, and the text area of a page that stays on a server gives
  its text to the page. Before 3.8 the lists were flat, and the area was only for a form that is sent as it is.
* A window of the editor's, such as the one for a link, does not send the form around the editor any more.
* A member of a type of the application's own, with a `Converter` to `String`, cannot be edited: `input` finds such a
  converter, the editor does not. Before 3.8 it did not bind either.

## 3. What is stored

The format of the stored JSON is that of 3.7, in both directions. Four pages with every node, mark and property of a page
of the web are written by 3.8 as the published 3.7.0 writes them, and look the same (`EveryPageSpec` in `ember-island`). An
application may therefore go back to 3.7 with what its authors have stored since.

One error of earlier releases is gone. A document from DOCX with something that Ember only carries between its paragraphs
(`ForeignBlockNode`: a table or a text box the import does not map) was stored, and then no release could read it again:
the formatting of that block and the name of what it carries stood under the same key. 3.8 stores the formatting as
`blockFormat`, and reads what is stored already unless such a block had formatting of its own. 3.7 cannot read a document
with such a block, whoever stored it: that is the one thing that does not go back.

[`tools/ember-3.7`](../tools/ember-3.7/build.sbt) runs the published 3.7.0 and says whether it reads given documents.

## 4. API

TASTy-MiMa compared the artifacts of 3.7.0 with 3.8.0: see [RELEASE-3.8.0.md](RELEASE-3.8.0.md).
