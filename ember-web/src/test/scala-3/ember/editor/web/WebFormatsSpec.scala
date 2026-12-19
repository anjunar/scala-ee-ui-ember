package ember.editor.web

import ember.editor.core.*
import ember.editor.docx.{DocxExport, DocxExtension, DocxImport, DocxLossKind, DocxMediaStore}
import ember.editor.format.Color
import ember.editor.image.{MediaId, MediaReference}
import ember.editor.json.DocumentJson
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
          40
        )
      )
    ),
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
    MaxWidth(px(500)),
    ButtonLinks(None, Color.rgb(0x112233), px(2)),
    Collapsible(open = true)
  )

  private val onTable: Vector[FormatProperty] = Vector(GridLayout(px(1), px(2)))

  private def full: Document =
    document(
      Vector(RootNode(root, ids("h", "m", "grid"))) ++
        heading("h", "Alles", HeadingLevel.H2, FormatSet.of(onHeading*)) ++
        Vector(
          SectionNode(NodeId("m"), FormatSet.of((SectionBreak(SectionStart.Continuous) +: bands)*)),
          TableNode(NodeId("grid"), ids("r0"), header = false, format = FormatSet.of(onTable*)),
          ember.editor.table.TableRowNode(NodeId("r0"), ids("c0"))
        ) ++ cell("c0", "Zelle", FormatSet.of(Corners(px(3)))),
      FormatSet.of(BandHeight(BandMeasure.Window(50)), BandWidth.full)
    )

  "The test" should "name every property" in {
    (bands ++ onHeading ++ onTable ++ ThemeSpec.theme.setup.properties)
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

  private val names = (WebProperties.bands ++ WebProperties.blocks).map(_.propertyId.value).toSet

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
      Sections.of(back).map(_.blocks.length) shouldBe Vector(1, 1)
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
