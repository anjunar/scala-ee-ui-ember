# scala-ee-ui-ember 3.6.0: the release

Released 2026-12-20, on the owner's word of that day. It was made with the add-ins' plan of the Anjunar stack
(`ARCHITEKTUR-EMBER-ADDINS-CMS.md`, W5.5), whose CMS is the first application of it. The base is `c0f5f40` on `master`;
the release commit and the tag `v3.6.0` follow it there, without a release branch.

## What 3.6.0 is

3.5 with add-ins, regions and web pages. It adds to 3.5 and breaks nothing an application calls
([MIGRATION-3.6.md](MIGRATION-3.6.md)).

| | 3.5.0 | 3.6.0 |
| --- | --- | --- |
| Artifacts | 109, `com.anjunar:scala-ee-ui-ember-<module>` | 122: the same 109 and `-addin`, `-addin-cdi`, `-sdt`, `-web`, `-web-actions` in both rows, `-browser-addin` and `-browser-sdt` for Scala.js, `-fx-addin` for the JVM |
| Built on | Scala 3.9.0, Scala.js 1.23, Scala EE UI 1.1.0, OpenJFX 25.0.5.1 | the same; `ember-addin-cdi` alone on Scala EE CDI 1.1.0 |
| JSON | format version 2 for a document with a head | the same; parts, regions, themes and web properties are nodes and properties 3.5 refuses under `Strict` and keeps under `Preserve` |
| Java | 23 or later for the JavaFX modules | the same |

## Checks

On 2026-12-20, on the sources of `aa713c2`, on Windows 11:

* Every test of the 132 projects, both rows and the JavaFX suites: 6,196 passed, none failed, one cancelled as before
  (the page timing run, which wants its switch). Under load from other builds two tests of `FxRibbonLineSpec` failed
  once, about the popups of the ribbon's line; alone and on a quiet machine they pass.
* `scalafmtCheckAll`, the links of the demos, `verify-editor-boundaries` (no cycle, no forbidden edge among 132 projects)
  and the tool tests.
* The browser suite in Chromium, Firefox and WebKit: 1,604 passed. The built pages of the demos: 25 passed.
* TASTy-MiMa against 3.5.0, all 109 artifacts of it (53 for the JVM, 56 for Scala.js). It names six changes, all in
  classes that are private to their package and that no application can call: constructors and one method of `docx`
  (`BodyWriter`, `BodyReader`, `ReadContext`, `DocxSections.attach`), `LockedView.of` of `review` and the constructor of
  `RibbonHints` of `ribbon`.

* The CI at `c0f5f40`: the Scala job, whose tests run in portions from that commit on, the browser suite in Chromium,
  Firefox and WebKit, and the Pages build.
* The staging: 122 modules, each with the jar, the sources jar, the javadoc jar and the POM, each signed; no POM names a
  snapshot.

**Not checked:** Microsoft Word, which is not on this machine: that the content controls Ember writes for regions and
parts open in Word and come back with their tags. The words of the new dialogs are in English and German; in the other
languages of `ember-languages` they are English.

## After it

`master` goes on as `3.7.0-SNAPSHOT`, and TASTy-MiMa takes 3.6.0 as the version to compare with.
