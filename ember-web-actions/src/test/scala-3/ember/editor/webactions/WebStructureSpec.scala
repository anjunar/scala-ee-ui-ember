package ember.editor.webactions

import ember.editor.actions.*
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.table.TableNode
import ember.editor.web.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** What a page's levels are called, and which of them are offered where. */
final class WebStructureSpec extends AnyFlatSpec with Matchers:

  private final class Page:
    val session: EditorSession       = WebTestKit.session()
    val structure: DocumentStructure =
      new WebAddition().structure(session, ActionText.forLanguage("de"), () => true)

    def titles: Vector[String] = structure.path.levels.map(_.title)
    def chips: Vector[String]  = structure.near.map(_._2)

    def choose(title: String): Unit =
      structure.choose(
        structure.path.levels.find(_.title == title).getOrElse(fail(s"no $title among $titles"))
      ) shouldBe Right(()): Unit

    def format(id: String, format: FormatSet => FormatSet): Unit =
      session.update { tx =>
        tx.document.node(NodeId(id)).foreach {
          case table: TableNode =>
            tx.replace(table.id, table.copy(format = format(table.format))): Unit
          case _ => fail(id)
        }
      }: Unit

  "A page's structure" should "name the way to the caret, and say which level is the current one" in {
    val page = new Page
    caret(page.session, "c1-p-t")
    page.titles shouldBe Vector("Band · Hauptinhalt", "Raster", "Zelle 2", "Absatz")
    page.chips shouldBe Vector("Absatz", "Zelle", "Raster", "Band")
    page.structure.path.chosen shouldBe None
    page.choose("Zelle 2")
    page.structure.path.chosen.map(_.title) shouldBe Some("Zelle 2")
    page.titles should have size 4
  }

  it should "leave a level outwards and inwards, and pass where there is none" in {
    val page = new Page
    caret(page.session, "c1-p-t")
    page.structure.inward().map(_.wasHandled) shouldBe Right(false)
    def outwards() = (
      page.structure.outward().map(_.wasHandled),
      page.structure.path.chosen.map(_.kind)
    )
    outwards() shouldBe (Right(true), Some(LevelKind.GridCell))
    outwards() shouldBe (Right(true), Some(LevelKind.Grid))
    outwards() shouldBe (Right(true), Some(LevelKind.Band))
    outwards() shouldBe (Right(false), Some(LevelKind.Band))
    page.structure.inward().map(_.wasHandled) shouldBe Right(true)
    page.structure.path.chosen shouldBe None
  }

  it should "choose a level another structure of the session has found, as an inspector's" in {
    val page  = new Page
    val other = new WebAddition().structure(page.session, ActionText.forLanguage("en"), () => true)
    caret(page.session, "c1-p-t")
    other.near.find(_._2 == "Grid").foreach((level, _) => page.structure.choose(level))
    page.structure.path.chosen.map(_.title) shouldBe Some("Raster")
  }

  it should "call a grid by its style, and say the shares of its columns where they differ" in {
    val page = new Page
    caret(page.session, "c1-p-t")
    def grid = page.structure.path.levels(1)
    grid.detail shouldBe Some("1 : 2 : 1")
    page.format("grid", _ + ColumnWidths(Vector.fill(3)(px(100))))
    grid.detail shouldBe None
    val style = StyleId.parse("Prices").getOrElse(fail("no id"))
    page.session.dispatch(
      FormatCommands.ModifyStyle,
      StyleNode.of(style, StyleKind.Table, name = "Ansprüche")
    ) should matchPattern { case Right(_) => }
    page.format("grid", _ + TableStyle(style))
    grid.title shouldBe "Raster · Ansprüche"
    grid.subject shouldBe "Raster „Ansprüche“ · 3 Spalten"
  }

  it should "list every band, grid and cell with the mark of its element" in {
    val page = new Page
    page.structure.all.map(level =>
      level.kind -> level.mark.getOrElse(fail("no mark"))
    ) shouldBe Vector(
      LevelKind.Band     -> ("data-ember-band" -> "first"),
      LevelKind.Band     -> ("data-ember-band" -> "m1"),
      LevelKind.Grid     -> ("data-ember-node" -> "grid"),
      LevelKind.GridCell -> ("data-ember-node" -> "c0"),
      LevelKind.GridCell -> ("data-ember-node" -> "c1"),
      LevelKind.GridCell -> ("data-ember-node" -> "c2"),
      LevelKind.Band     -> ("data-ember-band" -> "m2")
    )
    page.structure.all.map(_.key).distinct should have size 7
    page.structure.parts(page.structure.all(2)).map(_.title) shouldBe
      Vector("Zelle 1", "Zelle 2", "Zelle 3")
  }

  it should "show the whole structure or not, which is no step of the history" in {
    val page = new Page
    page.structure.outlined shouldBe false
    page.structure.outline(true) shouldBe Right(())
    page.structure.outlined shouldBe true
  }
