# scala-ee-ui-ember 4.1.0: the release

Prepared 2027-01-02, on the owner's word of the same day. The base is `9656367` on `master`; the release commit and the tag
`v4.1.0` follow it.

## What 4.1.0 is

4.0 with a page editor that shows what a page is made of: the way to the caret in the status bar, a level chosen with
Escape or a click and framed with its name, the whole structure on request, and an inspector about the chosen level alone,
in pixels. It adds to 4.0 and breaks nothing an application calls ([MIGRATION-4.1.md](MIGRATION-4.1.md)).

| | 4.0.0 | 4.1.0 |
| --- | --- | --- |
| Artifacts | `com.anjunar:scala-ee-ui-ember-<module>` | the same |
| Built on | Scala 3.9.0, Scala.js 1.23, Scala EE UI 2.0.0, OpenJFX 25.0.5.1 | the same |
| JSON | format version 2 for a document with a head | the same, in both directions |
| Java | 23 or later for the JavaFX modules | the same |

## Checks

On 2027-01-02, on Linux:

* The browser suite in Chromium at `bdf24b7`, whose tree is that of `9656367`: 624 passed. After what follows it in this
  release, the islands, the page's structure and the pages of the web: 81 passed.
* The CMS of an application, with the page editor of this release in the place of that of 4.0.0: its real start page of 15
  bands and some 50 grids, for the desktop and for the phone, on a dark site whose Content Security Policy allows no styles
  in the page. Typing takes as long as with 4.0.0.
* MiMa against 4.0.0, for the nine modules of the JVM's row whose sources changed: nothing is gone or changed.
* The CI of the pull request has the Scala job with its tests in portions, the browser suite in Chromium, Firefox and
  WebKit, and the Pages build.

**Not checked:** TASTy-MiMa, which does not read Scala 3.9 yet, a phone in the hand, and a screen reader.
