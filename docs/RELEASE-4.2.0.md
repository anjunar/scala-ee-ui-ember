# scala-ee-ui-ember 4.2.0: the release

Prepared 2027-01-02, on the owner's word of the same day. The base is `a9934bd` on `master`, which is 4.1.0; the release
commit and the tag `v4.2.0` follow it.

## What 4.2.0 is

4.1 with a small editor whose tools stay in one row: it goes by its own width and not by that of the window, and has menus
where the ribbon has no room. It breaks nothing an application calls ([MIGRATION-4.2.md](MIGRATION-4.2.md)). What changed
is `NativeEditorToolbar` in `ember-control` and the style sheet of `ember-control-client`; every other module has the
sources of 4.1.0.

| | 4.1.0 | 4.2.0 |
| --- | --- | --- |
| Artifacts | `com.anjunar:scala-ee-ui-ember-<module>` | the same |
| Built on | Scala 3.9.0, Scala.js 1.23, Scala EE UI 2.0.0, OpenJFX 25.0.5.1 | the same |
| JSON, Markdown | as written by 4.0 | the same, in both directions |
| Java | 23 or later for the JavaFX modules | the same |

## Checks

On 2027-01-02, on Windows:

* The browser suite in Chromium, 635 tests: 631 passed in the run of all. Four of `projection.spec.mjs` ran out of time at
  the same moment, while the computer was busy with other builds; that file passed twice after it, 26 of 26.
* The small editor in WebKit and in Firefox, 68 tests each: 67 passed in the run of all. One of
  `editor-control-mobile.spec.mjs` ran out of time in each; that file passed four times after it, 28 of 28 in both.
* The tests of `ember-control` and `ember-control-client`, `scalafmtCheckAll`, and the boundaries of the modules.
* An application with the editor of this release in the place of that of 4.1.0: a window for a text at seven widths of the
  browser from 390 to 1920 px, and the window of a mail template on a dark site at four. The tools are 56 px high where they
  were up to 204.
* MiMa against 4.1.0, for `ember-control` in both rows and `ember-control-client`: nothing is gone or changed.

**Not checked:** the tests of the modules whose sources did not change, the other browser tests in WebKit and Firefox (the
CI of the pull request runs both), TASTy-MiMa, a phone in the hand, and a screen reader.
