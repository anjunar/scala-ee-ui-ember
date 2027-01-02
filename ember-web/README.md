# scala-ee-ui-ember-web

A document of the Word profile as a web page: a section is a band across the window, a table can be a grid, a text box
stands in the text it is anchored to, and lengths are written in pixels and shares. Headless, for a server's HTML, a
reader's page and the editor alike.

| | |
| --- | --- |
| sbt ID | `ember-web` (JVM row `ember-webJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-web` |
| Platforms | Scala.js (`_sjs1_3`) and JVM (`_3`) |
| Scala package | `ember.editor.web` |
| Production dependencies | `scala-ee-ui-ember-core`, `-rich-text`, `-format`, `-json`, `-html`, `-link`, `-list`, `-image`, `-table`, `-section`, `-document-formats` |

## Use

```scala
val options = WebOptions(
  content = Length.pixels(1120),
  side = Length.pixels(24),
  pictures = image => media.sizesOf(image)
)
val profile = new DocumentProfile(additions = Vector(WebProfile.addition(options)))

HtmlExport.render(page, profile.html)
```

The addition brings the sections of [`ember-section`](../ember-section/README.md) too; `sections = false` leaves them
out where another addition has them. Show the document with `DocumentViewOption.FlowOnly`: a web page has no pages.

## What a page is made of

| | |
| --- | --- |
| Band | The blocks between two section breaks, in an element of their own: `header`, `nav`, `main` or `footer` by its `BandRole`, else `section`. What a band says stands in its section's setup, and the next band takes nothing from it |
| `BandAnchor` | The name links within the page lead to: `#prices`. It is the `id` of the band's element, for readers only |
| `BandBackground`, `BandWidth`, `BandHeight`, `BandPadding`, `BandAlignment`, `BandSticky` | A colour, a gradient and a picture behind it; its content as wide as the site says, as the window or as it says itself; a least height in pixels or of the window; spaces inside; where its content stands; whether it stays in view |
| `GridLayout` on a table | Its rows and cells as a CSS grid: the columns share the width by their widths, with gaps between them. Merged cells span. A table without it stays a table, no wider than the page |
| Text boxes | Where they are anchored, beside the text if they float at a side, as tall as their text |
| Pictures | No wider than their place, in the sizes `WebOptions.pictures` names, loaded when they are near |
| `Corners`, `Shadow`, `MaxWidth` | On paragraphs, headings, tables, cells and pictures |
| `ButtonLinks` | The links of a paragraph as buttons |
| `Collapsible` on a heading | For readers, the heading opens and closes what follows it up to the next one of its level. An author sees all of it |

`WebCommands` inserts, deletes and moves a band, and makes a grid for `TableCommands.InsertFormattedTable`. What a band
says is changed as any section's setup is, with `SectionCommands.ChangePageSetup`.

`PageLevels` says what a page is made of: `path(state)` the levels a selection stands in, band, grid, cell and so on down
to the paragraph, `all(document)` every one of them. `LevelCommands.Choose` chooses one, `Outward` the one around,
`Inward` goes back to the caret. A chosen grid or cell is selected as its cells are, so that every command for tables is
about it, an outer grid too, and stays chosen while commands change it. What is typed or inserted goes to the caret there
was; Backspace and Delete take a chosen grid or band away. The choice is the session's and no step of the history.

## Other formats

JSON keeps every property. DOCX and ODT have no place for them: the bands stay sections and the grids tables, and the
export reports each property as `DroppedProperty`.

## Tests

`ember-webJVM/test` and `ember-web/test`; `ember-integration/browser/test/web.spec.mjs` measures a page of three bands
and a grid in three engines, from the server's HTML, as a component the browser takes over, and in the editor.

## Related modules

- [`ember-web-actions`](../ember-web-actions/README.md) — the Layout tab: bands, grids and looks with their dialogs.
- [`ember-html`](../ember-html/README.md) — `HtmlLayout`, the contract a layout fulfils, and `CssLayout`.
- [`ember-sdt`](../ember-sdt/README.md) — one content in a layout per device.

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-web" % "4.2.0"
```
