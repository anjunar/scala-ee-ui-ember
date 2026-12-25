# Moving from scala-ee-ui-ember 3.8 to 3.9

3.9 breaks nothing an application calls: code that compiles against 3.8 compiles against 3.9, and an application changes
its version only. It is built on what 3.8 is built on, and needs Scala EE UI 1.3.

## 1. What an application gets

**The tools show how the words look.** The font box, the size box and the buttons for bold and italics had read what the
document says and nothing else. In a paragraph whose style makes its words bold, bold was shown as off. Where the page
around the editor dresses the words, as the style sheet of a site does with quotes, lists, the heads of tables or a whole
post, the boxes were empty or named another font. Now they show what the author sees:

* What the author has set on the words stands, as before.
* A block's property may say how its words look: `WordsFormat` (`ember-format`), with the marks that the words look as if
  they had. `TextWeight` of a web page is one, and is bold from 600 on.
* What only the page says, the editor in the browser reads from its view. `TextLook` (`ember-actions`) is how an editor
  tells its commands; without one the tools show what the document says, as on JavaFX.
* The list of fonts has those that are seen, too.

A size that follows the window stays the one that the document says, not the pixels it has in this window. The underline
of a link is not shown as pressed, because the button could not take it away.

**Bold and italics that come from the block or the page can be switched off** for some words, with the button, with
Ctrl+B and Ctrl+I and by the browser's own commands. Before 3.9 the first press made such words bold once more.

**A click on a picture selects it**, although the pages move. The ruler came with the first caret and went with it, and
moved the pages between the press and the release. It keeps its room now, in the browser and on JavaFX.

## 2. What to change

Nothing. An application with a property of its own that makes the words of a block bold or italic can extend
`WordsFormat` instead of `FormatProperty`, and the buttons show it.

An editor in a page of a site shows the look of the site only where the site's style sheet reaches its document: the
option `surface` of the island ([ISLAND.md](ISLAND.md)).

## 3. What is stored

The format of the stored JSON is that of 3.8, in both directions. Words that an author has switched bold or italics off
for hold a `MarkOff`, which earlier releases read and write as well.

## 4. API

TASTy-MiMa compared the artifacts of 3.8.0 with 3.9.0: see [RELEASE-3.9.0.md](RELEASE-3.9.0.md).
