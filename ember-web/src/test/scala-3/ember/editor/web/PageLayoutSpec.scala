package ember.editor.web

import ember.editor.core.*
import ember.editor.richtext.Flow
import ember.editor.sdt.*
import ember.editor.table.TableCommands
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Bands and grids between the regions of a page: the blocks that arrange a page for one device. */
final class PageLayoutSpec extends AnyFlatSpec with Matchers:

  import Pages.*

  private val title = line("title", "Title")
  private val intro = block("intro", paragraph("i", "First"), paragraph("j", "Second"))
  private val more  = block("more", paragraph("m", "More"))

  private def editor(content: Region*): PageEditor = new PageEditor(
    plain,
    content.toVector,
    Vector(WebProfile.addition()),
    new PageBlocks(layout = WebCommands.isGrid)
  )

  private def band(page: PageEditor): Unit =
    page.run(WebCommands.InsertBand, FormatSet.empty) shouldBe CommandResult.Handled

  private def grid(page: PageEditor, columns: Int): Unit =
    page.run(TableCommands.InsertFormattedTable, WebCommands.grid(columns)) shouldBe
      CommandResult.Handled

  // ---------------------------------------------------------------------------------------------
  // Bands
  // ---------------------------------------------------------------------------------------------

  "A new band" should "come after the rest, with a line to write in" in {
    val page = editor(title, intro)
    page.caret("Second", 6)
    band(page)
    page.outline shouldBe "rest(title[Title] intro[First Second]) section<> _"
    page.write("Below")
    page.outline should fullyMatch regex
      """rest\(title\[Title\] intro\[First Second\]\) section<> r-\w+\[Below\]"""
    page.contentNow.map(_._2) shouldBe Vector("Title", "First|Second", "Below")
  }

  it should "stand there on a page nobody wrote on yet" in {
    val page = editor()
    page.caretAt(Point.textBefore(Flow.firstRunIn(page.page, page.page.rootId).get, 0))
    band(page)
    page.write("Below")
    page.outline should fullyMatch regex """rest\(text\[_\]\) section<> r-\w+\[Below\]"""
  }

  it should "belong to the layout, and go with an undo" in {
    val page = editor(intro)
    page.caret("First", 0)
    val was = page.outline
    band(page)
    page.contentNow.map(_._2) shouldBe Vector("First|Second")
    page.layoutNow.childrenOf(page.page.rootId).length shouldBe 3
    page.undo()
    page.outline shouldBe was
  }

  it should "leave its regions to the page when it is deleted" in {
    val page = editor(intro)
    page.caret("First", 0)
    band(page)
    page.write("Below")
    page.run(WebCommands.DeleteBand)
    page.outline should fullyMatch regex """rest\(intro\[First Second\] r-\w+\[Below\]\)"""
  }

  it should "change places with the one that has the rest" in {
    val page = editor(intro)
    page.caret("First", 0)
    band(page)
    page.write("Below")
    page.run(WebCommands.MoveBand, BandMove.Up)
    page.outline should fullyMatch regex
      """r-\w+\[Below\] section<> rest\(intro\[First Second\]\)"""
  }

  // ---------------------------------------------------------------------------------------------
  // Grids
  // ---------------------------------------------------------------------------------------------

  private val two = "table<tablerow<tablecell<_> tablecell<_>>>"

  "A grid" should "stand before the rest, with the regions the author had before it" in {
    val page = editor(title, intro, more)
    page.caret("Second", 6)
    grid(page, 2)
    page.outline shouldBe s"title[Title] intro[First Second] $two rest(more[More])"
  }

  it should "divide the text it comes between" in {
    val page = editor(intro, more)
    page.caret("First", 5)
    grid(page, 2)
    page.outline should fullyMatch regex
      s"""intro\\[First\\] $two rest\\(r-\\w+\\[Second\\] more\\[More\\]\\)"""
    page.contentNow.map(_._2) shouldBe Vector("First", "Second", "More")
    page.undo()
    page.outline shouldBe "rest(intro[First Second] more[More])"
  }

  it should "hold regions, one for what is written in each cell" in {
    val page = editor(intro)
    page.caret("Second", 6)
    grid(page, 2)
    page.write("Left")
    page.outline should include regex """tablecell<r-\w+\[Left\]> tablecell<_>"""
    page.contentNow.map(_._2) shouldBe Vector("First|Second", "Left")
    Regions.freeText(page.layoutNow) shouldBe empty
  }

  it should "stand in a cell of another one" in {
    val page = editor(intro)
    page.caret("Second", 6)
    grid(page, 2)
    page.write("Left")
    grid(page, 2)
    page.outline should include regex s"""tablecell<r-\\w+\\[Left\\] $two.*> tablecell<_>"""
    page.contentNow.map(_._2) shouldBe Vector("First|Second", "Left")
  }

  it should "stand in a band" in {
    val page = editor(intro)
    page.caret("First", 0)
    band(page)
    grid(page, 2)
    page.write("Left")
    page.outline should fullyMatch regex
      """rest\(intro\[First Second\]\) section<> .*tablecell<r-\w+\[Left\]> tablecell<_>.*"""
  }

  it should "begin a page" in {
    val page = editor()
    page.caretAt(Point.textBefore(Flow.firstRunIn(page.page, page.page.rootId).get, 0))
    grid(page, 2)
    page.write("Left")
    page.contentNow.map(_._2) shouldBe Vector("Left")
    page.outline should fullyMatch regex
      """table<tablerow<tablecell<r-\w+\[Left\]> tablecell<_>>> rest\(.*\[_\]\)"""
  }
