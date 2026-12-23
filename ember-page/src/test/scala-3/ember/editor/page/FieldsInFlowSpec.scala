package ember.editor.page

import com.anjunar.scalaee.ui.ssr.SsrRoot
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, DocumentViews, ProfileAddition}
import ember.editor.field.*
import ember.editor.html.RenderProfile
import ember.editor.richtext.{ParagraphNode, RichText, StandardMarks}
import ember.editor.ui.{DocumentView, UiTurns}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** Fields in an editor without pages, whose profile has them without this module's views: the
  * author sees a field's value as one unit of the line, and a reader gets it as text.
  */
final class FieldsInFlowSpec extends AnyFlatSpec with Matchers with UiTurns:

  private val profile = new DocumentProfile(additions =
    Vector(
      ProfileAddition(
        "fields",
        generator => Vector(FieldExtension(generator)),
        FieldJsonCodecs.json,
        FieldHtml.html
      )
    )
  )

  private def open(): EditorSession =
    val extensions = ExtensionResolver
      .resolve(profile.extensions(NodeIdGenerator.sequential("g")))
      .getOrElse(fail("extensions"))
    val nodes = Vector(
      RootNode(NodeId("root"), Vector(NodeId("p"))),
      ParagraphNode(NodeId("p"), Vector(NodeId("t"))),
      TextNode(NodeId("t"), "Dear "),
      HeadNode(NodeId("head"), Vector(MailMergeNode.fixedId)),
      MailMergeNode(
        MailMergeNode.fixedId,
        MergeData(Vector("Name"), Vector(Vector("Ada"), Vector("Grace"))),
        preview = Some(0)
      )
    )
    val document = Document
      .build(extensions.schema, NodeId("root"), nodes, Some(NodeId("head")))
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)
    EditorSession
      .create(
        document,
        extensions,
        extensions.sessionConfig(errorSink = error => fail(error.render))
      )
      .getOrElse(fail("session"))

  private def rendered(editor: EditorSession, as: RenderProfile): String =
    DocumentView.renderToHtml(editor.document, DocumentViews.of(profile), as)

  "A field" should "stand in the line as one unit that shows its value" in {
    val editor = open()
    val cursor = new SsrRoot()
    DocumentView.mount(editor, cursor, DocumentViews.of(profile), RenderProfile.Editor): Unit
    val caret = Point.textBefore(NodeId("t"), 5)
    editor.update(_.select(RangeSelection(caret, caret)): Unit) shouldBe a[Right[?, ?]]
    editor.dispatch(FieldCommands.InsertField, FieldKind.MergeField("Name")) shouldBe a[Right[?, ?]]
    editor.dispatch(RichText.InsertText, "!") shouldBe a[Right[?, ?]]

    val first = cursor.collectHtml()
    first should include regex """<span[^>]*contenteditable="false"[^>]*>Ada</span>"""
    first should include("!</span>")
    first shouldBe rendered(editor, RenderProfile.Editor)

    editor.dispatch(FieldCommands.PreviewMerge, Some(1)) shouldBe a[Right[?, ?]]
    cursor.collectHtml() should include(">Grace</span>")
    cursor.collectHtml() shouldBe rendered(editor, RenderProfile.Editor)
  }

  it should "look as the text around it does" in {
    val editor = open()
    val run    = RangeSelection(Point.textBefore(NodeId("t"), 0), Point.textBefore(NodeId("t"), 5))
    editor.update(_.select(run): Unit) shouldBe a[Right[?, ?]]
    editor.dispatch(RichText.ToggleMark, StandardMarks.Strong) shouldBe a[Right[?, ?]]
    val caret = Point.textBefore(NodeId("t"), 5)
    editor.update(_.select(RangeSelection(caret, caret)): Unit) shouldBe a[Right[?, ?]]
    editor.dispatch(FieldCommands.InsertField, FieldKind.MergeField("Name")) shouldBe a[Right[?, ?]]
    rendered(editor, RenderProfile.Editor) should include("<strong>Ada</strong>")
    rendered(editor, RenderProfile.Content) should include("<strong>Ada</strong>")
  }

  it should "be text for a reader" in {
    val editor = open()
    val caret  = Point.textBefore(NodeId("t"), 5)
    editor.update(_.select(RangeSelection(caret, caret)): Unit) shouldBe a[Right[?, ?]]
    editor.dispatch(FieldCommands.InsertField, FieldKind.MergeField("Name")) shouldBe a[Right[?, ?]]
    val html = rendered(editor, RenderProfile.Content)
    html should include("Ada")
    html should not include "contenteditable"
  }
