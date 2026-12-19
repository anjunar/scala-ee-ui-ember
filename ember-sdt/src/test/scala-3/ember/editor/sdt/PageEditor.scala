package ember.editor.sdt

import ember.editor.clipboard.*
import ember.editor.core.*
import ember.editor.document.{DocumentProfile, ProfileAddition}
import ember.editor.field.*
import ember.editor.history.{History, HistoryCommands}
import ember.editor.json.JsonSupport
import ember.editor.note.{NoteExtension, NoteJsonCodecs}
import ember.editor.richtext.*
import org.scalatest.Assertions.fail

/** An editor with a page in it, as the CMS has one: formatted text, notes, the clipboard, the
  * history and the rules of the regions.
  */
final class PageEditor(
    layout: Document,
    content: Vector[Region],
    more: Vector[ProfileAddition] = Vector.empty,
    standsAlone: EditorNode => Boolean = _ => false
):

  import Pages.{keyed, right}

  private val profile = new DocumentProfile(additions =
    Vector(
      ProfileAddition("fields", ids => Vector(FieldExtension(ids)), FieldJsonCodecs.json),
      ProfileAddition("notes", ids => Vector(NoteExtension(ids)), NoteJsonCodecs.json),
      ProfileAddition(
        "regions",
        ids => Vector(SdtExtension(ids, standsAlone)),
        SdtJson.json,
        SdtHtml.html
      )
    ) ++ more
  )

  def json: JsonSupport = profile.json

  private val generator = NodeIdGenerator.sequential("g")

  private val resolved = ExtensionResolver
    .resolve(
      profile.extensions(generator) ++ Vector(new ClipboardExtension(generator), new History())
    )
    .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  private def own(document: Document): Document = Document
    .build(resolved.schema, document.rootId, document.nodes.toVector, document.headId)
    .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)

  val session: EditorSession =
    val page = right(Regions.compose(own(layout), content))
    EditorSession
      .create(page, resolved, resolved.sessionConfig(errorSink = error => fail(error.render)))
      .fold(error => fail(error.toString), identity)

  def page: Document = session.document

  // ---------------------------------------------------------------------------------------------
  // What an author does
  // ---------------------------------------------------------------------------------------------

  def run[A](command: EditorCommand[A], payload: A): CommandResult =
    session.dispatch(command, payload) match
      case Right(outcome) => outcome.result
      case Left(error)    => fail(s"${command.name}: ${error.render}")

  def run(command: EditorCommand[Unit]): CommandResult = run(command, ())

  def edit(body: Transaction => Unit): Unit = session.update(body) match
    case Right(_)    => ()
    case Left(error) => fail(error.render)

  def write(words: String): Unit = run(RichText.InsertText, words): Unit

  def enter(): Unit = run(RichText.InsertParagraph): Unit

  def undo(): Unit = run(HistoryCommands.Undo): Unit

  def redo(): Unit = run(HistoryCommands.Redo): Unit

  def remove(): Unit = run(ClipboardCommands.DeleteSelection): Unit

  def copied(): DocumentFragment = DocumentFragment
    .extract(page, session.selection.getOrElse(fail("Nothing is selected")))
    .fold(error => fail(error.message), identity)

  def paste(fragment: DocumentFragment): Unit = run(ClipboardCommands.Paste, fragment): Unit

  /** The caret in the first text of the page with these words, behind this many letters. */
  def caret(words: String, offset: Int): Unit = caretAt(point(words, offset))

  def caretAt(point: Point): Unit = select(point, point)

  /** The caret at the start of this region, in the place of the page with this number. */
  def caretIn(region: String, place: Int = 0): Unit =
    val run = Flow.firstRunIn(page, places(region)(place)).getOrElse(fail(s"No text in $region"))
    caretAt(Point.textBefore(run, 0))

  def select(from: Point, to: Point): Unit = edit(_.select(RangeSelection(from, to)): Unit)

  def select(nodes: NodeId*): Unit = edit(_.select(NodeSelection(nodes.toSet)): Unit)

  def point(words: String, offset: Int): Point = Point.textBefore(runOf(words), offset)

  // ---------------------------------------------------------------------------------------------
  // What came of it
  // ---------------------------------------------------------------------------------------------

  def runOf(words: String): NodeId = page
    .subtreeOf(page.rootId)
    .flatMap(page.node)
    .collectFirst { case text: TextNode if text.text == words => text.id }
    .getOrElse(fail(s"The page does not say `$words`: $outline"))

  def places(region: String): Vector[NodeId] =
    RegionNode.all(page).filter(_.key == keyed(region)).map(_.id)

  def place(region: String): NodeId = places(region) match
    case Vector(only) => only
    case several      => fail(s"`$region` stands ${several.length} times: $outline")

  def state(region: String): RegionState = RegionPlaces
    .of(page)
    .find(_.key == keyed(region))
    .getOrElse(fail(s"No region `$region`: $outline"))
    .state

  def words(node: NodeId): String = page
    .subtreeOf(node)
    .flatMap(page.node)
    .collect { case text: TextNode => text.text }
    .mkString("|")

  def split: (Document, Vector[Region]) = right(Regions.split(page))

  def layoutNow: Document = split._1

  /** Key and words of every region of the content, in its order. */
  def contentNow: Vector[(String, String)] = split._2.map { region =>
    region.key.value -> region.nodes.collect { case text: TextNode => text.text }.mkString("|")
  }

  /** The page in one line: `name[…]` for a region, `rest(…)` for the rest, `element<…>` for what
    * else is not a paragraph. Empty paragraphs are `_`.
    */
  def outline: String =
    def of(id: NodeId): String = page.node(id) match
      case Some(region: RegionNode)   => s"${region.key.value}[${inside(region)}]"
      case Some(rest: RegionRestNode) => s"rest(${inside(rest)})"
      case Some(text: TextNode)       => text.text
      case Some(line: ParagraphNode)  => Some(inside(line)).filter(_.nonEmpty).getOrElse("_")
      case Some(element: ElementNode) => s"${name(element)}<${inside(element)}>"
      case Some(other)                => name(other)
      case None                       => "?"
    def name(node: EditorNode) = node.getClass.getSimpleName.stripSuffix("Node").toLowerCase
    def inside(node: EditorNode): String =
      page.childrenOf(node.id).map(of).filter(_.nonEmpty).mkString(" ")
    inside(page.root)

  def hidden: Vector[String] = page
    .childrenOf(HiddenRegionsNode.fixedId)
    .flatMap(page.node)
    .collect { case region: RegionNode => region.key.value }
