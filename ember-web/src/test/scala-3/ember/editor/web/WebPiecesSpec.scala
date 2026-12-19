package ember.editor.web

import ember.editor.core.*
import ember.editor.document.{DocumentProfile, ProfileAddition}
import ember.editor.format.*
import ember.editor.html.{HtmlExport, HtmlFragment}
import ember.editor.richtext.*
import ember.editor.sdt.*
import ember.editor.section.*
import ember.editor.table.{TableCellNode, TableNode, TableRowNode}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Pieces of pages (W4.3 of the add-ins' plan): what is put in on one device stands on the other at
  * the place that corresponds to it.
  */
final class WebPiecesSpec extends AnyFlatSpec with Matchers:

  import Pages.{plain as _, *}
  import WebTestKit.px

  private val title = block("title", paragraph("h", "Title"))
  private val intro = block("intro", paragraph("i", "First"), paragraph("j", "Second"))
  private val more  = block("more", paragraph("m", "More"))

  private val shaded = FormatSet.of(BandBackground(fill = Some(Color.rgb(0x102030))))
  private val padded = FormatSet.of(BandPadding(top = Length.pixels(40)))

  private def place(id: String, region: String): Vector[EditorNode] =
    Vector(RegionBlockNode.empty(NodeId(id), keyed(region)))

  private def band(id: String, look: FormatSet): Vector[EditorNode] =
    Vector(SectionNode(NodeId(id), look + SectionBreak(SectionStart.Continuous)))

  private def grid(id: String, regions: String*): Vector[EditorNode] =
    val cells = regions.indices.map(n => NodeId(s"$id-c$n")).toVector
    Vector(
      TableNode(
        NodeId(id),
        Vector(NodeId(s"$id-r")),
        header = false,
        format = FormatSet.of(GridLayout())
      ),
      TableRowNode(NodeId(s"$id-r"), cells)
    ) ++ regions.zip(cells).flatMap { (region, cell) =>
      TableCellNode(cell, Vector(NodeId(s"${cell.value}-p")), header = false) +:
        place(s"${cell.value}-p", region)
    }

  private def editor(layout: Document, content: Region*): PageEditor = new PageEditor(
    layout,
    content.toVector,
    Vector(WebProfile.addition()),
    new PageBlocks(layout = WebCommands.isGrid)
  )

  /** A document of the same profile as the editors', with this look of its first band. */
  private def laid(first: FormatSet, blocks: Vector[EditorNode]*): Document =
    styled(first, Vector.empty, blocks*)

  /** The layout every new page has. */
  private lazy val plain: Document = laid(FormatSet.empty, Vector(RegionRestNode.empty))

  /** The same with a style sheet of these styles. */
  private def styled(
      first: FormatSet,
      styles: Vector[StyleNode],
      blocks: Vector[EditorNode]*
  ): Document =
    val schema = editor(Pages.plain).page.schema
    val setup  = Option.when(first.nonEmpty)(FirstSectionNode(FirstSectionNode.fixedId, first))
    val sheet  = Option.when(styles.nonEmpty)(StyleSheetNode.of(StyleFormat.empty, styles))
    val parts  = setup.toVector ++ sheet
    val body   = blocks.toVector
    Document
      .build(
        schema,
        root,
        (RootNode(root, body.map(_.head.id)) +: body.flatten) ++
          (HeadNode(head, parts.map(_.id)) +: (parts ++ styles)),
        Some(head)
      )
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)

  private val rest = Vector(RegionRestNode.empty)

  // A picture beside a text, on a desktop in a grid, on a phone one below the other and darker.
  private val text         = block("text", paragraph("t", "Words"))
  private val side         = block("side", paragraph("s", "Beside"))
  private val desktopPiece = piece(laid(padded, grid("g", "text", "side"), rest))
  private val mobilePiece  = piece(laid(shaded, place("a", "text"), place("b", "side"), rest))

  private def piece(layout: Document): Document = right(Regions.compose(layout, Vector(text, side)))

  private def done[A](result: Either[OperationError, A]): A =
    result.fold(error => fail(error.render), identity)

  private def put(page: PageEditor): WebPiece =
    val names = PagePiece.names(page.page, Vector(text.key, side.key))
    page.run(WebCommands.InsertPiece, WebPiece(desktopPiece, names)) shouldBe CommandResult.Handled
    WebPiece(mobilePiece, names)

  private def looks(page: Document): Vector[FormatSet] =
    val first = FirstSectionNode.of(page).fold(FormatSet.empty)(_.setup)
    first +: page
      .childrenOf(page.rootId)
      .flatMap(page.node)
      .collect { case marker: SectionNode => marker.setup - SectionBreak.propertyId }

  private def outline(page: Document): String =
    val (layout, content) = right(Regions.split(page))
    editor(layout, content*).outline

  /** The other device's page once the piece of it is in, as the author's page has it now. */
  private def other(page: PageEditor, layout: Document, piece: WebPiece): Document =
    val order  = page.contentNow.map((key, _) => RegionKey(key))
    val before = order.takeWhile(key => !piece.keys.values.toSet(key))
    val old    = page.split._2.filterNot(region => piece.keys.values.toSet(region.key))
    done(WebPieces.into(right(Regions.compose(layout, old)), piece, before))

  private val two = "table<tablerow<tablecell<text[Words]> tablecell<side[Beside]>>>"

  // ---------------------------------------------------------------------------------------------
  // Where it goes
  // ---------------------------------------------------------------------------------------------

  "A piece" should "stand behind the region of the caret, on the other device as well" in {
    val page = editor(plain, title, intro, more)
    page.caret("First", 2)
    val mobile = put(page)
    page.outline shouldBe
      s"title[Title] intro[First Second] section<> $two section<> rest(more[More])"
    looks(page.page) shouldBe Vector(FormatSet.empty, padded, FormatSet.empty)

    val there = other(page, plain, mobile)
    outline(there) shouldBe "title[Title] intro[First Second] section<> text[Words] side[Beside] " +
      "section<> rest(more[More])"
    looks(there) shouldBe Vector(FormatSet.empty, shaded, FormatSet.empty)
    page.contentNow.map(_._1) shouldBe Vector("title", "intro", "text", "side", "more")
    right(Regions.split(there))._2.map(_.key.value) shouldBe page.contentNow.map(_._1)
  }

  it should "have the caret, and go with an undo" in {
    val page = editor(plain, title, intro)
    page.caret("Title", 0)
    val was = page.outline
    put(page)
    page.write("New ")
    page.outline should include("text[New Words]")
    page.undo()
    page.undo()
    page.outline shouldBe was
    looks(page.page) shouldBe Vector(FormatSet.empty)
  }

  it should "begin a page nobody wrote on yet, with the text behind it" in {
    val page = editor(plain)
    page.caretAt(Point.textBefore(Flow.firstRunIn(page.page, page.page.rootId).get, 0))
    val mobile = put(page)
    // The place to write in has the first name until somebody writes there.
    page.outline shouldBe s"${two.replace("text[", "text-2[")} section<> rest(text[_])"
    looks(page.page) shouldBe Vector(padded, FormatSet.empty)
    looks(other(page, plain, mobile)) shouldBe Vector(shaded, FormatSet.empty)
  }

  it should "come after a band that was arranged as one thing" in {
    val arranged = laid(
      shaded,
      place("t", "title"),
      place("i", "intro"),
      band("text-band", FormatSet.empty),
      rest
    )
    val page = editor(arranged, title, intro, more)
    page.caret("Title", 5)
    val mobile = put(page)
    page.outline shouldBe
      s"title[Title] intro[First Second] section<> $two section<> rest(more[More])"
    looks(page.page) shouldBe Vector(shaded, padded, FormatSet.empty)
    // On the other device nothing was arranged: there it comes behind what it comes behind here.
    outline(other(page, plain, mobile)) shouldBe
      "title[Title] intro[First Second] section<> text[Words] side[Beside] section<> rest(more[More])"
  }

  it should "stand in front of everything where no region is before it" in {
    val page = editor(laid(FormatSet.empty, place("t", "title"), rest), title, more)
    val into = done(WebPieces.into(page.page, WebPiece(mobilePiece), Vector.empty))
    outline(into) shouldBe "text[Words] side[Beside] section<> title[Title] rest(more[More])"
    looks(into) shouldBe Vector(shaded, FormatSet.empty)
  }

  it should "stand behind the last region the other device shows" in {
    val page = editor(plain, title, intro, more)
    page.run(RegionCommands.Hide, intro.key) shouldBe CommandResult.Handled
    val phone = page.layoutNow
    page.undo()
    page.caret("Second", 1)
    val mobile = put(page)
    outline(other(page, phone, mobile)) shouldBe
      "title[Title] section<> text[Words] side[Beside] section<> rest(more[More])"
  }

  it should "get other names for its regions where the page has them" in {
    val page = editor(plain, title)
    page.caret("Title", 5)
    put(page)
    page.caret("Beside", 6)
    val mobile = put(page)
    mobile.keys.values.map(_.value).toSet shouldBe Set("text-2", "side-2")
    page.contentNow.map(_._1) shouldBe Vector("title", "text", "side", "text-2", "side-2")
    Regions.freeText(page.layoutNow) shouldBe empty
  }

  it should "bring the styles the page does not have, with those they are based on" in {
    def style(name: String, size: Int, base: Option[String] = None) = StyleNode.of(
      StyleId(name),
      StyleKind.Paragraph,
      name,
      basedOn = base.map(StyleId(_)),
      format = StyleFormat(marks = MarkSet.of(FontSize.points(size)))
    )
    val ours   = Vector(style("Body", 11), style("Lead", 20, Some("Body")), style("Hint", 9))
    val theirs = Vector(style("Body", 12))
    val large  = FormatSet.of(ParagraphStyle(StyleId("Lead")))
    val lead   = block(
      "lead",
      Vector(ParagraphNode(NodeId("l"), Vector(NodeId("lt")), large), Pages.text("lt", "Large"))
    )
    val from  = right(Regions.compose(styled(FormatSet.empty, ours, rest), Vector(lead)))
    val taken = done(WebPieces.bandsOf(from, Set(lead.key)))
    StyleSheet.of(taken).styles.map(_.name) shouldBe Vector("Body", "Lead")

    val page = editor(styled(FormatSet.empty, theirs, rest), title)
    page.caret("Title", 5)
    page.run(WebCommands.InsertPiece, WebPiece(taken)) shouldBe CommandResult.Handled
    StyleSheet.of(page.page).styles shouldBe Vector(
      style("Body", 12),
      style("Lead", 20, Some("Body"))
    )
  }

  // ---------------------------------------------------------------------------------------------
  // Taking one
  // ---------------------------------------------------------------------------------------------

  "The bands of a selection" should "be a piece, and what another device makes of them its twin" in {
    val page = editor(plain, title, intro, more)
    page.caret("First", 2)
    val mobile = put(page)
    val there  = other(page, plain, mobile)
    page.caret("Beside", 0)
    val here = done(WebPieces.bandsAt(page.page, page.session.selection))
    outline(here) shouldBe s"$two rest()"
    looks(here) shouldBe Vector(padded)

    val keys = right(Regions.split(here))._2.map(_.key).toSet
    val twin = done(WebPieces.bandsOf(there, keys))
    outline(twin) shouldBe "text[Words] side[Beside] rest()"
    looks(twin) shouldBe Vector(shaded)
  }

  "A picture in a region" should "reach the edges of the cell the region stands in" in {
    val room  = CellMargins(CellSpace(px(20), px(24), px(20), px(24)))
    val cards = grid("g", "card").map {
      case cell: TableCellNode => cell.copy(format = FormatSet.of(room, Corners(px(16))))
      case other               => other
    }
    val top  = ParagraphNode(NodeId("top"), Vector(NodeId("top-t")), FormatSet.of(Flush()))
    val card = block("card", Vector(top, Pages.text("top-t", "Top")), paragraph("under", "Under"))
    val page = right(Regions.compose(laid(FormatSet.empty, cards, rest), Vector(card)))
    val profile = new DocumentProfile(additions =
      Vector(
        WebProfile.addition(),
        ProfileAddition("regions", _ => Vector(SdtExtension()), SdtJson.json, SdtHtml.html)
      )
    )
    def all(fragment: HtmlFragment): Vector[HtmlFragment.Element] = fragment match
      case element: HtmlFragment.Element => element +: element.children.flatMap(all)
      case _                             => Vector.empty
    val styles = HtmlExport
      .fragments(page, profile.html)
      .getOrElse(fail("a node without a shape"))
      .flatMap(all)
      .map(_.presentation.map(one => one.property.name -> one.value).toMap)
    styles.filter(_.get("margin-top").contains("-20px")).map(_.get("margin-left")) shouldBe
      Vector(Some("-24px"))
    styles.filter(_.contains("border-radius")).map(_.get("overflow")) shouldBe Vector(Some("clip"))
  }

  "The bands of a page" should "take what stands in the rest, and only what is asked for" in {
    val page = editor(plain, title, intro, more)
    page.caret("First", 0)
    outline(done(WebPieces.bandsAt(page.page, page.session.selection))) shouldBe
      "title[Title] intro[First Second] more[More] rest()"
    outline(done(WebPieces.bandsOf(page.page, Set(keyed("intro"))))) shouldBe
      "intro[First Second] rest()"
  }
