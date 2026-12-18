package ember.editor.sdt

import ember.editor.core.*

/** Why a layout and its content do not become a page, or a page not a layout and its content. */
enum SdtError extends EditorError:

  /** The layout has no head, in which the page would keep its hidden regions. */
  case NoHead

  /** The layout has no place for the regions it does not show itself. */
  case NoRest

  /** What should be a layout holds content already. */
  case NotALayout(node: NodeId)

  /** The content has two regions of one key. */
  case DuplicateRegion(key: RegionKey)

  /** The layout has blocks where the content has text, or the other way round. */
  case OtherKind(key: RegionKey, layout: RegionKind, content: RegionKind)

  /** Two places of one region show different content. */
  case DifferentContent(key: RegionKey)

  /** Content stands beside the regions of the rest, in none of them. */
  case NotInARegion(nodes: Vector[NodeId])

  /** Text stands in the layout, in no region. It would be the same in every language. */
  case FreeText(nodes: Vector[NodeId])

  /** The content of a region holds a region or the rest. */
  case RegionInRegion(key: RegionKey, node: NodeId)

  /** The content of a region of text is more than one paragraph of text. */
  case NotOneLine(key: RegionKey)

  /** The result breaks a rule of one of its nodes. */
  case Invalid(violations: Vector[Violation])

  def message: String = this match
    case NoHead               => "The layout has no head."
    case NoRest               => "The layout has no place for the regions it does not show itself."
    case NotALayout(node)     => s"`${node.value}` holds content: this is a page, not a layout."
    case DuplicateRegion(key) => s"The content has the region `${key.value}` twice."
    case OtherKind(key, layout, content) =>
      s"The region `${key.value}` is ${name(content)} and stands where the layout has ${name(layout)}."
    case DifferentContent(key) =>
      s"The places of the region `${key.value}` show different content."
    case NotInARegion(nodes) =>
      s"Content stands in no region: ${nodes.map(_.value).mkString(", ")}."
    case FreeText(nodes) =>
      s"Text stands in the layout, in no region: ${nodes.map(_.value).mkString(", ")}."
    case RegionInRegion(key, node) =>
      s"The content of the region `${key.value}` holds a region: `${node.value}`."
    case NotOneLine(key)     => s"The region `${key.value}` holds one line of text."
    case Invalid(violations) => violations.map(_.render).mkString("; ")

  private def name(kind: RegionKind): String = kind match
    case RegionKind.Block  => "a region of blocks"
    case RegionKind.Inline => "a region of text"

  override def path: DiagnosticPath = this match
    case NotALayout(node)        => DiagnosticPath.node(node.value)
    case FreeText(Vector(only))  => DiagnosticPath.node(only.value)
    case RegionInRegion(_, node) => DiagnosticPath.node(node.value)
    case Invalid(Vector(only))   => only.path
    case _                       => DiagnosticPath.Root
