package ember.editor.format

import ember.editor.core.*

/** A document with the styles of another one, and the nodes in which it differs from the document
  * it was made from: the style sheet, the styles it replaced or added, the numbering definitions it
  * added with their sheet, and the theme.
  */
final class AdoptedStyles private[format] (val document: Document, val changed: Set[NodeId])

/** Why a document cannot take the styles of another one. */
enum AdoptionError:

  /** One of the two has no head, and so no styles. */
  case NoHead

  /** The document would not be valid with them. */
  case Invalid(violations: Vector[Violation])

/** The styles of one document in another: how a document follows its template, and how every page
  * of a site looks as its design says without being saved again (3.6).
  */
object StyleAdoption:

  private def sheetOf(document: DocumentRead): Option[(StyleSheetNode, Vector[StyleNode])] =
    StyleSheet.nodeOf(document).map { sheet =>
      sheet -> sheet.children.flatMap(document.node).collect { case style: StyleNode => style }
    }

  /** `document` with the styles of `source`: its document defaults; each of its styles in place of
    * the document's of the same id, or added after the document's own; the document's other styles
    * kept; the numbering definitions the source's styles name that the document lacks; and its
    * theme, if it has one. A definition the document has already stays the document's, so that its
    * lists keep their numbers. Nothing of the body changes.
    */
  def adopt(document: Document, source: DocumentRead): Either[AdoptionError, AdoptedStyles] =
    (sheetOf(source), document.headId) match
      case (None, _) | (_, None)                           => Left(AdoptionError.NoHead)
      case (Some((sourceSheet, sourceStyles)), Some(head)) =>
        val current = sheetOf(document)
        val own     = current.fold(Vector.empty[NodeId])(_._1.children)
        val added   = sourceStyles.map(_.id).filterNot(own.contains)
        val sheet   = StyleSheetNode(StyleSheetNode.fixedId, own ++ added, sourceSheet.defaults)
        // Every style the source has, under the id its style id gives it, as ModifyStyle does.
        val styles = sourceStyles.map(style => style.copy(id = StyleNode.nodeIdOf(style.styleId)))
        val changedStyles = styles.filterNot(style => document.node(style.id).contains(style))
        val named         = (sourceSheet.headNodes ++ styles.flatMap(_.headNodes)).toVector
          .filter(id => NumberingDefinitionNode.definitionIdOf(id).isDefined)
          .filterNot(document.contains)
          .distinct
        val definitions = named.flatMap(source.node).collect {
          case definition: NumberingDefinitionNode => definition
        }
        val numbering = Option.when(definitions.nonEmpty) {
          val known = NumberingCatalog.nodeOf(document)
          NumberingSheetNode(
            NumberingSheetNode.fixedId,
            known.fold(Vector.empty[NodeId])(_.children) ++ definitions.map(_.id)
          )
        }
        val theme    = ThemeNode.of(source).filterNot(ThemeNode.of(document).contains)
        val headNode = document.node(head).collect { case node: HeadNode => node }
        val newParts = Vector(
          Option.when(current.isEmpty)(sheet.id),
          numbering.filter(_ => NumberingCatalog.nodeOf(document).isEmpty).map(_.id),
          theme.filter(_ => ThemeNode.of(document).isEmpty).map(_.id)
        ).flatten
        val headWith = headNode
          .filter(_ => newParts.nonEmpty)
          .map(node => node.copy(children = node.children ++ newParts))
        val replaced: Vector[EditorNode] =
          Vector(sheet) ++ changedStyles ++ numbering ++ definitions ++ theme ++ headWith
        val byId  = replaced.map(node => node.id -> node).toMap
        val nodes = document.nodes.toVector.map(node => byId.getOrElse(node.id, node)) ++
          replaced.filterNot(node => document.contains(node.id))
        Document
          .build(document.schema, document.rootId, nodes, document.headId)
          .left
          .map(AdoptionError.Invalid(_))
          .map(built => new AdoptedStyles(built, replaced.map(_.id).toSet))

  /** Whether `document` has the styles of `source` as [[adopt]] gives them: its defaults, each of
    * its styles as it is, and its theme, if it has one.
    */
  def hasStylesOf(document: DocumentRead, source: DocumentRead): Boolean =
    (sheetOf(document), sheetOf(source)) match
      case (Some((sheet, _)), Some((sourceSheet, sourceStyles))) =>
        sheet.defaults == sourceSheet.defaults && sourceStyles.forall { style =>
          val id = StyleNode.nodeIdOf(style.styleId)
          document.node(id).contains(style.copy(id = id))
        } && ThemeNode.of(source).forall(ThemeNode.of(document).contains)
      case _ => false
