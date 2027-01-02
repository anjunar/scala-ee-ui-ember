package ember.editor.web

import ember.editor.core.*
import ember.editor.document.{ProfileAddition, StyleJsonCodecs}
import ember.editor.format.ThemeExtension
import ember.editor.html.HtmlSupport
import ember.editor.image.MediaUrlPolicy
import ember.editor.json.JsonSupport
import ember.editor.richtext.RichText
import ember.editor.section.{SectionExtension, SectionHtml, SectionJsonCodecs}

/** The web properties as an extension, with the commands of [[WebCommands]], the [[WebIndex]] and
  * the levels of a page that [[LevelCommands]] choose. It stands on the sections, whose nodes carry
  * the bands, and on the theme, which says what all pages of a site have in common.
  */
final class WebExtension private (generator: NodeIdGenerator) extends Extension:

  val id: ExtensionId = WebExtension.id

  override val dependsOn: Vector[ExtensionId] =
    Vector(SectionExtension.id, ThemeExtension.id)

  override def contribute: ExtensionContributions =
    ExtensionContributions(
      fields = Vector(WebIndex, PageLevels),
      properties = WebProperties.all,
      commands = Vector(
        CommandRegistration(WebCommands.InsertBand)((scope, setup) =>
          WebEditing.insertBand(scope, generator, setup)
        ),
        CommandRegistration(WebCommands.DeleteBand)((scope, _) => WebEditing.deleteBand(scope)),
        CommandRegistration(WebCommands.MoveBand)((scope, move) =>
          WebEditing.moveBand(scope, move)
        ),
        CommandRegistration(WebCommands.InsertPiece)((scope, piece) =>
          PieceEditing.insert(scope, piece)
        ),
        CommandRegistration(LevelCommands.Choose)(LevelEditing.choose(_, _)),
        CommandRegistration(LevelCommands.Outward)((scope, _) => LevelEditing.outward(scope)),
        CommandRegistration(LevelCommands.Inward)((scope, _) => LevelEditing.inward(scope)),
        CommandRegistration(LevelCommands.Outline)(LevelEditing.outline(_, _)),
        CommandRegistration(
          RichText.DeleteBackward,
          CommandPriority.Critical,
          (scope, _) => LevelEditing.remove(scope, generator)
        ),
        CommandRegistration(
          RichText.DeleteForward,
          CommandPriority.Critical,
          (scope, _) => LevelEditing.remove(scope, generator)
        )
      )
    )

  override def install(session: EditorSession): Subscription =
    session.intercept(LevelEditing.Keeping)

object WebExtension:

  val id: ExtensionId = ExtensionId("ember.web")

  def apply(generator: NodeIdGenerator): WebExtension = new WebExtension(generator)

/** What turns the Word profile into that of a web page (W2.2 of the add-ins' plan, 10.1). The
  * profile itself, and every profile without this addition, stays as it is and knows none of it.
  */
object WebProfile:

  /** The addition for a profile.
    *
    * @param media
    *   which background pictures a document may name: the profile's own policy
    * @param sections
    *   `false` where another addition brings the sections already, as that of the pages does
    */
  def addition(
      options: WebOptions = WebOptions(),
      media: MediaUrlPolicy = MediaUrlPolicy.default,
      sections: Boolean = true
  ): ProfileAddition =
    val json =
      StyleJsonCodecs.themed ++ JsonSupport.empty.withProperties(WebJsonCodecs.properties(media))
    val html = HtmlSupport.empty.laidOutBy(WebLayout(options))
    if sections then
      ProfileAddition(
        "web",
        generator => Vector(SectionExtension(generator), ThemeExtension(), WebExtension(generator)),
        SectionJsonCodecs.json ++ json,
        SectionHtml.html ++ html
      )
    else
      ProfileAddition(
        "web",
        generator => Vector(ThemeExtension(), WebExtension(generator)),
        json,
        html
      )
