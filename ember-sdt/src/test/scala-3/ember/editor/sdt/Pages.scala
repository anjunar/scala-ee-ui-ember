package ember.editor.sdt

import ember.editor.core.*
import ember.editor.document.{DocumentProfile, ProfileAddition}
import ember.editor.field.*
import ember.editor.format.*
import ember.editor.link.{LinkNode, LinkTarget, LinkUrlPolicy}
import ember.editor.list.*
import ember.editor.richtext.*
import ember.editor.table.*
import org.scalatest.Assertions.fail

import scala.util.Random

/** The profile of the suites: the document editor's with regions and fields. */
object Pages:

  val profile: DocumentProfile = new DocumentProfile(additions =
    Vector(
      ProfileAddition(
        "fields",
        generator => Vector(FieldExtension(generator)),
        FieldJsonCodecs.json
      ),
      ProfileAddition("regions", _ => Vector(SdtExtension()), SdtJson.json, SdtHtml.html)
    )
  )

  val resolved: ResolvedExtensions = ExtensionResolver
    .resolve(profile.extensions(NodeIdGenerator.sequential("g")))
    .fold(errors => fail(errors.map(_.render).mkString("; ")), identity)

  val schema: Schema = resolved.schema

  val root: NodeId = NodeId("body")
  val head: NodeId = NodeId("page-head")

  def keyed(name: String): RegionKey = RegionKey(name)

  def right[A](result: Either[SdtError, A]): A = result.fold(error => fail(error.render), identity)

  def built(nodes: Vector[EditorNode], rootId: NodeId, headId: Option[NodeId]): Document =
    Document
      .build(schema, rootId, nodes, headId)
      .fold(violations => fail(violations.map(_.render).mkString("; ")), identity)

  def text(id: String, text: String): TextNode = TextNode(NodeId(id), text)

  def paragraph(id: String, words: String): Vector[EditorNode] =
    Vector(ParagraphNode(NodeId(id), Vector(NodeId(s"$id-t"))), text(s"$id-t", words))

  /** A document whose root has these nodes, of which the first one of each group is a block. */
  def body(blocks: Vector[EditorNode]*): Document =
    built(
      RootNode(NodeId("r"), blocks.iterator.map(_.head.id).toVector) +: blocks.flatten.toVector,
      NodeId("r"),
      None
    )

  def block(name: String, blocks: Vector[EditorNode]*): Region =
    right(Region.of(keyed(name), RegionKind.Block, body(blocks*)))

  def line(name: String, words: String): Region =
    right(Region.of(keyed(name), RegionKind.Inline, body(paragraph("p", words))))

  /** A layout of these blocks, with these regions hidden and these definitions in its head. */
  def layout(
      blocks: Vector[Vector[EditorNode]],
      hidden: Vector[RegionNode] = Vector.empty,
      numberings: Option[Vector[NumberingDefinitionNode]] = None
  ): Document =
    val concealed = Option.when(hidden.nonEmpty)(HiddenRegionsNode.of(hidden*))
    val sheet     = numberings.map(NumberingSheetNode.of)
    val parts     = concealed ++ sheet
    built(
      (RootNode(root, blocks.map(_.head.id)) +: blocks.flatten) ++
        (HeadNode(head, parts.iterator.map(_.id).toVector) +: parts.toVector) ++
        hidden ++ numberings.getOrElse(Vector.empty),
      root,
      Some(head)
    )

  /** The layout every new page has: the rest and nothing else. */
  val plain: Document = layout(Vector(Vector(RegionRestNode.empty)))

  def definition(name: String): NumberingDefinitionNode =
    NumberingDefinitionNode.of(NumberingId(name), Vector(NumberingLevel(pattern = s"$name %1.")))

  def numbered(name: String): FormatSet =
    FormatSet.of(Numbering.Numbered(NumberingId(name), 0))

/** Pages as authors might make them, and as they would not: regions with the same ids, regions that
  * stand twice, are hidden or missing, nested blocks, lists that bring their numbering, and
  * references from one region into another.
  */
final class PageGenerator(seed: Long):

  import Pages.*

  private val random = new Random(seed)

  private def chance(percent: Int): Boolean = random.nextInt(100) < percent

  private def some[A](values: Vector[A], percent: Int): Vector[A] =
    values.filter(_ => chance(percent))

  private val definitions = Vector("a", "b", "c", "d").map(definition)

  private val names = Vector("hero", "intro", "text", "facts", "quote", "contact", "label", "more")

  // Few names, so that regions come to have the same ids, and some the module uses itself.
  private val ids = (1 to 12).map(n => s"n$n").toVector ++ Vector(
    "root",
    "head",
    "line",
    "n1~1",
    "n2~7",
    "body",
    "region-hero",
    "line-label",
    "ember.sdt.rest"
  )

  // ---------------------------------------------------------------------------------------------
  // Content
  // ---------------------------------------------------------------------------------------------

  private final class Content:
    private val nodes = Vector.newBuilder[EditorNode]
    private var free  = random.shuffle(ids)
    private var count = 0

    private def next(): NodeId =
      count += 1
      free match
        case id +: rest if chance(80) =>
          free = rest
          NodeId(id)
        case _ => NodeId(s"${ids(random.nextInt(ids.size))}~${count + 100}")

    private def add(node: EditorNode): NodeId =
      nodes += node
      node.id

    private def many(most: Int)(make: => NodeId): Vector[NodeId] =
      Vector.fill(1 + random.nextInt(most))(make)

    def textual(depth: Int = 0): NodeId = random.nextInt(6) match
      case 0 if depth == 0 =>
        add(
          LinkNode(
            next(),
            many(2)(textual(1)),
            LinkTarget(LinkUrlPolicy.default.parse("https://example.com/").toOption.get)
          )
        )
      case 1 =>
        val target = NodeId(ids(random.nextInt(ids.size)))
        add(FieldNode(next(), FieldKind.CrossReference(target, ReferenceShow.Text)))
      case 2 => add(BreakNode(next(), BreakKind.Hard))
      case _ =>
        val marks = if chance(30) then MarkSet.of(StandardMarks.Strong) else MarkSet.empty
        add(TextNode(next(), random.alphanumeric.take(4).mkString, marks))

    def block(depth: Int = 0): NodeId = random.nextInt(if depth < 2 then 8 else 4) match
      case 0 => add(HeadingNode(next(), many(2)(textual()), HeadingLevel.H2))
      case 1 =>
        val format = numbered(definitions(random.nextInt(definitions.size)).definition.value)
        add(ParagraphNode(next(), many(2)(textual()), format))
      case 2 => add(ThematicBreakNode(next()))
      case 3 => add(ParagraphNode(next(), Vector.empty))
      case 4 => add(QuoteNode(next(), many(2)(block(depth + 1))))
      case 5 =>
        val items  = many(2)(add(ListItemNode(next(), many(2)(block(depth + 1)))))
        val format =
          if chance(50) then FormatSet.empty
          else FormatSet.of(ListNumbering(definitions(random.nextInt(4)).definition))
        add(ListNode(next(), items, ListKind.Ordered, format = format))
      case 6 =>
        val cell = add(TableCellNode(next(), many(2)(block(depth + 1))))
        add(TableNode(next(), Vector(add(TableRowNode(next(), Vector(cell))))))
      case _ => add(ParagraphNode(next(), many(3)(textual())))

    def region(name: String, kind: RegionKind): Region =
      val tops = kind match
        case RegionKind.Block  => if chance(10) then Vector.empty else many(3)(block())
        case RegionKind.Inline =>
          val words = if chance(10) then Vector.empty else many(3)(textual())
          Vector(add(ParagraphNode(NodeId("a-line"), words)))
      val made = nodes.result()
      val used = definitions.filter(definition =>
        made.exists(node => HeadReference.namedBy(node).contains(definition.id))
      )
      right(
        Region.of(
          keyed(name),
          kind,
          built(
            (RootNode(NodeId("r"), tops) +: made) ++
              (HeadNode(NodeId("h"), Vector(NumberingSheetNode.fixedId)) +:
                NumberingSheetNode.of(used) +: used),
            NodeId("r"),
            Some(NodeId("h"))
          )
        )
      )

  private val kinds: Map[String, RegionKind] = names
    .map(name => name -> (if chance(35) then RegionKind.Inline else RegionKind.Block))
    .toMap

  /** The content as it comes from anywhere: some of the regions, in some order. */
  val raw: Vector[Region] =
    random.shuffle(some(names, 70)).map(name => new Content().region(name, kinds(name)))

  /** The content as a page gives it back. */
  val content: Vector[Region] = Regions.normalized(raw)

  // ---------------------------------------------------------------------------------------------
  // Layout
  // ---------------------------------------------------------------------------------------------

  private var count = 0

  // A layout's ids are its own; now and then one is what the content has too.
  private def next(): NodeId =
    count += 1
    if chance(20) && count <= 12 then NodeId(s"n$count") else NodeId(s"l$count")

  private def placed(name: String): Vector[EditorNode] = kinds(name) match
    case RegionKind.Block  => Vector(RegionBlockNode.empty(next(), keyed(name)))
    case RegionKind.Inline =>
      val region = RegionInlineNode.empty(next(), keyed(name))
      val words  = Option.when(chance(30))(BreakNode(next(), BreakKind.Hard))
      val line   = region.id +: words.map(_.id).toVector
      val holder =
        if chance(50) then HeadingNode(next(), line, HeadingLevel.H1)
        else ParagraphNode(next(), line, if chance(30) then numbered("a") else FormatSet.empty)
      Vector(holder, region) ++ words

  private def nested(nodes: Vector[EditorNode]): Vector[EditorNode] = random.nextInt(4) match
    case 0 => QuoteNode(next(), Vector(nodes.head.id)) +: nodes
    case 1 =>
      val cell = TableCellNode(next(), Vector(nodes.head.id))
      val row  = TableRowNode(next(), Vector(cell.id))
      Vector(TableNode(next(), Vector(row.id)), row, cell) ++ nodes
    case _ => nodes

  private val concealed = some(names, 15)

  /** The layout: some of the regions, some of them twice, one or the other hidden. */
  val layout: Document =
    val shown  = some(names.filterNot(concealed.contains), 50)
    val twice  = some(shown, 25)
    val decor  = Vector.fill(random.nextInt(3))(Vector(ThematicBreakNode(next())))
    val blocks =
      random.shuffle((shown ++ twice).map(placed) ++ decor :+ Vector(RegionRestNode.empty))
    val hidden = concealed.map { name =>
      kinds(name) match
        case RegionKind.Block  => RegionBlockNode.empty(next(), keyed(name))
        case RegionKind.Inline => RegionInlineNode.empty(next(), keyed(name))
    }
    val namesFirst =
      blocks.flatten.exists(node => HeadReference.namedBy(node).contains(definitions.head.id))
    val own = definitions.zipWithIndex.collect {
      case (definition, index) if (index == 0 && namesFirst) || chance(30) => definition
    }
    Pages.layout(
      blocks.map(nested),
      hidden,
      Option.when(own.nonEmpty || chance(50))(own)
    )
