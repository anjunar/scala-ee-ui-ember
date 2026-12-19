package ember.editor.format

import ember.editor.core.*
import ember.editor.richtext.*
import org.scalatest.funsuite.AnyFunSuite

/** Formatting a sample changes its style (3.6). */
final class StyleSamplesSpec extends AnyFunSuite:

  private val Normal  = DefaultTemplate.Normal
  private val Heading = DefaultTemplate.heading(1)

  /** Two samples: `p0` in Normal, `p1` in Heading 1. */
  private def samples(): FormatFixture =
    val made = new FormatFixture(
      Vector("Body text", "A heading"),
      Vector(StyleSamples(NodeIdGenerator.sequential("s")))
    )
    made.replace(HeadingNode(NodeId("p1"), Vector(NodeId("t1")), HeadingLevel.H1))
    made

  private def formatOf(made: FormatFixture, style: StyleId): StyleFormat =
    made.sheet.style(style).get.format

  private def plain(made: FormatFixture): Boolean =
    made.blocksOfBody.forall {
      case paragraph: ParagraphNode => paragraph.format.isEmpty
      case heading: HeadingNode     => heading.format.isEmpty
      case _                        => false
    } && made.runs("p0").forall(_.marks.isEmpty) && made.runs("p1").forall(_.marks.isEmpty)

  private def resolved(made: FormatFixture, run: String): ResolvedRunFormat =
    val node = made.document.node(NodeId(run)).collect { case text: TextNode => text }.get
    made.context.textWith(made.document, node.id, node.marks)

  test("a caret formats the whole sample, and its style says it") {
    val made = samples()
    made.caretAt("t1", 2)
    made.dispatch(FormatCommands.SetMark, FontSize.points(40))
    assert(formatOf(made, Heading).marks.get(FontSize.markId).contains(FontSize.points(40)))
    assert(plain(made) && resolved(made, "t1").size.contains(Length.points(40)))
    assert(!formatOf(made, Normal).marks.contains(FontSize.markId))
  }

  test("a word stands for its sample, and several samples are formatted at once") {
    val made = samples()
    made.selectRange(("t0", 0), ("t0", 4))
    made.dispatch(RichText.ToggleMark, StandardMarks.Strong)
    assert(formatOf(made, Normal).marks.contains(StandardMarks.Strong.markId) && plain(made))
    made.selectRange(("t0", 0), ("t1", 3))
    made.dispatch(FormatCommands.SetBlockFormat, Alignment(Align.Center))
    assert(Vector(Normal, Heading).forall(formatOf(made, _).block.contains(Alignment.propertyId)))
    assert(plain(made))
  }

  test("what is toggled off is off in the style, against the style it is based on") {
    val made = samples()
    made.caretAt("t0", 0)
    made.dispatch(RichText.ToggleMark, StandardMarks.Strong)
    assert(resolved(made, "t1").bold)
    made.caretAt("t1", 0)
    made.dispatch(RichText.ToggleMark, StandardMarks.Strong)
    assert(!resolved(made, "t1").bold && resolved(made, "t0").bold && plain(made))
    made.dispatch(RichText.ToggleMark, StandardMarks.Strong)
    assert(resolved(made, "t1").bold && plain(made))
  }

  test("what is taken away goes from the style") {
    val made = samples()
    made.caretAt("t1", 0)
    made.dispatch(FormatCommands.SetBlockFormat, SpaceBefore(Length.points(30)))
    made.dispatch(FormatCommands.SetMark, FontSize.points(40))
    made.dispatch(FormatCommands.ClearBlockFormat, SpaceBefore.propertyId)
    made.dispatch(FormatCommands.ClearMark, FontSize.markId)
    val format = formatOf(made, Heading)
    assert(
      !format.block.contains(SpaceBefore.propertyId) && !format.marks.contains(FontSize.markId)
    )
    made.dispatch(FormatCommands.ClearDirectFormatting)
    assert(formatOf(made, Heading).isEmpty && made.sheet.contains(Heading))
    assert(ParagraphStyles.of(made.node("p1").get, made.sheet).contains(Heading))
  }

  test("a sample keeps its style: choosing another one goes to that one's sample") {
    val made = samples()
    made.caretAt("t0", 0)
    val before = made.document
    made.dispatch(FormatCommands.ApplyStyle, Heading)
    assert(made.document == before)
    assert(
      TextBlocks.blocksIn(made.document, made.session.selection) == Vector(NodeId("p1")) &&
        StyleSamples.sampleOf(made.document, Normal).contains(NodeId("p0"))
    )
  }

  test("a new style is based on the sample's, with a sample behind it that says its name") {
    val made = samples()
    made.caretAt("t0", 2)
    made.dispatch(StyleSamples.AddStyle, NewStyle(StyleId("Intro"), "Intro"))
    val style  = made.sheet.style(StyleId("Intro")).get
    val sample = StyleSamples.sampleOf(made.document, StyleId("Intro")).get
    assert(style.basedOn.contains(Normal) && style.gallery && style.format.isEmpty)
    assert(
      made.document.childrenOf(made.document.rootId) == Vector(NodeId("p0"), sample, NodeId("p1"))
    )
    assert(TextBlocks.blocksIn(made.document, made.session.selection) == Vector(sample))
    made.dispatch(FormatCommands.SetMark, FontSize.points(20))
    assert(formatOf(made, StyleId("Intro")).marks.contains(FontSize.markId))
    assert(!formatOf(made, Normal).marks.contains(FontSize.markId))
    val before = made.document
    made.dispatch(StyleSamples.AddStyle, NewStyle(Heading, "Again"))
    assert(made.document == before)
  }

  test(
    "a style that goes takes its sample along, and leaves those based on it what it was based on"
  ) {
    val made = samples()
    made.caretAt("t0", 0)
    made.dispatch(StyleSamples.AddStyle, NewStyle(StyleId("Intro"), "Intro"))
    made.dispatch(StyleSamples.AddStyle, NewStyle(StyleId("Aside"), "Aside"))
    assert(made.sheet.style(StyleId("Aside")).get.basedOn.contains(StyleId("Intro")))
    made.dispatch(StyleSamples.RemoveStyle, StyleId("Intro"))
    assert(!made.sheet.contains(StyleId("Intro")))
    assert(StyleSamples.sampleOf(made.document, StyleId("Intro")).isEmpty)
    assert(made.sheet.style(StyleId("Aside")).get.basedOn.contains(Normal))
    val before = made.document
    made.dispatch(StyleSamples.RemoveStyle, Normal)
    assert(made.document == before)
  }

  test("samples for a sheet: one block for a style, with its words") {
    val source = samples().document
    val shown  = StyleSamples
      .document(
        source,
        Vector(Heading -> "Big", Normal -> "Small"),
        NodeIdGenerator.sequential("x")
      )
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)
    val blocks = shown.childrenOf(shown.rootId).flatMap(shown.node)
    assert(blocks.head.isInstanceOf[HeadingNode] && blocks.last.isInstanceOf[ParagraphNode])
    assert(StyleSheet.of(shown).styles == StyleSheet.of(source).styles)
  }

  test("what any other command or a program writes goes into the style as well") {
    val made = samples()
    made.replace(
      ParagraphNode(
        NodeId("p0"),
        Vector(NodeId("t0")),
        FormatSet.of(IndentStart(Length.points(12)))
      )
    )
    assert(formatOf(made, Normal).block.contains(IndentStart.propertyId) && plain(made))
  }
