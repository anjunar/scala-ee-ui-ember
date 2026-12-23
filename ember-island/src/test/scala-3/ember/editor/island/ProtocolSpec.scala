package ember.editor.island

import ember.editor.addin.{PartKey, PartPayload}
import ember.editor.core.*
import ember.editor.json.JsonValue
import ember.editor.ribbon.Place
import ember.editor.toolbar.{FormField, FormOption, FormSection}
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

/** What the page and the editor tell each other arrives as it was said, and what is no such thing
  * is as if nobody had said it.
  */
final class ProtocolSpec extends AnyFlatSpec with Matchers:

  private val part = PartPayload(
    PartKey("shop.offer"),
    2,
    JsonValue.obj(
      "title" -> JsonValue.Str("Tee \"grün\" <1>\u2028\n"),
      "price" -> JsonValue.num(3),
      "tags"  -> JsonValue.arr(Vector(JsonValue.Str("a"), JsonValue.Bool(true)))
    ),
    "Angebot Tee"
  )

  private val fields = Vector(
    FormField.Text("title", "Titel", "Tee", Vector("Tee", "Kaffee"), 30),
    FormField.Choice(
      "shop",
      "Laden",
      Vector(FormOption("1", "Bücher"), FormOption("2", "Merch", Some(0xff0000))),
      "2"
    ),
    FormField.Check("open", "Offen", "true"),
    FormField.Lines("text", "Text", "eine\nzwei", 4, 40),
    FormField.Secret("key", "Schlüssel", 12)
  )

  // Over the way it goes: as text.
  private def sent(value: JsonValue): JsonValue.Obj =
    Protocol.read(Protocol.write(value)).getOrElse(fail("no object"))

  "A part" should "arrive with its settings and its words" in {
    Protocol.payload(sent(Protocol.payload(part))) shouldBe Some(part)
  }

  "A form" should "arrive with every kind of field" in {
    val form = AskedForm(
      NodeId("n1"),
      part,
      Vector(FormSection("Oben", fields.take(2)), FormSection("", fields.drop(2)))
    )
    AskedForm.read(sent(form.json)) shouldBe Some(form)
  }

  "An answer to a form" should "arrive as settings or as what is wrong" in
    Vector(Answered(7, Right(part)), Answered(8, Left("Kein Titel.")), Answered(9, Left("")))
      .foreach(answer => Answered.read(sent(answer.json)) shouldBe Some(answer))

  "A selection" should "arrive as a range or as whole nodes" in {
    val here  = Point.Text(NodeId("t"), 3, Affinity.Before)
    val there = Point.Children(NodeId("p"), 1, Affinity.After)
    Vector(
      RangeSelection(here, there),
      RangeSelection(there, there),
      NodeSelection(Set(NodeId("a"), NodeId("b")))
    ).foreach(selection =>
      Protocol
        .selection(Some(selection))
        .flatMap(said => Protocol.selection(sent(said))) shouldBe Some(selection)
    )
    Protocol.selection(None) shouldBe None
  }

  "The orders" should "arrive in their order, each with what it needs" in {
    val orders = Orders(
      "page-1",
      Vector(
        Order.Piece("{\"a\":1}", Vector("a" -> "a-2", "b" -> "b")),
        Order.Field("title"),
        Order.Change(NodeId("n"), part),
        Order.Closed(NodeId("n")),
        Order.Go("intro"),
        Order.ToDevice("intro"),
        Order.ToContent(NodeId("n")),
        Order.Say("Das geht nicht.")
      ).zipWithIndex.map((order, at) => (at + 3) -> order)
    )
    Orders.read(sent(orders.json)) shouldBe Some(orders)
  }

  "A place in the ribbon" should "arrive" in
    Vector(Place.First, Place.Last, Place.Before("a", "b"), Place.After("c"))
      .foreach(place => Protocol.place(sent(Protocol.place(place))) shouldBe place)

  "What is no message" should "be as if it had not been said" in {
    Vector("", "{", "null", "[1]", "\"text\"", "{\"a\":" * 5000)
      .foreach(text => Protocol.read(text) shouldBe None)

    val strange = Vector(
      "{}",
      """{"node":7,"part":[],"turn":"1","page":3,"do":"dance","kind":"left","key":"k"}""",
      """{"node":"","turn":1.5,"part":{"key":"no key","version":1,"settings":{}},"do":""}""",
      """{"anchor":{"node":"t","at":-1},"focus":{"node":"t","at":2},"nodes":["",4]}"""
    ).flatMap(Protocol.read)
    strange should have size 4
    strange.foreach { said =>
      Protocol.payload(said) shouldBe None
      AskedForm.read(said) shouldBe None
      Answered.read(said) shouldBe None
      Order.read(said) shouldBe None
      Orders.read(said) shouldBe None
      Protocol.selection(said) shouldBe None
      Protocol.place(said) shouldBe Place.Last
    }
  }

  "A list" should "arrive without what cannot be read in it" in {
    val said = Protocol
      .read(
        """{"page":"p","waiting":[7,{"number":1},{"number":2,"order":{"do":"go","region":"r"}}]}"""
      )
      .flatMap(Orders.read)
    said shouldBe Some(Orders("p", Vector(2 -> Order.Go("r"))))
  }
