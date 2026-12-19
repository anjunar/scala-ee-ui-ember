# Moving from scala-ee-ui-ember 3.5 to 3.6

3.6 adds add-ins, regions and web pages to 3.5 and breaks nothing an application calls: code that compiles against 3.5
compiles against 3.6. An application that uses none of the new modules changes its version and reads sections 3 and 4.

## 1. What an application gets

**Add-ins.** The modules of an application offer parts for a document: a list of articles, a form, a gallery. An add-in
describes its parts without a view (`ember-addin`: key, defaults, the codec of the settings, what they point at, the part
in words), so a server reads, checks and saves documents with parts it cannot show. `ember-browser-addin` shows the parts
as components of Scala EE UI, the same ones in the editor, on a page a server renders and on the page that takes it over,
and gives the document editor their catalogue, their settings, a frame around the selected part and panes of their own.
`ember-fx-addin` does it on JavaFX, `ember-addin-cdi` collects the add-ins from the beans of an application. A document
with a part nobody knows loads, is edited and is saved unchanged.

* The settings of a part open in the editor's dialog or in windows of the application's own (`PartWindows`); a form can
  load what its fields offer (`PartForm.loading`). `SettingsCodec.choice` and `SettingsCodec.list` are for settings with a
  few known words and for lists.
* An add-in can name the records documents are written for (`RecordSource`, `AddIn.sources`). What stands in such a
  document are merge fields.

**Regions.** `ember-sdt` takes a page apart into a layout per class of device and a content per language, and puts both
together again, for an editor (`Regions.compose`) and for a reader (`Regions.display`). While such a page is edited, what
is typed is content and what is arranged is layout. `DeviceBlock` marks a block that belongs to one device's layout;
`PagePiece` takes a piece of one page into another. `ember-browser-sdt` draws the regions' frames and names. A document
can be protected so that only its regions are filled in.

**Web pages.** With `ember-web` a section is a band with a width, spaces and a background, a table a grid that stacks on
narrow screens, a block has its spaces, its frame and the devices it is shown on, and links lead to a band by its name. Everything is a value of one vocabulary
and no free CSS: a picture behind a band takes a side of it and fades into its colour, a picture is cut to a shape, a
paragraph has a short line or a dot, its links are buttons of two looks. `ember-web-actions` is the Layout tab for it. `WebPieces` and `WebCommands.InsertPiece` put prepared
bands into a page.

**A design for many documents.** A theme has a colour for each slot and the fonts of a site (`ThemeNode`,
`ThemeExtension`), and a colour that came from a slot follows it (`CssColor`). On the web it also has the styles of its
bands (`BandStyles`): a dark band gives the slots other values, and what stands in it keeps its styles and can be read. A
page names the styles of its bands, paragraphs and tables in `data-ember-style`, for a site's own style sheet. `StyleAdoption` gives a document the styles
and the theme of another one. `StyleSamples` turns the styles of a document into samples of them to edit them on, with
`AddStyle` and `RemoveStyle`.

**In the document editor.** Tab goes to the next cell of a table. A triple click selects one paragraph in the continuous
view too. A field shows its value without pages as well, as one unit and with the look of the text around it.
`DocumentEditor.mountFor` and `DocumentPages.mountFor` take the component an editor belongs to: the components in a
document then find its beans, its language and its context.

## 2. Modules and dependencies

New, as `com.anjunar:scala-ee-ui-ember-<module>`: `addin`, `addin-cdi`, `sdt`, `web` and `web-actions` for Scala.js and
the JVM, `browser-addin` and `browser-sdt` for Scala.js, `fx-addin` for the JVM. `addin-cdi` needs Scala EE CDI; no other
module knows it. An editor without these modules links none of them.

## 3. What to look at in an application with nodes or views of its own

* **An atom that stands between blocks says so**: `override def isBlock = true`. Before, the rule that gives a line in a
  table's cell its paragraph took every atom but the thematic break for one that stands in a line. An opaque element has
  the same member; the break of a section says `true`.
* **A node that names others by their ids** implements `NodeReference`, so that a copy with new ids keeps its references.
* **A node an output has no words for** implements `DescribedNode`: Markdown, DOCX, ODT and plain text then write these
  words and report the loss.
* **The HTML layout of a support** (`HtmlSupport.laidOutBy`) may put elements around children. Each has a key that occurs
  once in its document (`HtmlChild.Group`); a key that occurs twice is an error now and not a wrong view.
* **A document with another root** is mounted anew: a session restored to one whose view still shows the old root says so now
  and does not show half of it.
* **What an atom says in an editor** is one unit: its elements are not editable inside. A view of an application's own atom
  needs nothing for it.

## 4. Documents

Parts, regions, themes and the properties of web pages are nodes and properties 3.5 does not know; their JSON and HTML need
3.6 and the module they come from. Documents of 3.5 are read as they are, and a document without any of them is written as
before.

## 5. API

TASTy-MiMa compared the artifacts of 3.5.0 with 3.6.0-SNAPSHOT: see [RELEASE-3.6.0.md](RELEASE-3.6.0.md).
