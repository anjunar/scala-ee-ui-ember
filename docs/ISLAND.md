# The page editor as an island

`ember-island` puts Ember's editor for web pages into a page of an application as one field of its form: the ribbon,
the bands and grids, the parts of add-ins, the inspector, the regions and the pictures. The editor runs in the browser,
as a program of its own. The page may run there too, or on a server with
[Scala EE Remote](https://github.com/anjunar/scala-ee-remote): it has the add-ins, the data and the rules, and no line
of Scala.js.

| Half | Module | Runs |
| --- | --- | --- |
| The page's: `PageEditor`, a component | [`ember-island`](../ember-island/README.md) | where the page runs, on the JVM or in the browser |
| The editor's: the program in the element `<ember-page-editor>` | [`ember-island-client`](../ember-island-client/README.md) | in the browser |

The two know nothing of each other but the element: its value, its properties and its events. Between them they use only
what every island of Scala EE UI has (`IslandInput`, `Island.give`, `IslandElement`), so that nothing here depends on
Scala EE Remote.

The small editor, a form field whose value is Markdown, has an island of its own ([MARKDOWN-ISLAND.md](MARKDOWN-ISLAND.md)).

## 1. A page with an editor

```scala
libraryDependencies += "com.anjunar" %% "scala-ee-ui-ember-island" % "3.9.0"
```

```scala
// What may stand in the site's documents: one value for the editor, the check and the visitors' page.
val format    = PageFormat()
val documents = PageDocuments(format, addIns.profile)

@reflect final class PageForm {
  val content: Property[String] = Property("")
}

form(page) {
  val editor = pageEditor(_.content, format, addIns, PageEditorOptions(label = "Page", language = "de"), code*) {}
  button("Save") { buttonType("submit") }
  on("submit", EventRule.prevent) { _ =>
    editor.document.get match
      case Right(document) => pages.save(id, documents.write(document))
      case Left(problem)   => message.set(problem)
  }
}
```

`addIns` are the `BrowserAddIns` the visitors' pages are made with. `code` is what the browser needs. The JAR for the JVM
has the program and its style sheet beside `PageEditor`; an application serves them, compressed and with a name that
changes with their content, and puts them into the page's head:

```scala
val program = classOf[PageEditor].getResourceAsStream(PageEditor.Program) // page-editor.js
val styles  = classOf[PageEditor].getResourceAsStream(PageEditor.Styles)  // page-editor.css

val code = Seq(HeadEntry.module("/assets/page-editor-3f2a.js"), HeadEntry.styleSheet("/assets/page-editor-9b1c.css"))
```

The program is one file of 3.2 MB, 0.9 MB with gzip. It is there for authors only: a page without the editor does not
load it. A content security policy needs nothing beside `script-src` and `style-src` for these two addresses.

`pageEditor` also binds by name (`pageEditor("content", …)`), and with `standalone = true` it belongs to no form: its
value is then `editor.control.value`. **Put it outside of the page's `form` element where a part has a form of its own**,
such as one to write to the site: HTML has no form in a form.

## 2. The value, and who may be believed

The value of the field is the document as Ember's JSON, and empty as long as nothing has been written. It comes from a
browser, as that of every field does, so the page takes it for a document only after it has read it:

* `editor.document` is that: `Right` with the document, or `Left` with what is wrong. A document with a node, a mark or a
  property that the `PageFormat` does not have is refused, and so is one larger than `PageDocuments.Limits` (2 million
  characters, 20,000 nodes).
* The settings of a part are read and checked by the part, on the page's side. The browser gets what is wrong as text.
* A command runs only while its `enabled` says so, and a choice takes only one of its values, whatever the browser asks
  for.

Who may save what is the application's, as ever. What an editor stores is the application's to check once more where it
matters, for example that an author of `PageWriting.Content` has left the layout alone.

The program reads the document that it is given, shows it, and gives it back without anything of its own. A document it
only shows comes back as it was.

**The stored format is that of 3.7.** Ember 3.7.0 reads what 3.8 and the island store (section 7).

## 3. The parts of add-ins

A part is a component of the page (`PartView.show`), the same one that visitors see. The page makes it in a hidden
element beside the island, and the editor shows what it looks like at its place in the document, also when it changes by
itself. So a part may use everything the page has, a database or the request, and no part needs code for the browser.

| A part's form | Where an author sees it |
| --- | --- |
| `PartForm.fields`, `PartForm.loading` | In the inspector, beside the document. The fields go to the browser as data, their values come back, and the part says what is wrong |
| any other `PartForm` | In a window of the page, which `PageEditorOptions.windows` opens; without one there is a plain one with two buttons |
| none | The inspector has the part's commands only |

What an author cannot do in the editor is to use a part: what is shown there is its look. An application whose parts need
code of their own in the editor links a program of its own with `ember-island-client`
([README](../ember-island-client/README.md)).

`BrowserAddIns.loaded` is for pages that are shown once. A part in the editor loads what it shows by itself, as any
component does.

## 4. What a page adds

`PageEditorOptions` has the page's words and tools.

| Option | |
| --- | --- |
| `label`, `language`, `contentLanguage` | What the document is called, the language of the tools (`de`, `en`) and that of the text |
| `surface` | Classes of the element with the document, so that the site's style sheet reaches it as it does on the site. The tools show the font, the size, bold and italics that the words have there |
| `look` | The custom properties of the site's colours: the editor offers them, and the page wears them. Nothing of it gets into the document |
| `writing` | `PageWriting.Content` locks the layout: an author changes the text of the regions only |
| `pictures` | The address that takes a picture an author chose: a `POST` with its bytes, its `Content-Type` and its name in `X-File-Name` (percent-encoded), sent with the cookies of the page. It answers with the address for the document, as text; any status that is no success refuses it |
| `fields` | What the records have that the page is written for: an author puts them into the text as merge fields |
| `tabs`, `groups` | Buttons of the page's in the ribbon, in tabs of its own or in one of the editor's |
| `sections` | What the inspector shows of the page's own while a part is selected, before or behind its settings: buttons, choices, and commands of the editor by their ids |
| `windows` | The page's windows, for settings that are no plain fields |
| `theme` | The colours of the tools: light, dark, or as the system has them |

```scala
val scope = Property("all")
val undone = Property(false)

PageEditorOptions(
  tabs = Vector(PageTab("site", "Website", Vector(PageGroup("site.page", "Page", "page", Vector(
    PageCommand("site.publish", "Publish", "check", enabled = undone)(() => publish(editor.document.get))
  ))))),
  sections = Vector(PageSection("site.scope", "Holds for", Vector(
    PageChoice("site.for", "Devices", Vector("all" -> "All devices", "one" -> "This device"), scope)(scope.set)
  ), above = true))
)
```

A web page's editor shows what the page is made of: the way to the caret in the status bar, a frame around the band, grid
or cell that is chosen there, with Escape or in the inspector, and "Show structure" for all of them. Whether that is on
stays when the editor is built again, as the open tab and the folded sections do. The lengths of such a page are pixels.

`enabled`, `on`, `value` and `shown` are properties: the ribbon follows them. A command runs on the page with the
document as it was when the author used it, `editor.document` and `editor.selection`. Saving and publishing are such
commands, or buttons of the page outside of the editor; the editor knows neither.

`editor.options.set(…)` changes everything of this while the page is open. Another theme stays in the editor that is
there. Anything else makes a new one, with the document as it is and the cursor where it was.

## 5. What a page can do in the document

The page does not write into the document while an author does: it says what is to happen, and the editor does it as one
step of its history.

| | |
| --- | --- |
| `insert(piece)` | A `WebPiece`, bands with their regions, behind what the author is in |
| `insertField(name)` | A merge field at the cursor |
| `change(part, payload)` | Other settings for a part |
| `goTo(region)` | Shows a region and puts the cursor into it |
| `toDevice(region)`, `toContent(part)` | Makes the part of a region one of this layout only, and content again |
| `announce(text)` | Says something where the editor says why something cannot be done |

Another value for the field, such as another page's document, takes the place of the one before.

`editor.part` and `editor.region` say what the author is in, and `editor.problem` why the browser cannot show the
document, if it cannot.

## 6. When the page runs on a server

* **Typing** goes to the page at a pause of half a second, and with everything else an author does. Scala EE Remote sends
  what has changed, not the document.
* **A settings form** answers over the network. The editor goes on while it waits, also if the author has gone to another
  part or into the text by then: the settings reach the part they were asked for.
* **A connection that was cut, a page that was built again**: the author writes on. The page gets the document as it is
  as soon as it is there again, what was asked and not answered is asked again, and an order the editor has not seen is
  still there. An open window of the page's is gone with the page that had it.
* **Memory**: the page has the document twice, as JSON and as a tree, and its parts as components.

Tried with the version of Scala EE Remote the island was built for, in Chromium: a document of 416,000 characters opened
in 1.3 seconds, and a key took 44 ms at the median.

## 7. The same document for visitors

`documents` also shows a page to visitors. Every view module has a row for the JVM from 3.8 on, so a server on the JVM
writes the markup that Ember wrote in the browser and on Node.js until now, character by character:

```scala
documents.read(json).map(page => DocumentView.renderToHtml(page, DocumentViews.of(documents.profile)))
```

That is text. In a page of components, `DocumentView.show` makes the same document a part of that page, and the parts of
add-ins are components of it that go on living, with the contexts and the events of the page:

```scala
documents.read(json).foreach(page => DocumentView.show(page, this, DocumentViews.of(documents.profile)))
```

One `PageDocuments` serves all requests: threads may read, write and render with it at the same time. `pictures` of
`PageDocuments(format, parts, pictures)` names the sizes that the site has of a picture.

**What this rests on.** `EveryPageSpec` has four pages with every node, mark and property of the format. Their JSON and
their HTML were written by the published Ember 3.7.0 ([`tools/ember-3.7`](../tools/ember-3.7/build.sbt)), and 3.8 has to write the
same, on the JVM and on Scala.js. The same tool says whether 3.7.0 reads documents that are given to it.

## 8. What crosses

Properties the page gives, each a text (JSON, but for the theme):

| Property | |
| --- | --- |
| `value`, `readOnly`, `disabled` | As any field's |
| `setup` | What the editor is made with: format, words, tools, and the catalogue of the parts with what each starts with |
| `theme` | `light`, `dark` or `auto` |
| `states` | How the page's own commands are now |
| `form`, `answer` | The fields for the settings of the selected part, and what the page says to their values |
| `orders` | What is to happen in the document. An order stays there until the editor has said that it has seen it |

Events the editor tells: `input`, `change`, `focus` and `blur` as any field; `parts` (the document has other parts),
`place`, `settings`, `window`, `command`, `done`, `failed`, each with JSON in `detail`.

The names and the JSON are private to the two modules, which are released together: serve the program of the version the
page has.
