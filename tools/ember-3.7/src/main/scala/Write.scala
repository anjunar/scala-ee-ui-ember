import ember.editor.core.*
import ember.editor.document.*
import ember.editor.field.{FieldExtension, FieldHtml, FieldJsonCodecs}
import ember.editor.island.EveryPage
import ember.editor.json.DocumentJson
import ember.editor.sdt.{SdtExtension, SdtHtml, SdtJson}
import ember.editor.ui.DocumentView
import ember.editor.web.{WebOptions, WebProfile}

import scala.scalajs.js

/** Ember 3.7.0 over the pages of the island's tests. */
object Write:

  // What `PageFormat` makes, by the hand of an application of that release.
  private val profile = new DocumentProfile(additions =
    Vector(
      WebProfile.addition(WebOptions(pictures = EveryPage.pictures)),
      ProfileAddition("fields", generator => Vector(FieldExtension(generator)), FieldJsonCodecs.json, FieldHtml.html),
      ProfileAddition("regions", _ => Vector(SdtExtension()), SdtJson.json, SdtHtml.html),
      EveryPage.addIns.profile
    )
  )

  private val schema: Schema = ExtensionResolver
    .resolve(profile.extensions(NodeIdGenerator.sequential("page")))
    .fold(errors => sys.error(errors.map(_.render).mkString("; ")), _.schema)

  private val files = js.Dynamic.global.require("node:fs")

  private def json(page: Document): String =
    DocumentJson.encodeToString(page, profile.json).fold(errors => sys.error(errors.map(_.render).mkString("; ")), identity)

  private def html(page: Document): String = DocumentView.renderToHtml(page, DocumentViews.of(profile))

  def main(args: Array[String]): Unit =
    val said = js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]].drop(2).toVector
    said match
      case "read" +: paths =>
        paths.foreach { path =>
          val stored = files.readFileSync(path, "utf8").asInstanceOf[String]
          DocumentJson.decodeString(stored, schema, profile.json) match
            case Left(errors) =>
              println(s"$path: 3.7.0 does not read it: ${errors.map(_.render).mkString("; ")}")
              js.Dynamic.global.process.exitCode = 1
            case Right(read) =>
              val same = if json(read.document) == stored then "writes the same" else "writes it otherwise"
              println(s"$path: 3.7.0 reads it, ${read.diagnostics.length} remarks, $same, ${html(read.document).length} characters of HTML")
        }
      case _ => files.writeFileSync("../../ember-island/src/test/scala-3/ember/editor/island/Ember37.scala", source): Unit

  private def source: String =
    val pages = EveryPage.all(schema).map((name, page) =>
      s"""  /** `$name` as JSON and as HTML. */
         |  val $name: (String, String) = (
         |    ${literal(json(page))},
         |    ${literal(html(page))}
         |  )
         |""".stripMargin
    )
    s"""package ember.editor.island
       |
       |// format: off
       |// Written by tools/ember-3.7 with the published Ember 3.7.0: not to be changed by hand.
       |
       |/** The pages of [[EveryPage]] as the last release before the views of the JVM stores and shows them. */
       |object Ember37:
       |
       |${pages.mkString("\n")}
       |  val all: Map[String, (String, String)] = Map(${EveryPage.all(schema).map((name, _) => s"\"$name\" -> $name").mkString(", ")})
       |""".stripMargin

  private def literal(text: String): String =
    text.grouped(60000).map(part => s"\"\"\"$part\"\"\"").mkString(" + ")
