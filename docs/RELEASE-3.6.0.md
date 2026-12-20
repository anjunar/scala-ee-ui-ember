# scala-ee-ui-ember 3.6.0: release checklist

Prepared 2026-12-19 with the add-ins' plan of the Anjunar stack (`ARCHITEKTUR-EMBER-ADDINS-CMS.md`, W5.5), whose CMS is
the first application of it. The release is the owner's: nothing of it is tagged, signed or published. `master` is
`3.6.0-SNAPSHOT`; the release base is the commit on `master` that holds this checklist, or a later one that passed the
checks below again.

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

**Not run:** the CI, as nothing is pushed, and the staging with its signatures, which belongs to the release.

**Not checked:** Microsoft Word, which is not on this machine: that the content controls Ember writes for regions and
parts open in Word and come back with their tags. The words of the new dialogs are in English and German; in the other
languages of `ember-languages` they are English.

## Decide before the release

1. **When.** The Anjunar stack needs 3.6 before its CMS ships: it builds on local snapshots until then.
2. **Word.** Recommended, as for 3.5: do not wait for it. A difference Word shows is a 3.6.x.

## The owner's steps

As for 3.5.0, on `master` without a release branch: the version in `build.sbt` and "(in development)" out of the README's
row, the README's coordinates to 3.6.0, the release commit and the tag `v3.6.0`, `sbt --server publishSigned` from
PowerShell, the upload, and then `master` to `3.7.0-SNAPSHOT` with TASTy-MiMa's baseline at 3.6.0. Once published, Central
cannot be undone: a fix is 3.6.1.
