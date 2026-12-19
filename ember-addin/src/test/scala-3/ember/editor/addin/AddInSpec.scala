package ember.editor.addin

import ember.editor.clipboard.*
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, ProfileAddition}
import ember.editor.format.DefaultTemplate
import ember.editor.history.{History, HistoryCommands}
import ember.editor.html.*
import ember.editor.json.*
import ember.editor.richtext.*
import ember.editor.table.{TableCellNode, TableNode, TableRowNode}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

import scala.util.Random

/** Parts of add-ins in a document: those this application knows and those it does not, their
  * commands, the rule about their settings, JSON, HTML and the clipboard.
  */
final class AddInSpec extends AnyFlatSpec with Matchers:

  import ShopAddIn.{Price, ProductList}

  private val shop = AddInRegistry(ShopAddIn)

  private def profileOf(registry: AddInRegistry): DocumentProfile =
    new DocumentProfile(additions =
      Vector(
        ProfileAddition(
          "add-ins",
          AddInExtension.all(registry, _),
          AddInJson.of(registry),
          AddInHtml.of(registry)
        )
      )
    )

  private val root = NodeId("root")

  private def paragraph(name: String, text: String): Vector[EditorNode] =
    Vector(
      ParagraphNode(NodeId(name), Vector(NodeId(s"$name-t"))),
      TextNode(NodeId(s"$name-t"), text)
    )

  private final class Opened(registry: AddInRegistry, nodes: Vector[EditorNode]):
    val profile: DocumentProfile     = profileOf(registry)
    val history: History             = new History()
    private val generator            = NodeIdGenerator.sequential("g")
    val resolved: ResolvedExtensions = ExtensionResolver
      .resolve(profile.extensions(generator) ++ Vector(history, ClipboardExtension(generator)))
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

    private val template = DefaultTemplate.nodes
    private val head     = NodeId("head")

    val session: EditorSession = open(
      Document
        .build(
          resolved.schema,
          root,
          nodes ++ (HeadNode(head, template.collect { case part: HeadPartNode => part.id }) +:
            template),
          Some(head)
        )
        .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)
    )

    def open(document: Document): EditorSession = EditorSession
      .create(document, resolved, resolved.sessionConfig(errorSink = error => fail(error.render)))
      .fold(error => fail(error.toString), identity)

    def read(json: String): Document = DocumentJson
      .decodeString(json, resolved.schema, profile.json)
      .fold(errors => fail(errors.map(_.render).mkString("; ")), _.document)

    def write(document: Document = session.document): String = DocumentJson
      .encodeToString(document, profile.json)
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

    def caret(run: String, offset: Int): Unit =
      select(RangeSelection.caret(Point.textBefore(NodeId(run), offset)))

    def select(selection: Selection): Unit =
      session.update(_.select(selection): Unit).fold(error => fail(error.render), _ => ())

    def exec[A](command: EditorCommand[A], payload: A): CommandResult =
      session.dispatch(command, payload).fold(error => fail(error.render), _.result)

    def blocks: Vector[String] =
      session.document.childrenOf(root).flatMap(session.document.node).map {
        case part: PartBlockNode => s"[${part.payload.alt}]"
        case other               =>
          session.document
            .childrenOf(other.id)
            .flatMap(session.document.node)
            .map {
              case text: TextNode       => text.text
              case part: PartInlineNode => s"[${part.payload.alt}]"
              case _                    => "?"
            }
            .mkString
      }

    def part: PartNode = PartNode.all(session.document) match
      case Vector(one) => one
      case other       => fail(s"${other.length} parts")

  private def body(blocks: (String, String)*): Vector[EditorNode] =
    RootNode(root, blocks.map((name, _) => NodeId(name)).toVector) +:
      blocks.toVector.flatMap(paragraph(_, _))

  private def open(blocks: (String, String)*): Opened = new Opened(shop, body(blocks*))

  // -------------------------------------------------------------------------------------------
  // The records of an add-in
  // -------------------------------------------------------------------------------------------

  private def records(id: String, kinds: RecordSource*): AddIn = new AddIn:
    val manifest                               = AddInManifest(AddInId(id), "1", id)
    override val sources: Vector[RecordSource] = kinds.toVector

  private val product =
    RecordSource("shop-product", "Products", Vector(RecordField("title", "Title")))

  "The kinds of records" should "be found by their name, with the add-in they belong to" in {
    val (library, store) =
      (records("library", RecordSource("book", "Books", Vector.empty)), records("store", product))
    val known = AddInRegistry(library, store)
    known.source("shop-product") shouldBe Some(store -> product)
    known.source("book").map(_._1) shouldBe Some(library)
    known.source("film") shouldBe None
    product.field("title").map(_.title) shouldBe Some("Title")
    product.field("price") shouldBe None
    ShopAddIn.sources shouldBe empty
  }

  it should "be there once, and so should the fields of each" in {
    def problem(addIns: AddIn*): String =
      (the[EditorContractViolation] thrownBy AddInRegistry(addIns*)).getMessage
    problem(records("one", product), records("two", product)) should
      include("the records `shop-product` are there twice")
    val twice = RecordSource(product.kind, product.title, product.fields ++ product.fields)
    problem(records("one", twice)) should
      include("the records `shop-product` have the field `title` twice")
  }

  it should "be named in the words of whoever asks, and only when somebody does" in {
    var language                     = Option.empty[String]
    def worded(word: String): String =
      s"$word (${language.getOrElse(fail("nobody has asked for a title yet"))})"
    val known = AddInRegistry(
      records(
        "store",
        RecordSource(
          "shop-product",
          worded("Products"),
          Vector(RecordField("title", worded("Title")))
        )
      )
    )
    val source = known.source("shop-product").map(_._2).get
    language = Some("en")
    source.title shouldBe "Products (en)"
    language = Some("de")
    source.title shouldBe "Products (de)"
    source.fields.map(_.title) shouldBe Vector("Title (de)")
  }

  // -------------------------------------------------------------------------------------------
  // An add-in this application does not have
  // -------------------------------------------------------------------------------------------

  private val strange = PartPayload(
    PartKey("com.example.map.route"),
    7,
    JsonValue.obj(
      "from"  -> JsonValue.Str("Köln <\"&\u2028"),
      "stops" -> JsonValue.arr(Vector(JsonValue.num(1), JsonValue.Num(52.5200066), JsonValue.Null)),
      "deep"  -> JsonValue.obj("empty" -> JsonValue.obj(), "on" -> JsonValue.Bool(true)),
      "big"   -> JsonValue.Num(1.0e21)
    ),
    "A route from Köln"
  )

  private val inLine = PartPayload(strange.key, strange.version, strange.settings, "the map")

  private val strangeBody: Vector[EditorNode] =
    Vector[EditorNode](
      RootNode(root, Vector(NodeId("p0"), NodeId("b"), NodeId("p1"))),
      PartBlockNode(NodeId("b"), strange),
      ParagraphNode(NodeId("p1"), Vector(NodeId("p1-t"), NodeId("i"), NodeId("p1-u"))),
      TextNode(NodeId("p1-t"), "See "),
      PartInlineNode(NodeId("i"), inLine, MarkSet.of(StandardMarks.Strong)),
      TextNode(NodeId("p1-u"), ".")
    ) ++ paragraph("p0", "Where to go")

  "A document with parts of an unknown add-in" should "load and save unchanged" in {
    val opened = new Opened(AddInRegistry.empty, strangeBody)
    val json   = opened.write()
    val back   = opened.read(json)
    PartNode.all(back).map(_.payload) shouldBe Vector(strange, inLine)
    opened.write(back) shouldBe json
  }

  it should "keep them through edits around them and through undo" in {
    val opened = new Opened(AddInRegistry.empty, strangeBody)
    val before = PartNode.all(opened.session.document)
    opened.caret("p0-t", 5)
    opened.exec(RichText.InsertText, " and how") shouldBe CommandResult.Handled
    opened.exec(RichText.InsertParagraph, ()) shouldBe CommandResult.Handled
    PartNode.all(opened.session.document) shouldBe before

    opened.select(NodeSelection(Set(NodeId("b"))))
    opened.exec(RichText.DeleteBackward, ()) shouldBe CommandResult.Handled
    PartNode.all(opened.session.document) shouldBe before.drop(1)
    opened.exec(HistoryCommands.Undo, ()) shouldBe CommandResult.Handled
    PartNode.all(opened.session.document) shouldBe before
  }

  it should "read them as unknown, and show their name and their words" in {
    AddInRegistry.empty.read(strange) shouldBe PartReading.Unknown
    shop.read(strange) shouldBe PartReading.Unknown
    AddInHtml.label(shop, strange) shouldBe "com.example.map.route: A route from Köln"
    val opened = new Opened(shop, strangeBody)
    opened.exec(AddInCommands.InsertPart, strange) shouldBe CommandResult.Pass
  }

  "Every document with parts" should "be the same after JSON, whatever the settings" in {
    val random = new Random(20261218)

    def value(depth: Int): JsonValue = random.nextInt(if depth > 4 then 4 else 6) match
      case 0 => JsonValue.Null
      case 1 => JsonValue.Bool(random.nextBoolean())
      case 2 =>
        if random.nextBoolean() then JsonValue.num(random.nextInt())
        else JsonValue.Num(random.nextGaussian() * math.pow(10, random.nextInt(30) - 15))
      case 3 => JsonValue.Str(random.nextString(random.nextInt(6)).filterNot(_.isSurrogate))
      case 4 => JsonValue.arr(Vector.fill(random.nextInt(4))(value(depth + 1)))
      case _ => settings(depth + 1)

    def settings(depth: Int): JsonValue.Obj =
      JsonValue.Obj(Vector.tabulate(random.nextInt(4))(index => s"k$index" -> value(depth)))

    (1 to 200).foreach { round =>
      val payload = PartPayload(
        PartKey(s"lab.part-$round"),
        1 + random.nextInt(9),
        settings(1),
        random.nextString(3).filterNot(_.isSurrogate)
      )
      val opened = new Opened(
        shop,
        Vector[EditorNode](
          RootNode(root, Vector(NodeId("b"), NodeId("p0"))),
          PartBlockNode(NodeId("b"), payload)
        ) ++ paragraph("p0", "x")
      )
      val json = opened.write()
      opened.read(json).node(NodeId("b")) shouldBe Some(PartBlockNode(NodeId("b"), payload))
      opened.write(opened.read(json)) shouldBe json
    }
  }

  // -------------------------------------------------------------------------------------------
  // Reading
  // -------------------------------------------------------------------------------------------

  "The registry" should "read a known part, also one with older settings" in {
    shop.read(PartPayload.of(ProductList, Products("shoes", 3))) shouldBe
      PartReading.Known(ProductList, Products("shoes", 3))
    val older =
      PartPayload(ProductList.key, 1, JsonValue.obj("group" -> JsonValue.Str("hats")), "Hats")
    shop.read(older) shouldBe PartReading.Known(ProductList, Products("hats", 6))
  }

  it should "leave settings of a newer version alone" in {
    val newer = PartPayload(ProductList.key, 3, JsonValue.obj("x" -> JsonValue.num(1)), "Later")
    shop.read(newer) shouldBe PartReading.Newer(ProductList)
    val opened = open("p0" -> "One")
    opened.session
      .update(_.insert(root, 1, PartBlockNode(NodeId("b"), newer)): Unit)
      .isRight shouldBe true
    opened.part.payload shouldBe newer
  }

  it should "say which settings cannot be read" in {
    val broken = PartPayload(ProductList.key, 2, JsonValue.obj("limit" -> JsonValue.num(0)), "?")
    shop.read(broken) match
      case PartReading.Invalid(part, error) =>
        part shouldBe ProductList
        error.message should include("shop.products")
        error.message should include("category")
      case other => fail(other.toString)
  }

  "A setting with a few known words" should "be one of them" in {
    val at                  = DiagnosticPath.field("settings")
    def read(value: String) = SettingsCodec
      .choice(JsonValue.obj("look" -> JsonValue.Str(value)), "look", Vector("grid", "row"), at)
    read("row") shouldBe Right("row")
    read("pile") shouldBe Left(DecodeError.InvalidValue("pile", at.field("look")))
    SettingsCodec.choice(JsonValue.obj(), "look", Vector("grid"), at).isLeft shouldBe true
  }

  "A setting with several entries" should "be read in order, or say which one cannot be" in {
    val at                        = DiagnosticPath.field("settings")
    def read(entries: JsonValue*) = SettingsCodec
      .list(JsonValue.obj("pictures" -> JsonValue.arr(entries)), "pictures", at)(_.string("alt", _))
    def picture(alt: String) = JsonValue.obj("alt" -> JsonValue.Str(alt))
    read(picture("One"), picture("Two")) shouldBe Right(Vector("One", "Two"))
    read() shouldBe Right(Vector.empty)
    read(picture("One"), JsonValue.obj()) shouldBe
      Left(DecodeError.MissingField("alt", at.field("pictures").index(1)))
    read(JsonValue.Str("One")).isLeft shouldBe true
  }

  "A registry" should "refuse two of a kind and a part of another add-in" in {
    an[EditorContractViolation] should be thrownBy AddInRegistry(ShopAddIn, ShopAddIn)
    val other = new AddIn:
      val manifest: AddInManifest             = AddInManifest(AddInId("other"), "1", "Other")
      override val parts: Vector[PartType[?]] = Vector(Price)
    val problem = the[EditorContractViolation] thrownBy AddInRegistry(other)
    problem.getMessage should include("shop.price")
  }

  it should "offer what the filter lets through" in {
    shop.offered(AddInFilter.all).map(_._2.key.value) shouldBe Vector("shop.products", "shop.price")
    shop.offered((_, part) => part.placement == Placement.Inline).map(_._2) shouldBe Vector(Price)
    shop.offered((addIn, _) => addIn.manifest.id != AddInId("shop")) shouldBe Vector.empty
  }

  "Names" should "be lower-case words joined by dots" in {
    AddInId.parse("com.example.shop-2").map(_.value) shouldBe Some("com.example.shop-2")
    Vector("", "Shop", "shop.", ".shop", "2shop", "shop list", "shöp", "a" * 121)
      .flatMap(AddInId.parse) shouldBe Vector.empty
    PartKey.parse("com.example.shop.list") shouldBe Some(
      PartKey(AddInId("com.example.shop"), "list")
    )
    PartKey.parse("shop") shouldBe None
  }

  "A payload" should "keep its bounds" in {
    val key                                                         = PartKey("lab.part")
    def parse(settings: JsonValue.Obj): Either[String, PartPayload] =
      PartPayload.parse(key, 1, settings, "")
    parse(JsonValue.obj("a" -> JsonValue.Str("x" * 99_990))).isRight shouldBe true
    parse(JsonValue.obj("a" -> JsonValue.Str("x" * 100_000))).isLeft shouldBe true
    parse(JsonValue.obj("a" -> JsonValue.Num(Double.NaN))).isLeft shouldBe true
    val deep = (1 to 30).foldLeft(JsonValue.obj())((inner, _) => JsonValue.obj("a" -> inner))
    parse(deep).isLeft shouldBe true
    PartPayload.parse(key, 0, JsonValue.obj(), "").isLeft shouldBe true
    PartPayload.parse(key, 1, JsonValue.obj(), "x" * 10_001).isLeft shouldBe true
    an[EditorContractViolation] should be thrownBy PartPayload(key, 0, JsonValue.obj(), "")
  }

  it should "be refused by the reader of JSON when it breaks them" in {
    val opened = open("p0" -> "One")
    val json   = opened.write(
      opened.read(new Opened(shop, strangeBody).write())
    )
    def errors(changed: String): Vector[DecodeError] =
      changed should not be json
      DocumentJson
        .decodeString(changed, opened.resolved.schema, opened.profile.json)
        .swap
        .getOrElse(
          fail("It loads.")
        )
    errors(
      json.replace("\"version\":7,\"settings\"", "\"version\":0,\"settings\"")
    ) should not be empty
    errors(json.replace("com.example.map", "Com.example.map")).map(_.message).mkString should
      include("Com.example.map.route")
  }

  // -------------------------------------------------------------------------------------------
  // Commands
  // -------------------------------------------------------------------------------------------

  private val shoes = PartPayload.of(ProductList, Products("shoes"))

  "Inserting a block part" should "put it after the caret's block and select it" in {
    val opened = open("p0" -> "One", "p1" -> "Two")
    opened.caret("p0-t", 2)
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("One", "[Products of shoes]", "Two")
    opened.session.selection shouldBe Some(NodeSelection(Set(opened.part.id)))
  }

  it should "put it before a block whose start the caret is at, and take an empty line's place" in {
    val opened = open("p0" -> "One", "p1" -> "")
    opened.caret("p0-t", 0)
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("[Products of shoes]", "One", "")
    opened.caret("p1-t", 0)
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("[Products of shoes]", "One", "[Products of shoes]", "")
  }

  it should "leave a line behind the last one, go behind a selected part, and to the end" in {
    val opened = open("p0" -> "One")
    opened.caret("p0-t", 3)
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("One", "[Products of shoes]", "")
    val hats = PartPayload.of(ProductList, Products("hats"))
    opened.exec(AddInCommands.InsertPart, hats) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("One", "[Products of shoes]", "[Products of hats]", "")

    val unselected = open("p0" -> "One")
    unselected.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    unselected.blocks shouldBe Vector("One", "[Products of shoes]", "")
  }

  it should "be one step of the history" in {
    val opened = open("p0" -> "One")
    val before = opened.write()
    opened.caret("p0-t", 3)
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    opened.exec(HistoryCommands.Undo, ()) shouldBe CommandResult.Handled
    opened.write() shouldBe before
    opened.exec(HistoryCommands.Redo, ()) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("One", "[Products of shoes]", "")
  }

  "Inserting an inline part" should "split the text and leave the caret behind it" in {
    val opened = open("p0" -> "Only now")
    opened.caret("p0-t", 5)
    opened.exec(
      AddInCommands.InsertPart,
      PartPayload.of(Price, "42")
    ) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("Only [42 EUR]now")
    opened.exec(AddInCommands.InsertPart, PartPayload.of(Price, "7")) shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("Only [42 EUR][7 EUR]now")
    opened.exec(RichText.InsertText, "!") shouldBe CommandResult.Handled
    opened.blocks shouldBe Vector("Only [42 EUR][7 EUR]!now")
  }

  it should "pass where there is no text" in {
    val opened = open("p0" -> "One")
    opened.exec(AddInCommands.InsertPart, PartPayload.of(Price)) shouldBe CommandResult.Pass
  }

  "Changing a part" should "write its settings, version and words in one step" in {
    val opened = open("p0" -> "One")
    val older  =
      PartPayload(ProductList.key, 1, JsonValue.obj("group" -> JsonValue.Str("hats")), "Hats")
    opened.session.update(_.insert(root, 1, PartBlockNode(NodeId("b"), older)): Unit)
    opened.part.payload shouldBe older

    val change = PartChange.of(NodeId("b"), ProductList, Products("caps", 2))
    opened.exec(AddInCommands.ChangePart, change) shouldBe CommandResult.Handled
    opened.part.payload shouldBe PartPayload.of(ProductList, Products("caps", 2))
    opened.part.payload.version shouldBe 2
    opened.part.alternativeText shouldBe "Products of caps"
    opened.exec(HistoryCommands.Undo, ()) shouldBe CommandResult.Handled
    opened.part.payload shouldBe older
  }

  it should "pass for another node or another part" in {
    val opened = open("p0" -> "One")
    opened.caret("p0-t", 1)
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    opened.exec(AddInCommands.ChangePart, PartChange.of(NodeId("p0"), Price, "1")) shouldBe
      CommandResult.Pass
    opened.exec(AddInCommands.ChangePart, PartChange.of(opened.part.id, Price, "1")) shouldBe
      CommandResult.Pass
  }

  // -------------------------------------------------------------------------------------------
  // The rule
  // -------------------------------------------------------------------------------------------

  private val broken =
    PartPayload(ProductList.key, 2, JsonValue.obj("category" -> JsonValue.num(1)), "Broken")

  "A commit with settings the part cannot read" should "be refused" in {
    val opened = open("p0" -> "One")
    val before = opened.session.document
    opened.session.update(_.insert(root, 1, PartBlockNode(NodeId("b"), broken)): Unit) match
      case Left(UpdateError.RuleRejected(name, error)) =>
        name shouldBe "addin.readable-settings"
        error.message should include("shop.products")
      case other => fail(other.toString)
    opened.session.dispatch(AddInCommands.InsertPart, broken).isLeft shouldBe true
    opened.session.document shouldBe before
  }

  "A document that came with such settings" should "load, and be edited around them" in {
    val opened = new Opened(
      shop,
      Vector[EditorNode](
        RootNode(root, Vector(NodeId("p0"), NodeId("b"))),
        PartBlockNode(NodeId("b"), broken)
      ) ++ paragraph("p0", "One")
    )
    opened.write(opened.read(opened.write())) shouldBe opened.write()
    opened.caret("p0-t", 3)
    opened.exec(RichText.InsertText, " more") shouldBe CommandResult.Handled
    opened.select(NodeSelection(Set(NodeId("b"))))
    opened.exec(RichText.DeleteBackward, ()) shouldBe CommandResult.Handled
    PartNode.all(opened.session.document) shouldBe Vector.empty
    opened.exec(HistoryCommands.Undo, ()) shouldBe CommandResult.Handled
    opened.part.payload shouldBe broken
  }

  "A part" should "stand where its kind stands" in {
    val opened = open("p0" -> "One")
    opened.session
      .update(_.insert(NodeId("p0"), 1, PartBlockNode(NodeId("b"), shoes)): Unit)
      .isLeft shouldBe true
    opened.session
      .update(_.insert(root, 1, PartInlineNode(NodeId("i"), PartPayload.of(Price))): Unit)
      .isLeft shouldBe true
  }

  it should "stand in the cell of a table, a part in a line in a paragraph there" in {
    val cells = Vector("c0", "c1").map(NodeId(_))
    val table = Vector(
      TableNode(NodeId("t"), Vector(NodeId("r"))),
      TableRowNode(NodeId("r"), cells)
    ) ++ cells.flatMap(cell =>
      TableCellNode(cell, Vector(NodeId(s"${cell.value}-p"))) +: paragraph(s"${cell.value}-p", "")
    )
    val opened = new Opened(shop, RootNode(root, Vector(NodeId("t"))) +: table)
    opened.session
      .update { tx =>
        tx.insert(cells(0), 0, PartBlockNode(NodeId("b"), shoes)): Unit
        tx.insert(cells(1), 0, PartInlineNode(NodeId("i"), PartPayload.of(Price))): Unit
      }
      .fold(error => fail(error.render), identity)
    val document = opened.session.document
    document.childrenOf(cells(0)) shouldBe Vector(NodeId("b"), NodeId("c0-p"))
    document.parentOf(NodeId("i")).flatMap(document.node) shouldBe a[Some[?]]
    document.parentOf(NodeId("i")).flatMap(document.node).get shouldBe a[ParagraphNode]
  }

  // -------------------------------------------------------------------------------------------
  // HTML and the clipboard
  // -------------------------------------------------------------------------------------------

  "The HTML of a part without a host" should "be its words" in {
    val opened = open("p0" -> "One ")
    opened.caret("p0-t", 4)
    opened.exec(
      AddInCommands.InsertPart,
      PartPayload.of(Price, "42")
    ) shouldBe CommandResult.Handled
    opened.exec(AddInCommands.InsertPart, shoes) shouldBe CommandResult.Handled
    val html = HtmlExport.render(opened.session.document, opened.profile.html)
    html.getOrElse(fail("no HTML")) should include("42 EUR")
    html.getOrElse(fail("no HTML")) should include("<p>Products of shoes</p>")
    html.getOrElse(fail("no HTML")) should not include "data-ember"
  }

  it should "be left out where it has none" in {
    val silent = PartPayload(PartKey("lab.line"), 1, JsonValue.obj(), "")
    val opened = new Opened(
      shop,
      Vector[EditorNode](
        RootNode(root, Vector(NodeId("p0"), NodeId("b"))),
        PartBlockNode(NodeId("b"), silent)
      ) ++ paragraph("p0", "One")
    )
    HtmlExport.render(opened.session.document, opened.profile.html).getOrElse("") should
      not include "lab.line"
    HtmlExport.render(opened.session.document, opened.profile.html).getOrElse("") should
      not include "<div"
  }

  it should "be a named frame in an editor" in {
    val node  = PartBlockNode(NodeId("b"), shoes)
    val shape = AddInHtml.blockHtml(shop).shapeOf(node, RenderProfile.Editor)
    shape match
      case HtmlShape.TextRun("div", text, attributes, _, presentation) =>
        text shouldBe "Product list: Products of shoes"
        attributes.map(a => a.name -> a.value) shouldBe
          Vector("data-ember-node" -> "b", "data-ember-part" -> "shop.products")
        presentation should not be empty
      case other => fail(other.toString)
  }

  "Copying and pasting" should "carry parts with their settings into another document" in {
    val from = new Opened(AddInRegistry.empty, strangeBody)
    val to   = open("p9" -> "There")

    def service(opened: Opened): ClipboardService = ClipboardService(
      opened.session,
      ClipboardCodec(
        "lab",
        opened.resolved.schema,
        opened.profile.json,
        opened.profile.html,
        opened.profile.htmlImport
      )
    )

    from.select(NodeSelection(Set(NodeId("b"))))
    val copied = service(from).copy().fold(error => fail(error.message), identity)
    copied.get(ClipboardMime.Text) shouldBe Some("A route from Köln")
    to.caret("p9-t", 5)
    service(to).paste(copied).isRight shouldBe true
    to.part.payload shouldBe strange

    from.select(
      RangeSelection(Point.textBefore(NodeId("p1-t"), 1), Point.textBefore(NodeId("p1-u"), 1))
    )
    val line = service(from).copy().fold(error => fail(error.message), identity)
    to.caret("p9-t", 5)
    service(to).paste(line).isRight shouldBe true
    PartNode.all(to.session.document).map(_.alternativeText) should contain("the map")
  }
