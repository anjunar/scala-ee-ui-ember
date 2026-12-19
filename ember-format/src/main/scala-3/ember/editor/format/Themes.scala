package ember.editor.format

import ember.editor.core.*

/** One colour of a theme: the slot that names it ([[ThemeColor.slot]]) and its value, `0xRRGGBB`.
  */
final case class ThemeSlot(slot: String, value: Int):

  /** The colour as a text, a fill or a border takes it: the value now, and the slot it came from.
    */
  val color: Color.Rgb = Color.Rgb(value, Some(ThemeColor(slot)))

/** What a design gives beside its styles (3.6): a colour for each slot, the fonts to choose from,
  * and what a profile adds of its own.
  *
  * A colour that came from a slot and is neither lightened nor darkened has the slot's value
  * wherever the theme is read ([[valueOf]]): another value in the theme colours everything again
  * that was coloured with the slot, and nothing of the document changes. A program that knows no
  * theme reads the value beside the slot, as always.
  *
  * A head part, at most one, under a fixed id. Only a profile with [[ThemeExtension]] has it: the
  * Word profile keeps a file's theme as the file had it.
  *
  * @param fonts
  *   the fonts the tools offer; none for the tools' own list
  * @param setup
  *   the profile's own properties, as a web page's width
  */
final case class ThemeNode(
    id: NodeId = ThemeNode.fixedId,
    colors: Vector[ThemeSlot] = Vector.empty,
    fonts: Vector[FontName] = Vector.empty,
    setup: FormatSet = FormatSet.empty
) extends HeadPartNode:

  /** The value of a slot, if the theme gives it one. */
  def slot(name: String): Option[Int] = colors.find(_.slot == name).map(_.value)

  /** The value a colour has under this theme. */
  def valueOf(color: Color.Rgb): Int = color.theme match
    case Some(ThemeColor(name, 0, 0)) => slot(name).getOrElse(color.value)
    case _                            => color.value

  /** The colour a user chose by its value: the theme's, so that it follows the theme, where a slot
    * has this value.
    */
  def colorOf(value: Int): Color.Rgb =
    colors.find(_.value == value).fold(Color.rgb(value))(_.color)

/** The descriptor of the theme. */
object ThemeNode extends NodeType[ThemeNode]:

  val typeId: NodeTypeId = NodeTypeId("ember.format.theme/1")

  /** The node id of every theme. */
  val fixedId: NodeId = NodeId("ember.format.theme")

  /** What a document without a theme has. */
  val none: ThemeNode = ThemeNode()

  /** The slots a design gives its colours: text and surface, each in two strengths, and six colours
    * of its own, under the names DOCX has for them.
    */
  val slots: Vector[String] =
    Vector("text1", "background1", "text2", "background2") ++ (1 to 6).map(n => s"accent$n")

  def project(node: EditorNode): Option[ThemeNode] = node match
    case theme: ThemeNode => Some(theme)
    case _                => None

  def rekey(node: ThemeNode, id: NodeId): ThemeNode = node.copy(id = id)

  /** The theme has the fixed id and one colour for a slot. */
  override def validate(node: ThemeNode, document: DocumentRead): Vector[Violation] =
    val fixed =
      if node.id == fixedId then Vector.empty
      else Vector(Violation.reject(node, s"The theme's node id is `${fixedId.value}`.", document))
    val twice = node.colors.map(_.slot).diff(node.colors.map(_.slot).distinct).distinct
    fixed ++ twice.map(slot =>
      Violation.reject(node, s"A theme has one colour for `$slot`.", document)
    )

  /** The theme of a document, if its head has one. */
  def of(document: DocumentRead): Option[ThemeNode] =
    document.node(fixedId).collect { case theme: ThemeNode => theme }

  /** The theme of a document, or [[none]]. */
  def in(document: DocumentRead): ThemeNode = of(document).getOrElse(none)

  /** The document with this theme in place of its own, or without one: for a program that opens it
    * ([[ThemeExtension.SetTheme]] is for a session). A document without a head has none.
    */
  def put(document: Document, theme: Option[ThemeNode]): Either[Vector[Violation], Document] =
    val next = theme.map(_.copy(id = fixedId))
    document.headId.flatMap(document.node) match
      case Some(head: HeadNode) if of(document) != next =>
        val parts = head.children.filterNot(_ == fixedId) ++ next.map(_.id)
        val nodes = document.nodes.toVector.collect {
          case node if node.id == head.id => head.copy(children = parts)
          case node if node.id != fixedId => node
        }
        Document.build(document.schema, document.rootId, nodes ++ next, document.headId)
      case _ => Right(document)

/** A document's theme as an extension: the node, and the command that sets it. */
final class ThemeExtension private extends Extension:

  val id: ExtensionId = ThemeExtension.id

  override val dependsOn: Vector[ExtensionId] = Vector(FormatExtension.id)

  override def contribute: ExtensionContributions =
    ExtensionContributions(
      nodeTypes = Vector(ThemeNode),
      commands = Vector(
        CommandRegistration(ThemeExtension.SetTheme) { (scope, theme) =>
          ThemeExtension.set(scope, theme): Unit
          CommandResult.Handled
        }
      )
    )

object ThemeExtension:

  val id: ExtensionId = ExtensionId("ember.theme")

  /** Gives the document this theme, in place of the one it has. */
  val SetTheme: EditorCommand[ThemeNode] = EditorCommand.of[ThemeNode]("theme.set")

  def apply(): ThemeExtension = new ThemeExtension

  /** A document without a head cannot hold a theme and stays as it is. */
  def set(scope: TransformScope, theme: ThemeNode): Either[UpdateError, Unit] =
    val document = scope.document
    val node     = theme.copy(id = ThemeNode.fixedId)
    (ThemeNode.of(document), document.headId) match
      case (Some(`node`), _)  => Right(())
      case (Some(_), _)       => scope.replace(node.id, node)
      case (None, Some(head)) => scope.insert(head, document.childrenOf(head).size, node)
      case (None, None)       => Right(())
