# scala-ee-ui-ember 3.7.0: the release

Released 2026-12-21, on the owner's word of that day. It was made for the CMS of the Anjunar stack
(`ARCHITEKTUR-EMBER-ADDINS-CMS.md`, section 18), whose page editor is the first application of the inspector. The base is
`7c631af` on `master`; the release commit and the tag `v3.7.0` follow it there, without a release branch.

## What 3.7.0 is

3.6 with an inspector, short context menus and regions that move up and down. It adds to 3.6 and breaks nothing an
application calls ([MIGRATION-3.7.md](MIGRATION-3.7.md)).

| | 3.6.0 | 3.7.0 |
| --- | --- | --- |
| Artifacts | 122, `com.anjunar:scala-ee-ui-ember-<module>` | 123: the same 122 and `-browser-inspector` for Scala.js |
| Built on | Scala 3.9.0, Scala.js 1.23, Scala EE UI 1.1.0, OpenJFX 25.0.5.1 | the same |
| JSON | format version 2 for a document with a head | the same; the background of a cell is a property 3.6 keeps under `Preserve` |
| Java | 23 or later for the JavaFX modules | the same |

## Checks

On 2026-12-20 and 2026-12-21, on Windows 11:

* Every test of the 133 projects in portions, both rows and the JavaFX suites. One test of `FxRibbonDialogSpec` named the
  table dialog's fields of 3.6 and was told of the cell's background.
* `scalafmtCheckAll`, the links of the demos, `verify-editor-boundaries` (no cycle, no forbidden edge among 133 projects)
  and the tool tests.
* The browser suite in Chromium, Firefox and WebKit: 1,661 passed. After the last change to the inspector's room, the
  inspector and the regions again: 88 passed. The built pages of the demos: 25 passed.
* TASTy-MiMa against 3.6.0, all 122 artifacts of it (59 for the JVM, 63 for Scala.js). It names one change, in a class
  no application can call: the constructor of `NativeMenuHost` of `browser-handles`, a private class. `addin-cdi` cannot
  be read by TASTy-MiMa (a class its CDI build generates has no TASTy); its sources have not changed since 3.6.0.
* The CI at `7c631af`: the Scala job with its tests in portions, the browser suite in Chromium, Firefox and WebKit, and
  the Pages build.
* The staging: 123 modules, each with the jar, the sources jar, the javadoc jar and the POM, each signed; no POM names a
  snapshot.

**Not checked:** Microsoft Word, which is not on this machine. The words of the inspector are in all languages of
`ember-languages`.

## After it

`master` goes on as `3.8.0-SNAPSHOT`, and TASTy-MiMa takes 3.7.0 as the version to compare with.
