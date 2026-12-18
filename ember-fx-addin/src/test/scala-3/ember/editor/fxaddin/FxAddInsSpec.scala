package ember.editor.fxaddin

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.javafx.component.FxRuntime
import com.anjunar.scalaee.ui.javafx.layout.VBox
import com.anjunar.scalaee.ui.javafx.stage.SceneComponent
import ember.editor.actions.DocumentViewOption
import ember.editor.addin.*
import ember.editor.core.*
import ember.editor.document.DocumentProfile
import ember.editor.fx.{FxTextStyle, FxViewContext}
import ember.editor.fxdocumentcontrol.{FxDocumentEditor, FxDocumentEditorOptions}
import ember.editor.fxpage.FxPageViews
import ember.editor.fxtestkit.FxTestRuntime
import ember.editor.history.HistoryCommands
import ember.editor.json.JsonValue
import ember.editor.richtext.{ParagraphNode, RichText}
import javafx.scene.Node
import javafx.scene.control.{Label, ProgressBar}
import javafx.stage.Stage
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers

import scala.jdk.CollectionConverters.*

/** The parts of add-ins in the JavaFX document editor: their placeholders, and a part with a view
  * of its own.
  */
final class FxAddInsSpec extends AnyFunSuite with Matchers:

  import FxAddInsSpec.*

  Vector(DocumentViewOption.Flow, DocumentViewOption.Page).foreach { view =>
    test(s"a part is a placeholder with its name and its words ($view)") {
      Fixture(FxAddIns(registry), view) { f =>
        f.labels should contain allOf ("Notice: Closed on Monday", "Progress: 40 %")
        f.insert(PartPayload.of(NoticePart, "Open again"))
        f.labels should contain("Notice: Open again")
      }
    }
  }

  test("a part of an add-in that is missing keeps its name and its words") {
    Fixture(FxAddIns(AddInRegistry.empty), DocumentViewOption.Flow) { f =>
      f.labels should contain allOf ("demo.notice: Closed on Monday", "demo.progress: 40 %")
    }
  }

  test("a part shows the view its add-in has for JavaFX, and follows its settings") {
    Fixture(FxAddIns(registry, ProgressView), DocumentViewOption.Flow) { f =>
      f.progress shouldBe Vector(0.4)
      f.labels should contain("Notice: Closed on Monday")
      f.dispatch(
        AddInCommands.ChangePart,
        PartChange.of(NodeId("progress"), ProgressPart, "80")
      )
      f.progress shouldBe Vector(0.8)
      f.undo()
      f.progress shouldBe Vector(0.4)
    }
  }

  test("a part that is switched off is a placeholder, whatever view it has") {
    val off = FxAddIns.of(registry, Vector(ProgressView), (_, part) => part.key != ProgressPart.key)
    Fixture(off, DocumentViewOption.Flow) { f =>
      f.progress shouldBe empty
      f.labels should contain("Progress: 40 %")
    }
  }

  test("a block part is selected as one and deleted as one") {
    Fixture(FxAddIns(registry), DocumentViewOption.Flow) { f =>
      f.select(NodeSelection(Set(NodeId("notice"))))
      f.delete()
      f.labels should not contain "Notice: Closed on Monday"
      f.undo()
      f.labels should contain("Notice: Closed on Monday")
    }
  }

  test("a view of a part no add-in has is refused") {
    an[EditorContractViolation] should be thrownBy
      FxAddIns(AddInRegistry.empty, ProgressView)
    an[EditorContractViolation] should be thrownBy
      FxAddIns(registry, ProgressView, ProgressView)
  }

object FxAddInsSpec:

  final class Plain(val key: PartKey, val title: String, val placement: Placement, words: String)
      extends PartType[String]:
    val defaults: String               = ""
    def text(settings: String): String = settings + words
    val codec: SettingsCodec[String]   =
      SettingsCodec.of[String](value => JsonValue.obj("value" -> JsonValue.Str(value)))(
        (settings, at) => settings.string("value", at)
      )

  val NoticePart   = new Plain(PartKey("demo.notice"), "Notice", Placement.Block, "")
  val ProgressPart = new Plain(PartKey("demo.progress"), "Progress", Placement.Inline, " %")

  object DemoAddIn extends AddIn:
    val manifest: AddInManifest             = AddInManifest(AddInId("demo"), "1.0.0", "Demo")
    override val parts: Vector[PartType[?]] = Vector(NoticePart, ProgressPart)

  val registry: AddInRegistry = AddInRegistry(DemoAddIn)

  object ProgressView extends FxPartView[String]:
    val part: PartType[String] = ProgressPart

    def show(settings: String, style: FxTextStyle, context: FxViewContext): Node =
      new ProgressBar(settings.toDouble / 100)

  object Fixture:
    def apply(addIns: FxAddIns, view: DocumentViewOption)(body: Fixture => Unit): Unit =
      val fixture = new Fixture(addIns, view)
      try body(fixture)
      finally fixture.dispose()

  /** An editor over a line with a progress in it, a notice, and the line of an empty document. */
  final class Fixture(addIns: FxAddIns, view: DocumentViewOption):

    private var stage: Stage             = null
    private var root: AbstractComponent  = null
    private var editor: FxDocumentEditor = null

    private def fx[A](body: => A): A = FxTestRuntime.runOnFxAndWait()(body)

    fx {
      stage = new Stage()
      root = FxRuntime.mountRootStage(stage, "Add-ins", 900, 700, show = false)(new VBox)
      val box = root.children.head.asInstanceOf[SceneComponent].children.head.asInstanceOf[VBox]
      editor = FxDocumentEditor
        .create(
          None,
          FxDocumentEditorOptions(
            view = view,
            profile = new DocumentProfile(additions = Vector(addIns.profile)),
            pages = Some(FxPageViews.pages()),
            additions = Vector(addIns)
          )
        )
        .fold(error => throw new AssertionError(error), identity)
      Runtime.mount(editor, box)
      stage.show()
      editor.session.update { scope =>
        for
          _ <- scope.insert(
            scope.document.rootId,
            0,
            ParagraphNode(NodeId("line"), Vector(NodeId("text"), NodeId("progress"))),
            Vector(
              TextNode(NodeId("text"), "So far "),
              PartInlineNode(NodeId("progress"), PartPayload.of(ProgressPart, "40"))
            )
          )
          _ <- scope.insert(
            scope.document.rootId,
            1,
            PartBlockNode(NodeId("notice"), PartPayload.of(NoticePart, "Closed on Monday"))
          )
        yield ()
      } match
        case Right(_)    => ()
        case Left(error) => throw new AssertionError(error.render)
    }
    settle()

    private def settle(): Unit =
      (1 to 2).foreach(_ => fx(FxTestRuntime.forceCssAndLayout(stage.getScene.getRoot)))

    def dispose(): Unit = fx {
      root.dispose()
      stage.close()
    }

    private def all: Vector[Node] =
      editor.editor.view.node.lookupAll("*").asScala.toVector

    def labels: Vector[String] = fx(all.collect { case label: Label => label.getText })

    def progress: Vector[Double] = fx(all.collect { case bar: ProgressBar => bar.getProgress })

    def dispatch[A](command: EditorCommand[A], payload: A): Unit =
      fx(editor.session.dispatch(command, payload)) match
        case Right(_)    => settle()
        case Left(error) => throw new AssertionError(error.render)

    def undo(): Unit = dispatch(HistoryCommands.Undo, ())

    def delete(): Unit = dispatch(RichText.DeleteBackward, ())

    def insert(payload: PartPayload): Unit = dispatch(AddInCommands.InsertPart, payload)

    def select(selection: Selection): Unit =
      fx(editor.session.update(_.select(selection))) match
        case Right(_)    => settle()
        case Left(error) => throw new AssertionError(error.render)
