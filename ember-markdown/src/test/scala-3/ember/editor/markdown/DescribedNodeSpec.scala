package ember.editor.markdown

import ember.editor.core.*
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** A node without a rule that says in words what it stands for: written as these words, and a loss.
  */
final class DescribedNodeSpec extends AnyFlatSpec with Matchers:

  private final case class Sign(id: NodeId, alternativeText: String)
      extends AtomNode
      with DescribedNode

  private object Sign extends NodeType[Sign]:
    val typeId: NodeTypeId                      = NodeTypeId("test.sign/1")
    def project(node: EditorNode): Option[Sign] = node match
      case sign: Sign => Some(sign)
      case _          => None
    def rekey(node: Sign, id: NodeId): Sign = node.copy(id = id)

  private object Signs extends Extension:
    val id: ExtensionId                             = ExtensionId("test.signs")
    override def contribute: ExtensionContributions =
      ExtensionContributions(nodeTypes = Vector(RootNode, TextNode, Box, Sign))

  private object BoxRule extends MarkdownBlockRule:
    val id: String                         = "test.box"
    def handles(node: EditorNode): Boolean = node.isInstanceOf[Box]
    def decode(block: MarkdownBlock, children: Vector[NodeId], sink: NodeSink): Option[NodeId] =
      None
    def encode(
        node: EditorNode,
        children: MarkdownChildren,
        sink: SyntaxSink
    ): Option[MarkdownBlock] =
      Some(MarkdownBlock.Paragraph(sink.fresh(), sink.nowhere, children.inlines))

  private object TextRule extends MarkdownInlineRule:
    val id: String                         = "test.text"
    def handles(node: EditorNode): Boolean = node.isInstanceOf[TextNode]
    def decode(
        inline: MarkdownInline,
        marks: MarkSet,
        children: Vector[NodeId],
        sink: NodeSink
    ): Option[Vector[NodeId]] = None
    def encode(
        node: EditorNode,
        children: Vector[MarkdownInline],
        sink: SyntaxSink
    ): Option[Vector[MarkdownInline]] = node match
      case text: TextNode =>
        Some(Vector(MarkdownInline.Text(sink.fresh(), sink.nowhere, text.text)))
      case _ => None

  private def document(words: String): Document =
    val schema = ExtensionResolver.resolve(Vector(Signs)).fold(e => fail(e.toString), _.schema)
    Document
      .build(
        schema,
        NodeId("root"),
        Vector(
          RootNode(NodeId("root"), Vector(NodeId("p"), NodeId("s"))),
          Box(NodeId("p"), Vector(NodeId("t"), NodeId("i"))),
          TextNode(NodeId("t"), "See "),
          Sign(NodeId("i"), "a price"),
          Sign(NodeId("s"), words)
        )
      )
      .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private val support = MarkdownSupport.of(BoxRule, TextRule)

  "A node that says what it stands for" should "be written as its words, each a loss" in {
    val written = MarkdownCodec
      .encode(document("A list\n\nof *shoes*"), support, LossPolicy.AllowLossy)
      .fold(error => fail(error.render), identity)
    written.source shouldBe "See a price\n\nA list of \\*shoes\\*\n"
    written.losses should have length 2
    written.losses.map(_.message).mkString should include("Sign")
  }

  it should "stop an export that may lose nothing" in {
    MarkdownCodec.encode(document("x"), support).isLeft shouldBe true
  }
