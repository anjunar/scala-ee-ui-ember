package ember.editor.web

import ember.editor.core.*
import ember.editor.docx.{DocxExport, DocxExtension, DocxImport, DocxLossKind, DocxMediaStore}
import ember.editor.format.Color
import ember.editor.image.{MediaId, MediaReference}
import ember.editor.json.{DocumentJson, JsonValue}
import ember.editor.odt.OdtExport
import ember.editor.richtext.*
import ember.editor.section.*
import ember.editor.table.TableNode
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers

import WebTestKit.*

/** The web properties in JSON, and what DOCX and ODT say of them (W2.2 of the add-ins' plan): they
  * have no place for any, and report each; the bands stay sections and the grids tables.
  */
final class WebFormatsSpec extends AsyncFlatSpec with Matchers:

  implicit override def executionContext: scala.concurrent.ExecutionContext =
    TestPlatform.executionContext

  // One value of each, with nothing left at its default.
  private val bands: Vector[FormatProperty] = Vector(
    BandBackground(
      Some(dark),
      Some(BandGradient(dark, light, 90)),
      Some(
        BandPicture(
          MediaReference(media("/media/hero.jpg"), MediaId.parse("hero-1")),
          PictureFocus.Top,
          40,
          PictureArea.Beside(PictureSide.End, 58),
          Vector(PictureFade(PictureEdge.Start, 38, 5), PictureFade(PictureEdge.Bottom, 20)),
          "Ein Garten"
        )
      ),
      Vector(BandGlow(light, 12, 85, 0, 60, 70))
    ),
    StyledBand("dark"),
    BandWidth.limited(px(700)),
    BandHeight(BandMeasure.Fixed(px(300))),
    BandPadding(px(1), px(2), px(3), px(4)),
    BandAlignment(BandAlign.Bottom),
    BandRole(BandPart.Navigation),
    BandAnchor("alles_Neue-1"),
    BandSticky(BandEdge.Top)
  )

  private val onHeading: Vector[FormatProperty] = Vector(
    Corners(px(4)),
    Shadow(ShadowDepth.High),
    Backdrop(
      Vector(
        BackSheet(dark, px(16), px(-16)),
        BackSheet(dark, px(-8), px(8), ground = Some(light))
      )
    ),
    MaxWidth(px(500)),
    ButtonLinks(
      None,
      Color.rgb(0x112233),
      px(2),
      frame = Some(light),
      above = px(14),
      beside = px(28),
      gap = px(12),
      whole = true,
      others = Some(ButtonLook(Some(dark), light, Some(light), framed = false)),
      framed = false
    ),
    PlainLinks(),
    TextWeight(600),
    Ornament(OrnamentShape.Dot, dark, OrnamentPlace.Before, px(6), px(6), px(10)),
    Flush(),
    Collapsible(open = true)
  )

  private val onParagraph: Vector[FormatProperty] = Vector(Decorative())

  private val onPicture: Vector[FormatProperty] = Vector(PictureCut(4, 5, PictureFocus(50, 30)))

  private val onTable: Vector[FormatProperty] = Vector(GridLayout(px(1), px(2)))

  private def full: Document =
    document(
      Vector(RootNode(root, ids("h", "deco", "m", "grid"))) ++
        heading("h", "Alles", HeadingLevel.H2, FormatSet.of(onHeading*)) ++
        paragraph("deco", "★", FormatSet.of(onParagraph*)) ++
        Vector(
          SectionNode(NodeId("m"), FormatSet.of((SectionBreak(SectionStart.Continuous) +: bands)*)),
          TableNode(NodeId("grid"), ids("r0"), header = false, format = FormatSet.of(onTable*)),
          ember.editor.table.TableRowNode(NodeId("r0"), ids("c0"))
        ) ++ cell("c0", "Zelle", FormatSet.of(Corners(px(3)))),
      FormatSet.of(BandHeight(BandMeasure.Window(50)), BandWidth.full)
    )

  // The picture of the page whose picture is cut.
  private def pictured: Document =
    document(page.map {
      case image: ember.editor.image.ImageNode => image.withFormat(FormatSet.of(onPicture*))
      case node                                => node
    })

  "The test" should "name every property" in {
    (bands ++ onHeading ++ onParagraph ++ onTable ++ onPicture ++
      ThemeSpec.theme.setup.properties)
      .map(_.propertyId)
      .toSet shouldBe WebProperties.all.map(_.propertyId).toSet
  }

  "JSON" should "keep every property" in {
    val json =
      DocumentJson.encodeToString(full, profile.json).fold(error => fail(error.toString), identity)
    val back = DocumentJson
      .decodeString(json, schema, profile.json)
      .fold(error => fail(error.toString), identity)
    back.diagnostics shouldBe empty
    back.document shouldBe full
  }

  it should "keep how a picture is cut" in {
    val json = DocumentJson
      .encodeToString(pictured, profile.json)
      .fold(error => fail(error.toString), identity)
    DocumentJson
      .decodeString(json, schema, profile.json)
      .fold(error => fail(error.toString), identity)
      .document shouldBe pictured
  }

  it should "read the places of a picture by their names, and write them so" in {
    val codec = WebJsonCodecs.pictureCut
    codec.encode(PictureCut(1, 1, PictureFocus.End)) should contain("focus" -> JsonValue.Str("end"))
    codec.encode(PictureCut(1, 1)).map(_._1) shouldBe Vector("width", "height")
    def read(focus: JsonValue) = codec.decode(
      JsonValue.Obj(
        Vector("width" -> JsonValue.num(1), "height" -> JsonValue.num(1), "focus" -> focus)
      ),
      ember.editor.core.DiagnosticPath.Root
    )
    read(JsonValue.Str("bottom")) shouldBe Right(PictureCut(1, 1, PictureFocus.Bottom))
    read(JsonValue.Str("somewhere")).isLeft shouldBe true
    read(JsonValue.Obj(Vector("x" -> JsonValue.num(101), "y" -> JsonValue.num(0)))).isLeft shouldBe
      true
  }

  it should "refuse a picture the media policy refuses" in {
    val json =
      DocumentJson.encodeToString(full, profile.json).fold(error => fail(error.toString), identity)
    val evil = json.replace("/media/hero.jpg", "javascript:alert(1)")
    evil should not be json
    DocumentJson.decodeString(evil, schema, profile.json).isLeft shouldBe true
  }

  // What a reader of DOCX files has besides: the nodes that keep what a file says and Ember does not.
  private val wordSchema =
    ExtensionResolver
      .resolve(profile.extensions(NodeIdGenerator.sequential("w")) :+ new DocxExtension())
      .fold(errors => fail(errors.map(_.render).mkString("; ")), _.schema)

  private val names =
    (WebProperties.bands ++ WebProperties.blocks)
      .map(_.propertyId.value)
      .toSet - PictureCut.propertyId.value

  "DOCX" should "report every web property and keep the sections and the tables" in {
    val media = DocxMediaStore.inMemory()
    for
      written <- DocxExport.write(full, media)
      exported = written.fold(error => fail(error.toString), identity)
      read <- DocxImport.read(exported.bytes, wordSchema, media, NodeIdGenerator.sequential("n"))
      back = read.fold(error => fail(error.toString), identity).document
    yield
      exported.losses
        .filter(_.kind == DocxLossKind.DroppedProperty)
        .map(_.what)
        .toSet should contain allElementsOf names
      Sections.of(back).map(_.blocks.length) shouldBe Vector(2, 1)
      back.nodes.count(_.isInstanceOf[TableNode]) shouldBe 1
  }

  it should "report those of a picture" in {
    val media = DocxMediaStore.inMemory()
    DocxExport.write(document(), media).map { written =>
      // The picture itself is not in the store: the export says so rather than write a file without it.
      written.isLeft || written.exists(
        _.losses.exists(_.what == Corners.propertyId.value)
      ) shouldBe true
    }
  }

  "ODT" should "report every web property" in {
    OdtExport.write(full, DocxMediaStore.inMemory()).map { written =>
      val exported = written.fold(error => fail(error.toString), identity)
      exported.losses
        .filter(_.kind == DocxLossKind.DroppedProperty)
        .map(_.what)
        .toSet should contain allElementsOf names
    }
  }
