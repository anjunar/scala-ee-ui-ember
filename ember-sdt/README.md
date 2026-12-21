# scala-ee-ui-ember-sdt

Regions: a page whose layout and content are apart. The layout says where something stands, one for each kind of
device; the content says what stands there, one for each language. A region is the place in the layout that has the
same key as a piece of the content, as a content control in Word does (`w:sdt`, hence the name).

| | |
| --- | --- |
| sbt ID | `ember-sdt` (JVM row `ember-sdtJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-sdt` |
| Platforms | Scala.js (`_sjs1_3`) and JVM (`_3`) |
| Scala package | `ember.editor.sdt` |
| Production dependencies | `scala-ee-ui-ember-core`, `-rich-text`, `-format`, `-json`, `-html` (`-clipboard-core`, `-field`, `-history`, `-link`, `-list`, `-note`, `-review`, `-table` and `-document-formats` for tests) |

## Overview

| Type | Role |
| --- | --- |
| `RegionKey`, `RegionKind` | The name of a region, up to 64 characters, and what it holds: blocks, or the content of one line |
| `Region` | The content of a region in one language, a document of its own |
| `RegionBlockNode`, `RegionInlineNode`, `RegionNode.all` | The places of a layout (`ember.sdt.block/1`, `ember.sdt.inline/1`), and every one of a document |
| `RegionRestNode` | Where a layout shows every region it does not place itself; each layout has one |
| `HiddenRegionsNode` | The part of the head that holds the regions a layout leaves out on purpose |
| `Regions` | `compose` a page to edit, `display` a page to read, `split` an edited page, `normalized` content |
| `SdtError` | Why that does not work |
| `SdtExtension` | The nodes as an extension; with a generator of node ids also what an editor needs |
| `RegionCommands`, `RegionTarget`, `RegionMove` | What an author does with regions: insert, place, move up and down, release, hide, split, join, delete |
| `Regions.changes`, `RegionChanges` | What an edited page did to its regions that the other devices and languages have to follow |
| `RegionPlaces`, `RegionState` | Where each region of a page stands: placed, in the rest, hidden |
| `ReturnedRegions` | The regions whose place an edit took away and that stand in the rest since |
| `SdtJson`, `SdtHtml` | The nodes' JSON and HTML, to add to a profile, and the JSON of content |

## A page

```scala
val profile = new DocumentProfile(additions =
  Vector(ProfileAddition("regions", _ => Vector(SdtExtension()), SdtJson.json, SdtHtml.html))
)

val page = Regions.display(desktop, german)       // what a reader gets
val edit = Regions.compose(desktop, german)       // what the editor opens
val both = edit.flatMap(Regions.split)            // Right((desktop, german))
```

`compose` and `split` undo each other for normalized content (see [Ids](#ids)). The suite holds them to that with generated pages on both platforms: regions
with the same ids, regions that stand twice, are hidden or missing in one language, lists that bring their numbering,
and cross-references from one region into another.

## What goes where

- **In the layout** a region is empty. A layout with content in it is refused.
- **In the rest** stands every region the layout neither places nor hides, in the order of the content. A layout that
  has only the rest shows the content as a text; whatever an author adds later is on every device until somebody
  decides otherwise.
- **The order of the content** is the reading order. A new region comes behind the one before it on the page. Regions
  that change their order in the rest change it in the content; those the layout places keep their place.
- **A region without content** in a language stays empty in the layout, and `split` does not add it to the content
  while it is.
- **A region that is gone from the page** is gone from the content, and so from the other devices. In an editor only
  `RegionCommands.Delete` does that (see [Editing](#editing)).
- **A region that stands twice** shows the same content twice. `split` refuses a page where they differ.
- **Regions are flat**: none stands in another one. Parts of add-ins may stand in a region.

## The head

Styles, sections and everything else in a head belong to the layout. There is one exception: the numbering definitions
a region names itself come with its content, so that a list has its numbers on every device. Where the layout has
another definition of the same name, the page shows the layout's, and the content has it after the next `split`.

`compose` leaves a note in the head of the page, `ComposedNode`: the order of the content and the numbering definitions
the layout had. A page without it, as one from a file, is split in the order in which its regions stand.

## Ids

A node keeps its id in the page, unless the layout or another place of its region has the same one; then it is `x~1`.
`split` gives every node of the content the shortest id that is free, in the order of the content. Content that comes
from elsewhere may have the same id in two regions; `Regions.normalized` gives it the ids `split` would, and from then
on `compose` and `split` change nothing.

A node that names others by id, as a cross-reference does, follows them, into another region as well: `NodeReference`
in `ember-core` is what such a node implements.

## JSON

A layout is a document like any other. Content is written region by region:

```json
{"format":"ember-regions","formatVersion":1,
 "regions":[{"key":"title","kind":"inline","content":{"format":"ember-document","formatVersion":1}}]}
```

`SdtJson.encode` and `SdtJson.decode` take the profile's JSON, as `DocumentJson` does.

## Editing

`SdtExtension(generator)` keeps a page a page while somebody edits it: `split` works after every commit. It does so
with one transform behind all others, so that the rules hold for typing, pasting, dragging and every command alike.

1. **Text is always content.** Text typed into the layout joins the region in its line or becomes a region of its own.
   The layout says that there is a heading, the content what it says.
2. **Arranging changes this device only.** Moving, columns, spacing and backgrounds are the layout's; `split` gives the
   content back as it was.
3. **There is one rest, always.** Deleted it comes back; pasted a second time it is left out. Regions moved in it
   change the reading order.
4. **Leaving out is a decision.** `Hide` puts a region into the head of this layout, `Release` and `Place` bring it
   back.
5. **Deleting counts for everybody.** Deleting what is around a region, or the region on the page, sends it to the
   rest: `ReturnedRegions.in(session)` names it, and an editor may ask whether it was meant for good. Only `Delete`
   takes the content away.
6. **A region may stand several times.** A change in one place is made in all of them, node by node, so that the other
   places keep what has not changed. A copy that is changed beyond recognition, its region gone, is a region of its own.

`Split` divides the caret's region: what is behind the caret is a new region, which another device shows right behind the
first. `Join` makes one of two. Both, and `Delete`, concern the other layouts and languages:
`Regions.changes(page)` says what happened, `RegionChanges.inLayout` and `inContent` do the same to them.

Text of an input method stays where it is until it is finished; `RegionCommands.Settle` brings the page in order then,
and before a page is split.

A page whose layout is not the editor's to change is protected with `EditingRestriction.Forms` of
[`ember-review`](../ember-review/README.md): what stands in regions can be changed, everything else is refused.

## Word

[`ember-docx`](../ember-docx/README.md) writes a region as a content control with the key as its tag, and the rest as one
around the regions it shows; read again they are regions. A content control for text with a tag, made in Word, is a
region as well. A region the layout hides stands nowhere in the document and is reported.

## Related modules

- [`ember-browser-sdt`](../ember-browser-sdt/README.md) — regions in the browser's document editor.
- [`ember-docx`](../ember-docx/README.md) — regions as content controls.

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-sdt" % "3.7.0"
```
