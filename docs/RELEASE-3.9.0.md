# scala-ee-ui-ember 3.9.0: the release

Released 2026-12-25, on the owner's word of the same day. The base is `7b1d226` on `master`; the release commit and the tag
`v3.9.0` follow it.

## What 3.9.0 is

3.8 with tools that show the font, the size, bold and italics as the words look on the page, and with a click on a picture
that selects it although the pages move. It adds to 3.8 and breaks nothing an application calls
([MIGRATION-3.9.md](MIGRATION-3.9.md)).

| | 3.8.0 | 3.9.0 |
| --- | --- | --- |
| Artifacts | 146, `com.anjunar:scala-ee-ui-ember-<module>` | the same 146 |
| Built on | Scala 3.9.0, Scala.js 1.23, Scala EE UI 1.3.0, OpenJFX 25.0.5.1 | the same |
| JSON | format version 2 for a document with a head | the same, in both directions |
| Java | 23 or later for the JavaFX modules | the same |

## Checks

On 2026-12-25, on Windows 11, at `4eb3041`, whose tree is that of `7b1d226`:

* Every test of the 155 projects in portions, both rows and the JavaFX suites: 6,734 passed.
* The browser suite in Chromium: all but one passed. "looks as ever where the page lets nobody write styles into it" fails
  on that computer with the program of 3.8.0, too, and passes in Firefox, in WebKit and in the CI. In Firefox and WebKit the
  ribbon, the pages of the web, the islands, the document editor and the toolbar: 131 passed in each.
* TASTy-MiMa against 3.8.0, for the seven modules whose sources changed and all that they need, 47 artifacts of the row of
  the JVM: nothing is gone or changed.
* An application on it, whose pages run on a server and have the editor as an island: all of its tests, those in the browser
  too, and its real pages in the editor.
* The CI at `4eb3041`: the Scala job with its tests in portions, the browser suite in Chromium, Firefox and WebKit, and the
  Pages build.
* The staging: 146 modules, each with the jar, the sources jar, the javadoc jar and the POM, each signed; no POM names a
  snapshot. The jars were built on Windows 11. 122 of them were compared with those of 3.8.0: they have the same entries and
  the new ones, but for anonymous classes with another number.

**Not checked:** Microsoft Word, and a phone in the hand.

## After it

`master` goes on as `3.10.0-SNAPSHOT`, and TASTy-MiMa takes 3.9.0 as the version to compare with.
