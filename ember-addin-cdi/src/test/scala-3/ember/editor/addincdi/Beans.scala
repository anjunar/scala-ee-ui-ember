package ember.editor.addincdi

import com.anjunar.scalaee.cdi.context.{ApplicationScoped, RequestScoped}
import com.anjunar.scalaee.cdi.inject.Singleton
import ember.editor.addin.*
import ember.editor.json.JsonValue

// The beans of the suites' deployment: two modules with an add-in each, one of them with a service it
// injects, and a filter that answers for the request.

final class TextPart(val key: PartKey, val title: String) extends PartType[String]:
  val placement: Placement           = Placement.Block
  val defaults: String               = ""
  def text(settings: String): String = settings
  val codec: SettingsCodec[String]   =
    SettingsCodec.of[String](value => JsonValue.obj("text" -> JsonValue.Str(value)))(
      (settings, at) => settings.string("text", at)
    )

/** What the blog calls itself, for the test of two add-ins with one name. */
object BlogName:
  var value = "blog"

@Singleton class BlogAddIn extends AddIn:
  val manifest: AddInManifest             = AddInManifest(AddInId(BlogName.value), "1.0.0", "Blog")
  override val parts: Vector[PartType[?]] =
    Vector(new TextPart(PartKey(s"${BlogName.value}.posts"), "Posts"))

trait Categories:
  def names: Vector[String]

@ApplicationScoped class ShopCategories extends Categories:
  def names: Vector[String] = Vector("shoes", "books")

/** An add-in whose parts a service of its module names. */
@ApplicationScoped class ShopAddIn(categories: Categories) extends AddIn:
  def manifest: AddInManifest             = AddInManifest(AddInId("shop"), "1.0.0", "Shop")
  override def parts: Vector[PartType[?]] =
    categories.names.map(name => new TextPart(PartKey(s"shop.$name"), name))

/** What the site of a request has switched on. */
trait Features:
  def switchOn(addIn: String): Unit
  def has(addIn: String): Boolean

@RequestScoped class SiteFeatures extends Features:
  private var on                    = Set.empty[String]
  def switchOn(addIn: String): Unit = on += addIn
  def has(addIn: String): Boolean   = on(addIn)

@ApplicationScoped class FeatureFilter(features: Features) extends AddInFilter:
  def offers(addIn: AddIn, part: PartType[?]): Boolean = features.has(addIn.manifest.id.value)
