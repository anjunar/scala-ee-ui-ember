# scala-ee-ui-ember-addin

Add-ins: the modules of an application as parts of a document. A shop puts its product list into a page, a calendar
its booking form, and Ember knows neither. This module has the contract, the registry, the nodes, their commands, the
rule that keeps settings readable, and their JSON and HTML. It shows nothing and knows no CDI.

| | |
| --- | --- |
| sbt ID | `ember-addin` (JVM row `ember-addinJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-addin` |
| Platforms | Scala.js (`_sjs1_3`) and JVM (`_3`) |
| Scala package | `ember.editor.addin` |
| Production dependencies | `scala-ee-ui-ember-core`, `-rich-text`, `-json`, `-html` (`-history`, `-clipboard-core` and `-document-formats` for tests) |

## Overview

| Type | Role |
| --- | --- |
| `AddIn`, `AddInManifest`, `AddInId` | A module of an application: what it is called, its parts, and for the rare case nodes of its own |
| `PartType[S]`, `PartKey`, `Placement` | A part it offers, with settings of type `S`: where it stands, its defaults, what is wrong with settings, what they point at, the part in words |
| `SettingsCodec[S]` | The JSON of the settings; reads the versions before today's, with `choice` a word of a known few, with `list` a list of objects |
| `PartPayload` | What a document stores of a part: key, version, settings as bounded JSON, words |
| `PartBlockNode`, `PartInlineNode`, `PartNode.all` | The two nodes all parts are (`ember.addin.block/1`, `ember.addin.inline/1`), and every part of a document |
| `AddInRegistry`, `PartReading` | The add-ins an application knows, and what a payload means to it: known, unknown, newer or invalid |
| `AddInFilter` | Which of the known parts an application offers to its authors |
| `RecordSource`, `RecordField` | A kind of records documents are written for, and what they can say of one |
| `AddInCommands`, `PartChange` | Insert a part, change its settings |
| `AddInExtension` | The nodes, the commands and the rule as an extension; `all` adds the add-ins' own |
| `AddInJson`, `AddInHtml` | The JSON and the HTML, to add to a profile |

Views come from the hosts, [`ember-browser-addin`](../ember-browser-addin/README.md) and
[`ember-fx-addin`](../ember-fx-addin/README.md); a registry from CDI beans from
[`ember-addin-cdi`](../ember-addin-cdi/README.md).

## An add-in

```scala
final case class Products(category: String, limit: Int = 6)

object ProductList extends PartType[Products]:
  val key       = PartKey("shop.products")
  val placement = Placement.Block
  def title     = "Product list"
  val defaults  = Products("all")
  def text(settings: Products) = s"Products of ${settings.category}"

  val codec = SettingsCodec.of[Products](settings =>
    JsonValue.obj(
      "category" -> JsonValue.Str(settings.category),
      "limit"    -> JsonValue.num(settings.limit)
    )
  )((settings, at) =>
    for
      category <- settings.string("category", at)
      limit    <- settings.int("limit", at)
    yield Products(category, limit)
  )

object ShopAddIn extends AddIn:
  val manifest       = AddInManifest(AddInId("shop"), "1.0.0", "Shop")
  override val parts = Vector(ProductList)
```

An application names its add-ins once and adds them to the profile:

```scala
val registry = AddInRegistry(ShopAddIn)
val profile  = new DocumentProfile(additions = Vector(
  ProfileAddition(
    "add-ins",
    AddInExtension.all(registry, _),
    AddInJson.of(registry),
    AddInHtml.of(registry)
  )
))

session.dispatch(AddInCommands.InsertPart, PartPayload.of(ProductList))
session.dispatch(AddInCommands.ChangePart, PartChange.of(node, ProductList, Products("shoes")))
```

## What a document keeps

```json
{"addIn":"shop","part":"products","version":1,"settings":{"category":"shoes","limit":6},"alt":"Products of shoes"}
```

- **Every document loads.** Reading and writing know no add-in. A part of one that is not there, or of a newer
  version, is kept as it is, can be moved, copied and deleted, and shows as its name and its words.
- **Settings stay readable.** A commit that writes settings the part itself cannot read is refused. The rule looks at
  what a commit writes: a document that came with such settings loads and is edited around them, and undo brings back
  what was there.
- **Settings are bounded.** A JSON object of at most 100,000 characters and values, 24 levels deep, with finite
  numbers. A larger one cannot be built and does not load.
- **Old settings stay old** until the part is changed. `SettingsCodec.versioned` reads them into today's; the command
  writes today's version.
- **The words are the add-in's.** The commands write `PartType.text` beside the settings. An output that cannot write
  a part writes the words: HTML for mail, Markdown, ODT and DOCX, each but HTML with a loss in its report. Plain text
  on the clipboard has them too. They come from `DescribedNode` in `ember-core`, which any node may implement.

`check` is not part of the rule. It says what an author still has to do, such as choosing a product; a form shows it
and an application may ask for it before it publishes.

## Records

An add-in may have records that one document is written for, such as the products of a shop:

```scala
override val sources = Vector(
  RecordSource("shop-product", "Products", Vector(RecordField("title", "Title"), RecordField("price", "Price")))
)
```

What the document says of the record are Ember's merge fields (`FieldKind.MergeField("title")`), which the
application fills with one record's values as it does a letter: `MailMerge.letter` of
[`ember-merge`](../ember-merge/README.md). `AddInRegistry.source` finds a kind by its name; the name is the
application's own, and two kinds of one name do not fit together. Titles are asked each time they are shown, like that
of a part, so that an add-in of the whole application can say them in the words of whoever asks.

## Where a part goes

A block part goes before the caret's block when the caret is at its start or the block is empty, else after it; after
a selected node; to the end of the body where nothing is selected. It is selected then, and there is always a line
behind it. An inline part splits the text at the caret, which stands behind it afterwards. Inserting a part the
registry does not know passes.

## Installation

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-addin" % "3.9.0"
```

## Tests

On both platforms: `AddInSpec` (32: kinds of records; a document with parts of an unknown add-in unchanged through JSON, edits, deletion
and undo; 200 random payloads through JSON; known, older, newer and invalid settings; duplicates; names and bounds;
inserting a block and an inline part at every kind of place; changing one as one step; the rule and what it lets
through; where parts may stand; HTML; the clipboard between two documents).

## Related modules

- [`ember-field`](../ember-field/README.md): fields, whose text Ember computes itself.
- [`ember-document-formats`](../ember-document-formats/README.md): the profile this is added to, and its foreign
  objects, which keep what an import does not read.
