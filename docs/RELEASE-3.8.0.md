# scala-ee-ui-ember 3.8.0: the release

Released 2026-12-24, on the owner's word of 2026-12-23. It was made for the Anjunar stack 2, whose pages run on a server with
Scala EE Remote: they show documents and texts there, and have both editors as islands. The base is `a2e849f` on `master`;
the release commit and the tag `v3.8.0` follow it.

## What 3.8.0 is

3.7 with every view rendered on the JVM, the editor for web pages and the Markdown editor of a form as islands of a page
that may run on a server, and a reader of Markdown that no text can hold up. It adds to 3.7 and breaks nothing an
application calls ([MIGRATION-3.8.md](MIGRATION-3.8.md)).

| | 3.7.0 | 3.8.0 |
| --- | --- | --- |
| Artifacts | 123, `com.anjunar:scala-ee-ui-ember-<module>` | 146: the same 123, `-island` for both, `-island-client` and `-control-client` for Scala.js, and 19 modules of the view for the JVM too |
| Built on | Scala 3.9.0, Scala.js 1.23, Scala EE UI 1.1.0, OpenJFX 25.0.5.1 | Scala EE UI 1.3.0, the rest as before |
| JSON | format version 2 for a document with a head | the same, in both directions but for one kind of block that 3.7 stored and could not read (section 3 of the guide) |
| Java | 23 or later for the JavaFX modules | the same |

3.7.0 has a weakness that 3.8.0 closes: a text of a visitor's could keep the server that shows it busy for minutes, or
need more stack than a thread has. An application that shows what its visitors write should not stay with 3.7.

## Checks

On 2026-12-23, on Linux, with Scala EE UI 1.3.0:

* Every test of the 155 projects in portions, both rows and the JavaFX suites, `scalafmtCheckAll`, `editorMetadata` with
  `verify-editor-boundaries`, the tool tests, the corpora and the sizes of the profiles.
* The browser suite: 614 passed in Chromium. In Firefox the two islands and the control: 62 passed.
* The control on the published Scala EE Remote 0.10.0, in Chromium: writing, saving, a page that sets the text and locks
  it, the views, a picture, no program, a late one, and a page that was parked in the middle of a sentence.
* TASTy-MiMa against 3.7.0, all 123 artifacts of it. What it names is private to a file or a package of Ember. `addin-cdi`
  cannot be read by it, as before.
* The CI at `aa0fb25`, whose tree is that of `a2e849f`: the Scala job with its tests in portions, the browser suite in
  Chromium, Firefox and WebKit, and the Pages build. The same at the release commit.
* The staging: 146 modules, each with the jar, the sources jar, the javadoc jar and the POM, each signed; no POM names a
  snapshot. The jars were built on Windows 11 and have the same entries as those of a build on Linux.

**Not checked:** Microsoft Word, a phone in the hand, and the islands' page in a native image.

## After it

`master` goes on as `3.9.0-SNAPSHOT`, and TASTy-MiMa takes 3.8.0 as the version to compare with.
