# The Markdown editor on a page that runs on a server

The form control of [`ember-control`](../ember-control/README.md), `editor(_.description) { … }`, also works on a page
that runs on a server with [Scala EE Remote](https://github.com/anjunar/scala-ee-remote), and on any other page that has
no Ember in its own program. The page's code stays as it is. One more line names the program that shows the editor in
the browser:

```scala
editor(_.description) {
  editorProgram = program
  basePlugin()
  listPlugin()
  linkPlugin()
}
```

The value is Markdown, the control's checks are made on the page's side, and there is a text area for whoever does not
have the program. It is the small one of Ember's two islands. The other is the editor for web pages, with its ribbon and
its add-ins ([ISLAND.md](ISLAND.md)).

| Half | Module | Runs |
| --- | --- | --- |
| The page's: `Editor` with an `EditorProgram` | [`ember-control`](../ember-control/README.md) | where the page runs, on the JVM or in the browser |
| The editor's: the program in the element `<ember-markdown-editor>` | [`ember-control-client`](../ember-control-client/README.md) | in the browser |

Between them they use only what every island of Scala EE UI has, so that nothing here depends on Scala EE Remote.

## 1. The program

It is in the JAR of `ember-control` for the JVM, beside `EditorProgram`, with its style sheet. An application serves the
two, compressed and with a name that changes with their content, and says where they are:

```scala
val script = classOf[EditorProgram].getResourceAsStream(EditorProgram.Script) // markdown-editor.js
val styles = classOf[EditorProgram].getResourceAsStream(EditorProgram.Styles) // markdown-editor.css

val program = EditorProgram(
  Seq(HeadEntry.module("/assets/markdown-editor-51d0.js"), HeadEntry.styleSheet("/assets/markdown-editor-c27e.css")),
  pictures = Some("/pictures")
)
```

The program is one file of 1.9 MB, 0.52 MB with gzip, and the sheet 13 KB. They are loaded where an editor is on the page
and by nobody else. A content security policy needs nothing beside `script-src` and `style-src` for these two
addresses: the editor writes no style into the page, has no icon font and takes no word of the page for a program.

The names and the texts between the two halves are private to them, and they are released together: serve the program of
the version the page has.

## 2. The text area

The document that a server writes has the text as Markdown in a `textarea` with the field's name. It stays until the
program is there, and for good where the program does not come: an author can write, look at the text as its readers see
it, and save.

The editor takes the place of the text area without taking anything from the author. Who has begun to write in there goes
on, and has the editor when they leave the field. An empty field with the cursor in it becomes the editor with the cursor
in it. Behind the editor the text area is kept as the text is.

## 3. What the control says

What a page says of the control holds in the browser as well: the plug-ins, the toolbar (`ribbonToolbar()`,
`menuToolbar()`, `floatingToolbar()`), `showModeActions`, `editLabel` and `readonlyLabel`; and `placeholder`, `editable`,
`accessibleName` and `markdownMode`, which the page may change while the author writes.

* **The text** goes to the page as that of a text area does. The page may set another one at any time. What
  comes from the browser is only ever a text, and the checks of the control and of the model are made where the page is.
* **The view** is the author's to choose with the selector in the toolbar, and `editableProperty` and
  `markdownModeProperty` follow. With `showModeActions = false` there is no selector, and the page alone says whether the
  text can be written in.
* **The words** are in the program in English and German. For everything else it takes those of the page's catalogue,
  which [`ember-languages`](../ember-languages/README.md) has in fourteen more languages; a word that the catalogue has
  in German wins over the program's. The editor follows when the page speaks another language.

What cannot be said to the program is code: `mediaUploader` is for a page in the browser, and on a server the address in
the next section takes its place.

## 4. Pictures

With `imagePlugin()` an author names a picture of the site's by its address. With `pictures` in the `EditorProgram` they
also choose one from a file, paste it or drop it, and the program sends it there: a `POST` with the picture's bytes, its
`Content-Type`, and its name in `X-File-Name` (percent-encoded), with the cookies of the page. The answer is the address
for the text, as text. Any status that is no success refuses the picture, and the author reads that it could not be
stored. Whose pictures an application takes, how large and of which type, is its own to check, at that address.

`mediaUrlPolicy` says which pictures may be in a text, as ever, and the page checks it before it takes the text. An
expression says it to the browser, too, and the author hears of a wrong address in the dialog and not only from the
field:

```scala
mediaUrlPolicy = MediaUrlPolicy.matching("/media/[0-9a-f-]{36}")
```

It has to match the whole address, and never lets one through that is not of this site. With a policy that is code of
the application's, the program lets all addresses of the site through, and the page refuses the text.

`mediaStatusProperty` and `onMediaStatus` say on the page how many pictures are on their way. When a picture has come,
the text with it reaches the page at once.

## 5. The text for its readers

No program is needed to show a text. `markdownText` makes it plain HTML, on a server as in the browser:

```scala
import ember.editor.control.MarkdownText.markdownText

markdownText(offer.description) {
  classes = "prose"
}
```

It shows no HTML that somebody has written into the text, no link to a program (`javascript:`) and only the pictures of
its policy, and no text takes it long to read, so that a visitor's text is safe there. How long one may be is the model's to
say. `offer.description` may be a text or a property; with a property the
page shows the text anew when it changes. A read-only `editor` shows the same with the control's frame around it.

## 6. The look

The sheet takes the colour of the text around the editor, so that it fits a light page and a dark one, and the type of
the page. These properties say more, on `:root` or on any element above the editor:

| Property | |
| --- | --- |
| `--ember-markdown-line` | The lines and frames |
| `--ember-markdown-tools`, `--ember-markdown-paper` | What is behind the tools, and behind the text |
| `--ember-markdown-accent` | The ring around what has the focus, and the selection of cells |
| `--ember-markdown-link` | The links in the text |
| `--ember-markdown-radius`, `--ember-markdown-height` | The corners, and how high an empty text is |
| `--ember-markdown-floating`, `--ember-markdown-floating-ink` | What opens over the page: its background, which is opaque, and its text |

The tools stay in one row, and the editor chooses them by its own width, not by that of the window, since it may stand in
a narrow dialog on a wide screen. Where the ribbon has no room in one row, its groups are menus: undo, redo, bold, italic
and code stay buttons, and "Paragraph", "Lists", "Insert" and "Table" open as lists with words. With less room than that,
all that gives the text its form is one menu, "Aa". Where there is no room for that either, and always in a window of up
to 640 px, the tools are behind three buttons. The dialogs for links and pictures are `dialog` elements of the browser,
in front of everything else on the page.

## 7. When the page runs on a server

* **Before the page is awake** its document has the text area. The program waits until the page has said which editor it
  is, and then fills the element.
* **A page that is parked, a connection that was cut, a page that was built again**: the editor stays and the author
  writes on. The page gets the text when it is there again. Cursor, selection and view stay where they were.
* **Several editors** on a page share the one program. So may an editor for web pages beside it.

Tried on Scala EE Remote 0.10.0, in Chromium: writing and saving, a page that sets the text and locks it,
the views, a picture, a page without the program, one where it came late, and one that was parked in the middle of a
sentence. A short edit cost the page 0.2 KB up and 6.5 KB down, for a page that shows the text again below its form.

## 8. What crosses

Properties the page gives:

| Property | |
| --- | --- |
| `value`, `readOnly`, `disabled` | As any field's |
| `label`, `placeholder` | What a screen reader calls the text, and the hint in an empty one |
| `source`, `viewSelector`, `toolbar` | Whether the author sees the Markdown, whether they choose that themselves, and which toolbar there is |
| `pictures`, `pictureAddresses` | Where pictures are sent, and the expression for their addresses |
| `words`, `language` | What the page says differently, a line each, and the language |
| `plugins` | The names of the plug-ins. The editor begins when it has them |

Events the editor tells: `input`, `change`, `focus` and `blur` as any field; `view` with `text`, `reading` or `source`;
`uploads` with the number of pictures on their way and, behind a blank, why the last one did not arrive.
