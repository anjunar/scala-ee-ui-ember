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
| Production dependencies | `scala-ee-ui-ember-core`, `-rich-text`, `-format`, `-json`, `-html` (`-field`, `-link`, `-list`, `-table` and `-document-formats` for tests) |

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
| `SdtExtension` | The nodes as an extension |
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
- **A region that is gone from the page** is gone from the content, and so from the other devices.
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

## Not here yet

The editor's side follows: typing in a layout makes a region, a region can be split and joined, the places of a region
change together, and DOCX writes a region as a content control.
