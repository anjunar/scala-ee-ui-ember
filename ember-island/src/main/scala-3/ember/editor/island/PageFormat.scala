package ember.editor.island

import ember.editor.core.*
import ember.editor.document.{DocumentProfile, ProfileAddition}
import ember.editor.field.{FieldExtension, FieldHtml, FieldJsonCodecs}
import ember.editor.json.{DecodeConfig, DecodeLimits, DocumentJson}
import ember.editor.sdt.{RegionRestNode, SdtExtension, SdtHtml, SdtJson}
import ember.editor.web.{PictureSizes, WebOptions, WebProfile}

/** What may stand in the documents of a page's editor, beside the text and the parts of add-ins, as
  * data: the page on the server and the editor in the browser each make their profile of it, so
  * that both read and write the same documents.
  *
  * {{{
  * val format    = PageFormat()
  * val documents = PageDocuments(format, addIns.profile)
  *
  * // What visitors see, and what an editor saves.
  * documents.read(json).map(DocumentView.renderToHtml(_, DocumentViews.of(documents.profile)))
  * }}}
  *
  * @param web
  *   bands, grids and the looks of blocks, for a page of a site; `None` for a text in a page, such
  *   as an article
  * @param fields
  *   merge fields: places in the text that say what a record has
  * @param regions
  *   a layout that places what stands in its regions (`Regions.compose`)
  */
final case class PageFormat(
    web: Option[PageWidths] = Some(PageWidths()),
    fields: Boolean = true,
    regions: Boolean = true
):

  /** The profile of these documents.
    *
    * @param parts
    *   the add-ins: `BrowserAddIns.profile` where their parts are shown
    * @param regions
    *   the regions, for an editor with rules of its own; what a reader needs otherwise
    * @param pictures
    *   which sizes the site has of a picture, for a page that visitors see
    * @param beside
    *   what else an application, or an editor, puts into the profile
    */
  def profile(
      parts: ProfileAddition,
      regions: ProfileAddition = PageFormat.regions,
      pictures: PictureSizes = PictureSizes.none,
      beside: Vector[ProfileAddition] = Vector.empty
  ): DocumentProfile = new DocumentProfile(additions =
    web
      .map(widths => WebProfile.addition(WebOptions(widths.content, widths.side, pictures)))
      .toVector ++
      Option.when(fields)(PageFormat.fields) ++
      Option.when(this.regions)(regions) ++ (parts +: beside)
  )

/** How wide the content of a band is that says nothing of it, and the space it keeps to both edges
  * of the window, as in `WebOptions`.
  */
final case class PageWidths(
    content: Length = WebOptions().content,
    side: Length = WebOptions().side
)

object PageFormat:

  private val fields: ProfileAddition = ProfileAddition(
    "fields",
    generator => Vector(FieldExtension(generator)),
    FieldJsonCodecs.json,
    FieldHtml.html
  )

  /** The regions for a program or a reader; an editor has the addition that also shows their
    * frames.
    */
  val regions: ProfileAddition =
    ProfileAddition("regions", _ => Vector(SdtExtension()), SdtJson.json, SdtHtml.html)

/** The documents of a format, the same on the server, which checks them, and in the browser, which
  * shows and edits them. A document with anything else does not load, on neither side.
  */
final class PageDocuments(
    val profile: DocumentProfile,
    limits: DecodeLimits = PageDocuments.Limits
):

  private val extensions: ResolvedExtensions = ExtensionResolver
    .resolve(profile.extensions(NodeIdGenerator.sequential("page")))
    .fold(
      errors => throw EditorContractViolation(errors.map(_.render).mkString("; ")),
      identity
    )

  def schema: Schema = extensions.schema

  /** The JSON as a document, or what is wrong with it. */
  def read(json: String): Either[String, Document] = DocumentJson
    .decodeString(json, schema, profile.json, DecodeConfig(limits = limits))
    .map(_.document)
    .left
    .map(_.map(_.render).mkString("; "))

  def write(document: Document): String = DocumentJson
    .encodeToString(document, profile.json)
    .fold(
      errors => throw EditorContractViolation(errors.map(_.render).mkString("; ")),
      identity
    )

  /** A document in which nothing has been written, as an author begins one. How it looks is the
    * site's, so it brings no styles; where there are regions it has the place they stand in.
    */
  def empty: Document =
    val generator = NodeIdGenerator.sequential("start")
    val written   = valid(profile.emptyDocument(schema, generator, styles = Vector.empty))
    if !schema.knows(RegionRestNode.typeId) then written
    else
      val head = written.headId.toVector.flatMap(written.subtreeOf).flatMap(written.node)
      valid(
        Document.build(
          schema,
          written.rootId,
          Vector(RootNode(written.rootId, Vector(RegionRestNode.fixedId)), RegionRestNode.empty) ++
            head,
          written.headId
        )
      )

  private def valid(document: Either[Vector[Violation], Document]): Document = document.fold(
    violations => throw EditorContractViolation(violations.map(_.render).mkString("; ")),
    identity
  )

object PageDocuments:

  /** Far more than a page needs, and little enough that nobody keeps a server busy with one. */
  val Limits: DecodeLimits =
    DecodeLimits(maxSourceChars = 2 * 1024 * 1024, maxNodes = 20_000, maxChildren = 5_000)

  def apply(
      format: PageFormat,
      parts: ProfileAddition,
      pictures: PictureSizes = PictureSizes.none
  ): PageDocuments = new PageDocuments(format.profile(parts, pictures = pictures))
