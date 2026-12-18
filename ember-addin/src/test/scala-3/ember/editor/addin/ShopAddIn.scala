package ember.editor.addin

import ember.editor.core.DiagnosticPath
import ember.editor.json.{DecodeError, JsonValue}

/** The settings of the test add-in's product list. */
final case class Products(category: String, limit: Int = 6)

/** An add-in as an application writes one: a block part whose settings have had an older version,
  * and an inline part.
  */
object ShopAddIn extends AddIn:

  val manifest: AddInManifest = AddInManifest(AddInId("shop"), "1.4.0", "Shop")

  /** Version 2 named the category `category`; version 1 called it `group` and had no limit. */
  object ProductList extends PartType[Products]:
    val key: PartKey                     = PartKey("shop.products")
    override val version: Int            = 2
    val placement: Placement             = Placement.Block
    def title: String                    = "Product list"
    val defaults: Products               = Products("all")
    def text(settings: Products): String = s"Products of ${settings.category}"

    override def check(settings: Products): Vector[PartProblem] =
      if settings.category == "all" then Vector.empty
      else
        Vector(PartProblem("Choose a category.", Some("category")))
          .filter(_ => settings.category.isEmpty)

    override def references(settings: Products): Vector[PartReference] =
      Vector(PartReference.Record("shop.category", settings.category))

    val codec: SettingsCodec[Products] = SettingsCodec.versioned[Products](settings =>
      JsonValue.obj(
        "category" -> JsonValue.Str(settings.category),
        "limit"    -> JsonValue.num(settings.limit)
      )
    )((version, settings, at) =>
      if version == 1 then settings.string("group", at).map(Products(_))
      else
        for
          category <- settings.string("category", at)
          limit    <- settings.int("limit", at)
          checked  <- Either.cond(
            limit > 0,
            limit,
            DecodeError.InvalidValue(s"$limit products", at.field("limit"))
          )
        yield Products(category, checked)
    )

  object Price extends PartType[String]:
    val key: PartKey                   = PartKey("shop.price")
    val placement: Placement           = Placement.Inline
    def title: String                  = "Price"
    val defaults: String               = "0"
    def text(settings: String): String = s"$settings EUR"
    val codec: SettingsCodec[String]   =
      SettingsCodec.of[String](sku => JsonValue.obj("sku" -> JsonValue.Str(sku)))(
        (settings: JsonValue.Obj, at: DiagnosticPath) => settings.string("sku", at)
      )

  override val parts: Vector[PartType[?]] = Vector(ProductList, Price)
