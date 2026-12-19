package ember.editor.format

import ember.editor.core.*
import org.scalatest.funsuite.AnyFunSuite

/** The styles and the theme of one document in another (3.6): how a site's design reaches its
  * pages.
  */
final class StyleAdoptionSpec extends AnyFunSuite:

  private val Heading = DefaultTemplate.heading(1)

  private def page(): FormatFixture = new FormatFixture(Vector("Text"), Vector(ThemeExtension()))

  private def design(change: FormatFixture => Unit): Document =
    val made = page()
    change(made)
    made.document

  private def modified(document: Document, style: StyleId)(format: StyleFormat): StyleNode =
    StyleSheet.of(document).style(style).get.copy(format = format)

  private def adopted(document: Document, source: Document): AdoptedStyles =
    StyleAdoption.adopt(document, source).fold(error => fail(error.toString), identity)

  test(
    "a page takes the styles and the theme of the design, and keeps its text and its own style"
  ) {
    val theme = ThemeNode(colors = Vector(ThemeSlot("accent1", 0x102030)))
    val big   = StyleFormat(marks = MarkSet.of(FontSize.points(40)))
    val look  = design { made =>
      made.dispatch(FormatCommands.ModifyStyle, modified(made.document, Heading)(big))
      made.dispatch(ThemeExtension.SetTheme, theme)
    }
    val own = page()
    own.dispatch(
      FormatCommands.ModifyStyle,
      StyleNode.of(StyleId("Own"), StyleKind.Paragraph, name = "Own")
    )
    val before = own.document
    assert(!StyleAdoption.hasStylesOf(before, look))

    val made  = adopted(before, look)
    val sheet = StyleSheet.of(made.document)
    assert(sheet.style(Heading).map(_.format).contains(big))
    assert(sheet.contains(StyleId("Own")) && ThemeNode.of(made.document).contains(theme))
    assert(StyleAdoption.hasStylesOf(made.document, look))
    assert(made.changed(StyleNode.nodeIdOf(Heading)) && made.changed(ThemeNode.fixedId))
    val body = before.subtreeOf(before.rootId).toVector
    assert(body.forall(id => before.node(id) == made.document.node(id)))
    assert(!made.changed.exists(body.contains))
  }

  test("a theme replaces the one there is, and a design without one leaves it") {
    def themed(value: Int) =
      design(made =>
        made.dispatch(
          ThemeExtension.SetTheme,
          ThemeNode(colors = Vector(ThemeSlot("accent1", value)))
        ): Unit
      )
    val made = adopted(themed(1), themed(2)).document
    assert(ThemeNode.in(made).slot("accent1").contains(2))
    assert(adopted(made, page().document).document == made)
  }

  test("a theme is one, under its id, with one colour for a slot") {
    val twice =
      ThemeNode(colors = Vector(ThemeSlot("accent1", 1), ThemeSlot("accent1", 2)))
    val made = page()
    assert(made.session.dispatch(ThemeExtension.SetTheme, twice).isLeft)
    assert(ThemeNode.of(made.document).isEmpty)
  }

  test("a colour of a slot has the theme's value, a lighter one its own") {
    val theme  = ThemeNode(colors = Vector(ThemeSlot("accent1", 0x102030)))
    val stale  = Color.Rgb(0xffffff, Some(ThemeColor("accent1")))
    val tinted = Color.Rgb(0xeeeeee, Some(ThemeColor("accent1", tint = 0x99)))
    assert(theme.valueOf(stale) == 0x102030 && theme.valueOf(tinted) == 0xeeeeee)
    assert(theme.valueOf(Color.rgb(5)) == 5)
    assert(theme.colorOf(0x102030).theme.contains(ThemeColor("accent1")))
    assert(theme.colorOf(5) == Color.rgb(5))
  }
