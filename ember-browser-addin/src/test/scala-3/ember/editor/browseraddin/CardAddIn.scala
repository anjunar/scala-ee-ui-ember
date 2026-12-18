package ember.editor.browseraddin

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.context.Context
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import ember.editor.addin.*
import ember.editor.core.DiagnosticPath
import ember.editor.json.JsonValue
import ember.editor.toolbar.{FormField, FormSection}

/** What the tests' application provides to its parts. */
object CardShop:
  val Currency: Context[String] = Context.create[String]("currency")

final case class Card(title: String, count: Int)

/** A block part, an inline part, a part whose view fails and one without a view. */
object CardParts extends AddIn:

  val manifest: AddInManifest = AddInManifest(AddInId("cards"), "1.0.0", "Cards")

  private def text(name: String): SettingsCodec[String] =
    SettingsCodec.of[String](value => JsonValue.obj(name -> JsonValue.Str(value)))(
      (settings: JsonValue.Obj, at: DiagnosticPath) => settings.string(name, at)
    )

  object CardPart extends PartType[Card]:
    val key: PartKey                 = PartKey("cards.card")
    val placement: Placement         = Placement.Block
    def title: String                = "Card"
    val defaults: Card               = Card("", 1)
    def text(settings: Card): String = s"Card ${settings.title}"

    override def check(settings: Card): Vector[PartProblem] =
      Vector(PartProblem("Give the card a title.", Some("title")))
        .filter(_ => settings.title.isEmpty)

    val codec: SettingsCodec[Card] = SettingsCodec.of[Card](card =>
      JsonValue.obj("title" -> JsonValue.Str(card.title), "count" -> JsonValue.num(card.count))
    )((settings, at) =>
      for
        title <- settings.string("title", at)
        count <- settings.int("count", at)
      yield Card(title, count)
    )

  final class Plain(name: String, val placement: Placement) extends PartType[String]:
    val key: PartKey                   = PartKey(s"cards.$name")
    def title: String                  = name
    val defaults: String               = "0"
    def text(settings: String): String = s"$name $settings"
    val codec: SettingsCodec[String]   = CardParts.text("value")

  val Price  = new Plain("price", Placement.Inline)
  val Broken = new Plain("broken", Placement.Block)
  val Silent = new Plain("silent", Placement.Block)

  override val parts: Vector[PartType[?]] = Vector(CardPart, Price, Broken, Silent)

class CardAddIn extends BrowserAddIn:

  def addIn: AddIn = CardParts

  private final class Words(tag: String, content: String) extends ElementComponent:
    val tagName                  = tag
    override def compose(): Unit =
      addClass("card")
      val shown = CardShop.Currency.inject(using this).fold(content)(unit => s"$content $unit")
      Runtime.mount(TextComponent(shown), this): Unit

  object CardView extends PartView[Card]:
    val part: PartType[Card] = CardParts.CardPart

    def show(settings: Card, context: PartContext): AbstractComponent =
      new Words("section", s"${settings.title} x${settings.count}")

    override def form(settings: Card, context: PartContext): Option[PartForm[Card]] = Some(
      PartForm.fields[Card](
        FormSection(
          "",
          Vector(
            FormField.Text("title", "Title", settings.title),
            FormField.Text("count", "Count", settings.count.toString)
          )
        )
      )(values =>
        values("count").toIntOption
          .toRight(PartProblem("The count is a number.", Some("count")))
          .map(Card(values("title"), _))
      )
    )

  object PriceView extends PartView[String]:
    val part: PartType[String]                                          = CardParts.Price
    def show(settings: String, context: PartContext): AbstractComponent = new Words("b", settings)

  object BrokenView extends PartView[String]:
    val part: PartType[String]                                          = CardParts.Broken
    def show(settings: String, context: PartContext): AbstractComponent = new ElementComponent:
      val tagName                  = "div"
      override def compose(): Unit = throw new IllegalStateException("broken on purpose")

  def views: Vector[PartView[?]] = Vector(CardView, PriceView, BrokenView)
