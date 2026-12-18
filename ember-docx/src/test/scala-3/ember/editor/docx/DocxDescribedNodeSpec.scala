package ember.editor.docx

import ember.editor.core.*
import ember.editor.richtext.ParagraphNode
import org.scalatest.flatspec.AsyncFlatSpec
import org.scalatest.matchers.should.Matchers

/** A node DOCX does not map and that says in words what it stands for, as a part of an add-in does:
  * written as these words, as a paragraph or in its line, and reported.
  */
final class DocxDescribedNodeSpec extends AsyncFlatSpec with Matchers:

  implicit override def executionContext: scala.concurrent.ExecutionContext =
    TestPlatform.executionContext

  import DocxDescribedNodeSpec.*

  behavior of "the DOCX export of a node that says what it stands for"

  it should "write its words in its place and report a loss" in {
    val generator = NodeIdGenerator.sequential("n")
    val schema    = ExtensionResolver
      .resolve(DocxRoundTripSpec.profile.extensions(generator) :+ Signs)
      .fold(errors => fail(errors.map(_.render).mkString("; ")), _.schema)
    val document = Document
      .build(
        schema,
        NodeId("root"),
        Vector(
          RootNode(NodeId("root"), Vector(NodeId("p"), NodeId("s"), NodeId("q"))),
          ParagraphNode(NodeId("p"), Vector(NodeId("t"), NodeId("i"))),
          TextNode(NodeId("t"), "Only "),
          Sign(NodeId("i"), "42 EUR"),
          Sign(NodeId("s"), "Shoes & hats"),
          ParagraphNode(NodeId("q"), Vector(NodeId("u"))),
          TextNode(NodeId("u"), "End")
        )
      )
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)
    for
      written <- DocxExport
        .write(document, DocxMediaStore.inMemory())
        .map(_.fold(error => fail(error.kind), identity))
      content <- DocxRoundTripSpec.part(written.bytes, "/word/document.xml")
      back    <- DocxRoundTripSpec.read(written.bytes)
    yield
      content should include("Shoes &amp; hats")
      written.losses.map(loss => (loss.kind, loss.count)) shouldBe
        Vector((DocxLossKind.DroppedContent, 2))
      written.losses.head.what should include("Sign")
      back.document
        .childrenOf(back.document.rootId)
        .map(block =>
          back.document
            .subtreeOf(block)
            .flatMap(back.document.node)
            .collect { case text: TextNode =>
              text.text
            }
            .mkString
        ) shouldBe Vector("Only 42 EUR", "Shoes & hats", "End")
  }

object DocxDescribedNodeSpec:

  final case class Sign(id: NodeId, alternativeText: String) extends AtomNode with DescribedNode

  object Sign extends NodeType[Sign]:
    val typeId: NodeTypeId                      = NodeTypeId("test.sign/1")
    def project(node: EditorNode): Option[Sign] = node match
      case sign: Sign => Some(sign)
      case _          => None
    def rekey(node: Sign, id: NodeId): Sign = node.copy(id = id)

  object Signs extends Extension:
    val id: ExtensionId                             = ExtensionId("test.signs")
    override def contribute: ExtensionContributions =
      ExtensionContributions(nodeTypes = Vector(Sign))
