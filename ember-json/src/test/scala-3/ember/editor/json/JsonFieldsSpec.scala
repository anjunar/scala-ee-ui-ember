package ember.editor.json

import ember.editor.core.DiagnosticPath
import org.scalatest.flatspec.AnyFlatSpec
import org.scalatest.matchers.should.Matchers

class JsonFieldsSpec extends AnyFlatSpec with Matchers:

  private val at       = DiagnosticPath.field("settings")
  private val settings = JsonValue.obj(
    "heading" -> JsonValue.Bool(true),
    "search"  -> JsonValue.Bool(false),
    "limit"   -> JsonValue.num(6)
  )

  "A boolean field" should "be read as it was written" in {
    settings.boolean("heading", at) shouldBe Right(true)
    settings.boolean("search", at) shouldBe Right(false)
  }

  it should "say where it is missing, and where something else stands in its place" in {
    settings.boolean("pager", at) shouldBe Left(DecodeError.MissingField("pager", at))
    settings.boolean("limit", at) shouldBe
      Left(DecodeError.TypeMismatch("boolean", "number", at.field("limit")))
  }
