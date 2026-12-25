import org.scalajs.linker.interface.{ESVersion, ModuleKind}
import org.scalajs.sbtplugin.ScalaJSPlugin

import scala.util.chaining.scalaUtilChainingOps

version      := "3.10.0-SNAPSHOT"
organization := "com.anjunar"
scalaVersion := scalaV
ThisBuild / scalafixDependencies += "com.anjunar" %% "scala-ee-ui-rules" % "1.1.0"

// Avoids locked inter-project jars on Windows when the persistent sbt server is used.
// Fuer die Meta-Build gilt dasselbe eine Ebene hoeher, siehe project/build.sbt.
exportJars := false

// ---------------------------------------------------------------------------
// sbt 2: blanke Settings sind *common settings* und werden in jedes Subprojekt
// injiziert. Das ist hier keine Stilfrage, sondern die konkrete Gefahr aus P01:
// ein `libraryDependencies += "org.scala-js" %% "scalajs-dom"` auf oberster Ebene
// wuerde den browserfreien Core mitvergiften, ohne dass es irgendwo sichtbar waere.
// Deshalb steht unten *keine* Abhaengigkeit blank -- jede haengt an einem
// benannten Settings-Block, den ein Projekt bewusst waehlt.
//
// Naming (3.0, C-WL15 and Q-WL12 of docs/WORD-LEVEL-PLAN.md), as Scala EE UI names its modules:
// folder and sbt ID `ember-<module>`, artifact `scala-ee-ui-ember-<module>` (the ID behind the
// family prefix), Scala package `ember.editor.<module>`. Up to 2.1 ID and artifact were
// `scalajs-ember-<module>`. The module table is in UI_EDITOR_ARCHITECTURE.md §6; a module is
// created in the phase that needs it -- no empty placeholders.
// ---------------------------------------------------------------------------

// ---------------------------------------------------------------------------
// 2.1, FX0 of docs/JAVAFX-PLAN.md: the headless modules on Scala.js and on the JVM.
//
// core, rich-text, list, link, image, code, table, history, html, markdown, json and
// standard-formats are built from one source tree for both platforms with sbt 2's project
// matrix, as Scala EE UI builds its core. The modules that render with Scala EE UI have a JVM row
// as well, on which a server renders the editor (3.8, `viewRows`). What is left is a plain
// Scala.js project that depends on the Scala.js rows (`emberCoreJS` and so on, below).
//
// The Scala.js row is the matrix's default row, its sbt ID the plain one (`ember-core`); it
// publishes `scala-ee-ui-ember-core_sjs1_3`. The JVM row is `ember-coreJVM` and publishes
// `scala-ee-ui-ember-core_3`: one artifact name, the platform in the suffix (Q-FX2). Shared
// sources stay in `src/main/scala-3`; what one platform needs alone lives in `src/main/scala-js`
// or `src/main/scala-jvm`, and the same under `src/test`.
//
// A matrix row's base directory is sbt's `.sbt/matrix/<id>`, not the module directory: a path
// into the module is `projectMatrixBaseDirectory`, as the Markdown NOTICE mapping below shows.
// ---------------------------------------------------------------------------

lazy val scalaV = "3.9.0"

/** The Scala.js row is the default: its sbt ID has no suffix, the JVM row's ends in `JVM`. */
lazy val scalaJsFirst = Seq(VirtualAxis.js, VirtualAxis.scalaABIVersion(scalaV))

def platformSources(platform: String): Seq[Setting[?]] = Seq(
  Compile / unmanagedSourceDirectories +=
    projectMatrixBaseDirectory.value / "src" / "main" / s"scala-$platform",
  Test / unmanagedSourceDirectories +=
    projectMatrixBaseDirectory.value / "src" / "test" / s"scala-$platform"
)

/** What no cross module may import on either row: Scala.js's own packages (`org.scalajs.dom`
  * was banned before; the whole of `org.scalajs` is now) and JavaFX. The JVM row also bans
  * `scala.scalajs`, which the Scala.js row may use in `src/main/scala-js` alone.
  */
lazy val crossForbiddenImports = Seq("org.scalajs", "javafx")

/** The same as artifacts, matched against `organization:name` by the sbt lint. The JVM row also
  * bans every artifact of `org.scala-js`. `tools/verify-editor-boundaries.mjs` matches artifact
  * names only, so these two entries are the sbt lint's alone.
  */
lazy val crossForbiddenModules = Seq("org.openjfx:")

/** The two rows of a headless module, each with the module's boundary (see `boundarySettings`).
  * The JVM row's project edges are the JVM rows of the same modules, `<id>JVM`.
  */
def crossRows(
    allowedProjects: Seq[String],
    forbiddenImports: Seq[String],
    forbiddenModules: Seq[String] = forbiddenArtifacts :+ "scalajs-dom",
    allowedModules: Seq[String] = Seq.empty
)(matrix: ProjectMatrix): ProjectMatrix =
  matrix
    .defaultAxes(scalaJsFirst*)
    .jsPlatform(
      scalaVersions = Seq(scalaV),
      settings = commonJsSettings ++ platformSources("js") ++ boundarySettings(
        allowedProjects = allowedProjects,
        forbiddenImports = forbiddenImports ++ crossForbiddenImports,
        forbiddenModules = forbiddenModules ++ crossForbiddenModules,
        allowedModules = allowedModules
      )
    )
    .jvmPlatform(
      scalaVersions = Seq(scalaV),
      settings = platformSources("jvm") ++ boundarySettings(
        allowedProjects = allowedProjects.map(_ + "JVM"),
        forbiddenImports = forbiddenImports ++ crossForbiddenImports :+ "scala.scalajs",
        forbiddenModules = forbiddenModules ++ crossForbiddenModules :+ "org.scala-js:",
        allowedModules = allowedModules
      )
    )

/** The two rows of a module that renders with Scala EE UI. Its JVM row renders the editor for a server that runs on a JVM
  * (docs/ARCHITECTURE.md of Scala EE UI, 12.5): the same sources, where whatever touches the DOM runs in a browser only,
  * as on Node.js. scalajs-dom comes with Scala EE UI there, as the types alone.
  */
def viewRows(
    allowedProjects: Seq[String],
    forbiddenImports: Seq[String],
    allowedModules: Seq[String],
    jvmSettings: Seq[Setting[?]] = Nil
)(matrix: ProjectMatrix): ProjectMatrix =
  matrix
    .defaultAxes(scalaJsFirst*)
    .jsPlatform(
      scalaVersions = Seq(scalaV),
      settings = domSettings ++ commonJsSettings ++ platformSources("js") ++ boundarySettings(
        allowedProjects = allowedProjects,
        forbiddenImports = forbiddenImports,
        allowedModules = allowedModules
      )
    )
    .jvmPlatform(
      scalaVersions = Seq(scalaV),
      settings = platformSources("jvm") ++ boundarySettings(
        allowedProjects = allowedProjects.map(_ + "JVM"),
        forbiddenImports = forbiddenImports,
        allowedModules = allowedModules
      ) ++ jvmSettings
    )

/** A stylesheet of a module in the browser: a file of its JAR, for a page that links it, and a string of its code, for one
  * into which the module writes it. The file is the source of both.
  */
def stylesheet(file: String, in: String, name: String): Seq[Setting[?]] = Seq(
  Compile / sourceGenerators += Def.task {
    StylesheetText.generate(
      css = projectMatrixBaseDirectory.value / "src" / "main" / "resources" / file,
      target = (Compile / sourceManaged).value,
      in = in,
      name = name
    )
  }.taskValue
)

lazy val commonJsSettings = Seq(
  scalaJSLinkerConfig := scalaJSLinkerConfig.value
    .withModuleKind(ModuleKind.ESModule)
    .withESFeatures(_.withESVersion(ESVersion.ES2021))
    .withSourceMap(true),
  // Full links are CI/release measurements. Release each optimizer after linking so
  // independent profile applications do not retain four incremental optimizer heaps.
  Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withBatchMode(true))
) ++ JsTestAdapters.settings

/** The program of an island: a classic script, which a browser takes as a module as well, made small. It is a resource
  * of the page's JAR, and the harness of the browser tests serves it from `target`, too.
  */
def islandProgram(directory: String): Seq[Setting[?]] = Seq(
  Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.NoModule).withSourceMap(false)),
  Compile / fullLinkJS / scalaJSLinkerConfig ~= (_.withClosureCompiler(true): @scala.annotation.nowarn),
  Compile / fullLinkJS / scalaJSLinkerOutputDirectory :=
    (LocalRootProject / baseDirectory).value / "target" / directory
)

/** The licence of the icons, for a JAR with a program that has them. */
lazy val iconLicences = Def.task {
  val licences = (LocalRootProject / baseDirectory).value / "ember-icons"
  val target   = (Compile / resourceManaged).value / "META-INF" / "licenses"
  Seq("NOTICE", "LICENSE-Apache-2.0.txt").map { name =>
    IO.copyFile(licences / name, target / name)
    target / name
  }
}

// A project's Node processes end with its tests, not with the command (F-DX1-7).
JsTestAdapters.global

// Nur ScalaTest, Test-Scope. Landet nicht im POM der Kompilierabhaengigkeiten.
lazy val testSettings = Seq(
  libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19" % Test
)

// Ausschliesslich fuer Module, die `org.scalajs.dom` selbst importieren -- bislang nur der
// Harness. `ember-ui` steht bewusst nicht hier: es spricht ausschliesslich ui-core-Typen an
// und bekommt scalajs-dom transitiv, ohne selbst eine Meinung dazu zu haben.
// `ember-core` waehlt diesen Block ebenfalls nicht, und dort ist es eine Grenze (§7).
lazy val domSettings = Seq(
  libraryDependencies += "org.scala-js" %% "scalajs-dom" % "2.8.1"
)

lazy val publishSettings = Seq(
  // Leerer Doc-Jar: Maven Central verlangt, dass das Artefakt existiert, nicht dass
  // Inhalt drin ist. Gleiche Entscheidung wie in scalajs-ui.
  Compile / doc / sources := Seq.empty,
  publishMavenStyle       := true,
  pomIncludeRepository    := { _ => false },
  versionScheme           := Some("early-semver"),
  licenses                := Seq("MIT" -> uri("https://opensource.org/licenses/MIT")),
  homepage                := Some(uri("https://github.com/anjunar/scala-ee-ui-ember")),
  // Central validates these POM fields and rejects a bundle without them.
  organizationName     := "Anjunar",
  organizationHomepage := Some(uri("https://github.com/anjunar")),
  scmInfo              := Some(
    ScmInfo(
      uri("https://github.com/anjunar/scala-ee-ui-ember"),
      "scm:git:https://github.com/anjunar/scala-ee-ui-ember.git",
      Some("scm:git:git@github.com:anjunar/scala-ee-ui-ember.git")
    )
  ),
  developers := List(
    Developer(
      id = "anjunar",
      name = "Patrick Bittner",
      email = "anjunar@gmx.de",
      url = uri("https://github.com/anjunar")
    )
  ),
  // Releases go to sbt 2's local staging directory (`target/sona-staging`), which
  // scripts/publish-central.* zips and uploads to the Central Portal. Snapshots go
  // straight to the Central snapshot repository.
  publishTo := {
    if (version.value.endsWith("-SNAPSHOT"))
      Some("central-snapshots" at "https://central.sonatype.com/repository/maven-snapshots/")
    else localStaging.value
  }
)

// Binaerabhaengigkeit auf ui-core von Maven Central, seit P17 statt der Quell-Abhaengigkeit
// auf das Nachbarverzeichnis.
//
// Vorher band `ProjectRef(file("../scalajs-ui"), "scalajs-ui-core")` das Submodul direkt aus
// den Quellen ein. Das war richtig, solange ui-core sich unter uns bewegte: der Editor war
// dessen erster ernsthafter Konsument, und jeder Befund dort musste sofort dort behoben werden
// koennen. Der Preis war, dass beide Builds aneinander haengen -- ein halb gespeicherter Stand
// im Nachbarverzeichnis hat diesen Build mehrfach zum Stehen gebracht, ohne dass hier etwas
// falsch war.
//
// 1.0.0 ist abgenommen und veroeffentlicht, also endet die Kopplung. Beide Repos lassen sich
// jetzt parallel bearbeiten, und was hier gebaut wird, haengt an einer Version statt an einem
// Arbeitsverzeichnis. Der Weg zurueck ist eine Zeile, falls ui-core noch einmal im Gleichschritt
// wachsen muss.
//
// `%%` und nicht `%%%`, obwohl das aufgeloeste Artefakt `scalajs-ui-core_sjs1_3` heisst und
// nicht `_3`: in einem Projekt mit aktiviertem `ScalaJSPlugin` setzt das Plugin das
// `sjs1_`-Praefix fuer `CrossVersion.binary` bereits selbst. `%%%` waere hier ausserdem gar
// nicht verfuegbar -- der Operator gehoert sbt-platform-deps und ist auf oberster Ebene einer
// build.sbt nicht im Scope; ihn zu importieren verschattet obendrein `Project`. Und wer das
// Praefix von Hand nachhilft (`.cross(ScalaJSCrossVersion.binary)`), bekommt es zweimal:
// `scalajs-ui-core_sjs1_sjs1_3` gibt es auf Central nicht.
//
// Transitiv kommen `scalajs-dom` 2.8.1 und `com.anjunar:scala-reflect` mit -- derselbe Satz
// wie vorher, nur nicht mehr ueber den Projektgraphen.
//
// Konsumenten sind `ember-ui`, `ember-integration` und `ember-demo`. Fuer `ember-ui` war die
// Publish-Regel aus §6 schon vorher gewahrt (der POM nannte das veroeffentlichte Artefakt);
// jetzt ist sie es ohne Fussnote. `ember-core` und `ember-rich-text` bleiben headless (§7).
// Scala EE UI (UI8, the port of scalajs-ui 1.1.x): the browser module for the components and the DOM, and the server
// module for a render without a browser, which 1.x had in ui-core as `SsrCursor`. Scala EE Property comes with them.
//
// 1.3 goes with Scala EE Remote 0.10; the JVM rows of `viewRows` need the JVM rows it has since 1.2.
// `-Dember.scalaEeUi.version=...` builds against another one, a snapshot for example.
lazy val scalaEeUiV = sys.props.getOrElse("ember.scalaEeUi.version", "1.3.0")

// Scala EE CDI, for `ember-addin-cdi` alone. It has a line of its own beside Scala EE UI's.
lazy val scalaEeCdiV = "1.1.0"

lazy val uiCoreSettings = Seq(
  libraryDependencies ++= Seq(
    "com.anjunar" %% "scala-ee-ui-browser" % scalaEeUiV,
    "com.anjunar" %% "scala-ee-ui-ssr"     % scalaEeUiV
  )
)

// The modules that may know the UI: Scala EE UI's core, browser and server modules, matched with the `_` that ends
// an artifact's name, so that a further module of it is not allowed by its prefix.
lazy val uiModules = Seq("scala-ee-ui-core_", "scala-ee-ui-browser_", "scala-ee-ui-ssr_")

// Grenze aus Architektur §7 als Compile-Gate.
//
// Warum nicht an `Test / test`: `testOnly` -- der Befehl aus dem Abnahme-Gate -- haengt nicht
// an `test`, ein dortiger Hook wuerde also genau im Ernstfall schweigen.
//
// Warum an `Compile / sources` und nicht an `Compile / compile`: sbt 2 cached Taskergebnisse
// und verlangt dafuer `JsonFormat`/`HashWriter`. `compile` neu zuzuweisen scheitert an
// `JsonFormat[xsbti.compile.CompileAnalysis]`; es ginge nur mit `Def.uncached`, und das haette
// den Compile-Schritt selbst aus dem Action-Cache genommen (gemessen: 87% Cache-Trefferquote).
// Diesen Preis fuer einen Lint zu zahlen waere falsch herum. `sources` liefert dagegen einen
// serialisierbaren Wert, und "pruefe die Quellen, bevor der Compiler sie bekommt" ist fuer
// einen Import-Lint ohnehin die genauere Aussage. `compile` haengt an `sources`, `Test/compile`
// und damit `testOnly` ebenfalls -- der Hook greift auf allen Wegen.
//
// Der Lint selbst ist bewusst uncached: er liest `update` und `thisProject`, deren Werte sbt
// nicht hashen kann, und ein Lint, der wegen eines Cache-Treffers stumm bleibt, ist wertlos.
lazy val boundaryCheck  = taskKey[Unit]("Prueft die Abhaengigkeitsgrenze dieses Moduls.")
lazy val editorMetadata = taskKey[File]("Exports resolved editor dependency and source boundaries.")
lazy val editorAllowedProjects  = settingKey[Seq[String]]("Allowed editor project edges.")
lazy val editorForbiddenImports = settingKey[Seq[String]]("Forbidden source imports.")
lazy val editorForbiddenModules = settingKey[Seq[String]]("Forbidden resolved modules.")
lazy val editorAllowedModules   = settingKey[Seq[String]]("Explicit module exceptions.")

editorAllowedProjects  := Seq.empty
editorForbiddenImports := Seq.empty
editorForbiddenModules := Seq.empty
editorAllowedModules   := Seq.empty
editorMetadata         := Def.uncached {
  EditorMetadata.write(
    (LocalRootProject / baseDirectory).value / "target" / "editor-metadata" / s"${thisProject.value.id}.json",
    thisProject.value.id,
    thisProject.value.dependencies.map(d =>
      d.project.project -> d.configuration.getOrElse("compile->compile")
    ),
    update.value
      .configuration(sbt.librarymanagement.ConfigRef("compile"))
      .toSeq
      .flatMap(_.modules)
      .map(m => s"${m.module.organization}:${m.module.name}:${m.module.revision}"),
    editorAllowedProjects.value,
    editorForbiddenImports.value,
    editorForbiddenModules.value,
    editorAllowedModules.value,
    (Compile / unmanagedSources).value,
    (publish / skip).value
  )
}

// Artefakte, die in keinem Editor-Modul etwas zu suchen haben. Die Editor-Module sind
// allesamt headless oder haengen hoechstens an ui-core -- `scalajs-lexical` gehoert zum
// abzuloesenden Prototyp im Nachbar-Repo (Architektur §25).
// Apache Lucene is `ember-fx-spelling`'s alone (Q-WL7).
lazy val forbiddenArtifacts = Seq("scalajs-ui", "scalajs-lexical", "scala-ee-ui", "org.apache.lucene:")

// This build's own artifacts. Since 3.0 they carry the family prefix (Q-WL12), so `scala-ee-ui`
// above would catch every one of them; the allowed projects judge them instead, by sbt ID.
lazy val ownArtifactPrefix = "scala-ee-ui-ember-"

// Pakete, die kein Modul unterhalb der UI-Schicht importieren darf.
lazy val forbiddenJfxImports =
  Seq(
    "org.scalajs.dom",
    "ui.core",
    "ui.forms",
    "ui.controls",
    "ui.viewport",
    "ui.router",
    "ui.json",
    "ui.bridge",
    "com.anjunar.scalaee.ui",
    "com.anjunar.scalaee.property"
  )

/** Der Grenz-Lint fuer ein Modul.
  *
  * @param allowedProjects
  *   Projekt-IDs dieses Builds, von denen das Modul abhaengen darf. Alles andere ist ein Fehler --
  *   eine Allowlist, weil §6 den Modulgraphen abschliessend aufzaehlt.
  * @param forbiddenImports
  *   Paketpraefixe, die nicht importiert werden duerfen. Enthaelt bewusst auch Pakete, die es noch
  *   gar nicht gibt: die Regel soll stehen, bevor jemand dagegen verstossen kann.
  * @param allowedModules
  *   Artefakte, die trotz Blocklist erlaubt sind. Bislang genau eines: `scalajs-ui-core` in den
  *   drei Modulen, die UI kennen duerfen.
  */
def boundarySettings(
    allowedProjects: Seq[String],
    forbiddenImports: Seq[String],
    forbiddenModules: Seq[String] = forbiddenArtifacts,
    allowedModules: Seq[String] = Seq.empty
): Seq[Setting[?]] = Seq(
  editorAllowedProjects  := allowedProjects,
  editorForbiddenImports := forbiddenImports,
  editorForbiddenModules := forbiddenModules,
  editorAllowedModules   := allowedModules,
  boundaryCheck          := Def.uncached {
    val log      = streams.value.log
    val moduleId = thisProject.value.id

    val failure = EditorBoundary.report(
      moduleName = moduleId,
      projectDependencies = thisProject.value.dependencies.map(_.project.project),
      allowedProjects = allowedProjects,
      resolvedModules = update.value.allModules
        .filterNot(module =>
          module.organization == "com.anjunar" && module.name.startsWith(ownArtifactPrefix)
        )
        .map(module => s"${module.organization}:${module.name}"),
      forbiddenModules = forbiddenModules,
      importViolations = EditorBoundary.scanImports(
        (Compile / unmanagedSourceDirectories).value ++ (Test / unmanagedSourceDirectories).value,
        forbiddenImports
      ),
      allowedModules = allowedModules
    )

    failure.foreach(sys.error)
    log.debug(s"$moduleId: Abhaengigkeitsgrenze eingehalten.")
  },
  Compile / sources := (Compile / sources).dependsOn(boundaryCheck).value
)

// Module, die auf dem Kern aufbauen, duerfen nicht zurueck in die Schichten ueber ihnen
// greifen. Diese Pakete existieren teilweise noch nicht; die Regel steht trotzdem.
lazy val forbiddenUpwardImports =
  Seq(
    "ember.editor.ui",
    "ember.editor.browser",
    "ember.editor.input",
    "ember.editor.forms",
    "ember.editor.toolbar",
    "ember.editor.control"
  )

lazy val emberCore = projectMatrix
  .in(file("ember-core"))
  .withId("ember-core")
  .settings(
    name        := "scala-ee-ui-ember-core",
    moduleName  := "scala-ee-ui-ember-core",
    description := "Headless document model, transactions and commands for the Ember editor."
  )
  .settings(testSettings)
  .settings(publishSettings)
  // §6: Der Kern haengt an nichts ausser der Standardbibliothek, und er kennt keines der
  // Module, die auf ihm aufbauen -- auch nicht die Formatmodule.
  .pipe(
    crossRows(
      allowedProjects = Seq.empty,
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq(
          "ember.editor.richtext",
          "ember.editor.html",
          "ember.editor.markdown",
          "ember.editor.json"
        )
    )
  )

lazy val emberRichText = projectMatrix
  .in(file("ember-rich-text"))
  .withId("ember-rich-text")
  .dependsOn(emberCore)
  .settings(
    name        := "scala-ee-ui-ember-rich-text",
    moduleName  := "scala-ee-ui-ember-rich-text",
    description := "Paragraphs, marks and text editing semantics for the Ember editor."
  )
  .settings(testSettings)
  .settings(publishSettings)
  // §6: rich-text haengt ausschliesslich am Kern. Ebenfalls headless -- die
  // Unicode-Grenzen sind reines Scala, kein `Intl.Segmenter`.
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports
    )
  )

// §6: List/ListItem, Ein-/Ausruecken, Listennormalisierung. Haengt am Rich-Text-Profil, weil
// ein ListItem Blockinhalte enthaelt (§8.2) und der haeufigste davon ein Absatz ist.
// WL3 (docs/WORD-LEVEL-PLAN.md, 5.4 and section 7): on ember-format for the numbering definitions,
// which only the Word profile's NumberingExtension reads; the content profile links none of it.
lazy val emberList = projectMatrix
  .in(file("ember-list"))
  .withId("ember-list")
  .dependsOn(emberCore, emberRichText, emberFormat)
  .settings(
    name        := "scala-ee-ui-ember-list",
    moduleName  := "scala-ee-ui-ember-list",
    description := "Ordered and unordered lists with indent, outdent and normalisation, and their numbering definitions."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text", "ember-format"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// docs/WORD-LEVEL-PLAN.md, 5.3 and section 7: the formatting of the Word profile. Typed values, the
// marks with values, the paragraph vocabulary, styles in the head and the resolver. Headless, on
// the core and the rich-text profile alone; its formats (JSON, HTML) live in
// ember-document-formats, its views in ember-document and ember-fx-document.
lazy val emberFormat = projectMatrix
  .in(file("ember-format"))
  .withId("ember-format")
  .dependsOn(emberCore, emberRichText)
  .settings(
    name        := "scala-ee-ui-ember-format",
    moduleName  := "scala-ee-ui-ember-format",
    description := "Character and paragraph formatting, styles and their resolution for Ember."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// WL5: sections and the page vocabulary (docs/WORD-LEVEL-PLAN.md, 5.2.3): section breaks among the body's blocks,
// the first section's setup in the head, their commands, JSON and HTML. The Word profile adds it through its
// additions; `ember-document-formats` and the controls do not depend on it, so that the mail profile pays nothing
// for pages (5.12, D-WL77). The profile is a test dependency only, for round trips in the whole profile.
lazy val emberSection = projectMatrix
  .in(file("ember-section"))
  .withId("ember-section")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberJson,
    emberHtml,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-section",
    moduleName  := "scala-ee-ui-ember-section",
    description := "Sections, page setup and section breaks for Ember's Word profile."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-json",
        "ember-html",
        "ember-history",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// WL6: notes (docs/WORD-LEVEL-PLAN.md, 5.2.4): footnotes and endnotes as stories under their reference in the text,
// their numbers derived (`NoteIndex`), their commands, JSON and HTML. The page modules add it to the Word profile with
// the sections; `ember-document-formats` and the controls do not depend on it, so the mail profile pays nothing (5.12).
lazy val emberNote = projectMatrix
  .in(file("ember-note"))
  .withId("ember-note")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberJson,
    emberHtml,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-note",
    moduleName  := "scala-ee-ui-ember-note",
    description := "Footnotes and endnotes for Ember's Word profile."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-json",
        "ember-html",
        "ember-history",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// WL6: fields (docs/WORD-LEVEL-PLAN.md, 5.6): page numbers, page counts, dates, document properties, running titles,
// sequences for captions and cross-references as inline atoms whose text is computed (`FieldValues`), the table of
// contents as a block atom with derived entries, their commands, JSON and HTML. Added to the Word profile by the page
// modules; the mail profile pays nothing for it (5.12).
lazy val emberField = projectMatrix
  .in(file("ember-field"))
  .withId("ember-field")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberList,
    emberNote,
    emberJson,
    emberHtml,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-field",
    moduleName  := "scala-ee-ui-ember-field",
    description := "Fields, the table of contents, captions and cross-references for Ember's Word profile."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-note",
        "ember-json",
        "ember-html",
        "ember-history",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// Add-ins: the modules of an application as parts of a document (ember-addin/README.md): the contract, the registry, one node
// for a block and one in a line of text with the part's name and settings, their commands, the rule that keeps settings
// readable, JSON and HTML. A document with parts loads without their add-in. Headless and without CDI: views come from
// `ember-browser-addin` and `ember-fx-addin`, the registry from beans with `ember-addin-cdi`.
lazy val emberAddin = projectMatrix
  .in(file("ember-addin"))
  .withId("ember-addin")
  .dependsOn(
    emberCore,
    emberRichText,
    emberJson,
    emberHtml,
    emberHistory         % "test->compile",
    emberClipboardCore   % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-addin",
    moduleName  := "scala-ee-ui-ember-addin",
    description := "Add-ins for Ember: parts of an application's modules in a document, with their settings."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-json",
        "ember-html",
        "ember-history",
        "ember-clipboard-core",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// WL10: the mail merge's Finish & Merge (docs/WORD-LEVEL-PLAN.md, 5.13): a main document with the values of its
// recipients, each record on new pages of a section of its own, and recipients from CSV or tab-separated text. Headless;
// the Mailings group of `ember-page-actions` offers it.
lazy val emberMerge = projectMatrix
  .in(file("ember-merge"))
  .withId("ember-merge")
  .dependsOn(
    emberCore,
    emberField,
    emberSection,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-merge",
    moduleName  := "scala-ee-ui-ember-merge",
    description := "The mail merge of Ember's Word profile: merged documents and recipients from CSV."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-field",
        "ember-section",
        "ember-history",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// WL10: autocorrect (docs/WORD-LEVEL-PLAN.md, 5.13): Word's AutoCorrect and AutoFormat As You Type through a command
// interceptor around typing, each correction a step of the history of its own; the options dialog as an editor
// addition. An addition to any profile with formatting, the mail profile's too (5.12).
lazy val emberAutocorrect = projectMatrix
  .in(file("ember-autocorrect"))
  .withId("ember-autocorrect")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberList,
    emberLink,
    emberTable,
    emberDocumentFormats,
    emberActions,
    emberToolbarCore,
    // Where the options go in a ribbon (docs/RIBBON-PLAN.md, 6.3).
    emberRibbonCore,
    emberHistory       % "test->compile",
    emberClipboardCore % "test->compile",
    emberReview        % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-autocorrect",
    moduleName  := "scala-ee-ui-ember-autocorrect",
    description := "Word's AutoCorrect for Ember: corrections as the user types, each a step undo takes back."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-table",
        "ember-document-formats",
        "ember-actions",
        "ember-toolbar-core",
        "ember-ribbon-core",
        "ember-history",
        "ember-clipboard-core",
        "ember-review"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar")) :+ "ember.editor.markdown"
    )
  )

// WL8: the review (docs/WORD-LEVEL-PLAN.md, 5.9): comments as threads in the head with their ranges as a mark,
// tracked changes as marks and properties written through a command interceptor (C-WL17), accept and reject, the
// safety net, their JSON and HTML. An addition to the Word profile; the mail profile pays nothing for it (5.12).
lazy val emberReview = projectMatrix
  .in(file("ember-review"))
  .withId("ember-review")
  .dependsOn(
    emberCore,
    emberDecoration,
    emberRichText,
    emberFormat,
    emberJson,
    emberHtml,
    emberClipboardCore,
    emberDocumentFormats,
    emberHistory % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-review",
    moduleName  := "scala-ee-ui-ember-review",
    description := "Comments and tracked changes for Ember's Word profile."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-history",
        "ember-decoration",
        "ember-clipboard-core",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// WL8: the Review group and the reviewing pane's behaviour (docs/WORD-LEVEL-PLAN.md, 5.9; D-WL202), for the editors of
// both platforms; `ember-browser-review` and `ember-fx-review` draw them.
lazy val emberReviewActions = projectMatrix
  .in(file("ember-review-actions"))
  .withId("ember-review-actions")
  .dependsOn(
    emberCore,
    emberRichText,
    emberReview,
    emberActions,
    emberRibbonCore,
    emberToolbarCore,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile",
    emberClipboardCore   % "test->compile",
    // RB2: the whole Word ribbon is tested where its last fragment comes from.
    emberPageActions % "test->compile",
    emberSearch      % "test->compile",
    emberIcons       % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-review-actions",
    moduleName  := "scala-ee-ui-ember-review-actions",
    description := "The Review group and the reviewing pane of Ember's Word profile, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-review",
        "ember-actions",
        "ember-ribbon-core",
        "ember-toolbar-core",
        "ember-decoration",
        "ember-history",
        "ember-document-formats",
        "ember-clipboard-core",
        "ember-format",
        "ember-page-actions",
        "ember-search",
        "ember-image",
        "ember-icons"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar")) ++
        Seq("ember.editor.standard", "ember.editor.markdown")
    )
  )

// WL5: the page composer (docs/WORD-LEVEL-PLAN.md, 5.7.2 and 5.7.3): the measurer SPI and the pure, incremental
// composer from blocks and sections to pages, columns and parts of blocks. On no view module and no third-party library.
lazy val emberLayout = projectMatrix
  .in(file("ember-layout"))
  .withId("ember-layout")
  .dependsOn(emberCore, emberRichText, emberFormat, emberSection, emberNote, emberField, emberDocumentFormats)
  .settings(
    name        := "scala-ee-ui-ember-layout",
    moduleName  := "scala-ee-ui-ember-layout",
    description := "The page composer of Ember's Word profile: blocks and sections in, pages out, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects =
        Seq(
          "ember-core",
          "ember-rich-text",
          "ember-format",
          "ember-section",
          "ember-note",
          "ember-field",
          "ember-list",
          "ember-document-formats",
          "ember-json",
          "ember-html"
        ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// §6: Image/Media-Referenzen, Atom-Semantik, validierte Quellen und Masse. Haengt allein am
// Kern -- ein Bild ist ein Inline-Atom ohne Kinder und braucht kein Textprofil.
lazy val emberImage = projectMatrix
  .in(file("ember-image"))
  .withId("ember-image")
  .dependsOn(emberCore)
  .settings(
    name        := "scala-ee-ui-ember-image",
    moduleName  := "scala-ee-ui-ember-image",
    description := "Reference-based media with a validated source policy for Ember."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq(
          "ember.editor.richtext",
          "ember.editor.html",
          "ember.editor.markdown",
          "ember.editor.json"
        )
    )
  )

// §6: CodeBlock, Sprache als Metadatum, Code-Editing. Auf dem Rich-Text-Profil, weil ein
// Codeblock aus einem Absatz entsteht und wieder zu einem wird.
lazy val emberCode = projectMatrix
  .in(file("ember-code"))
  .withId("ember-code")
  .dependsOn(emberCore, emberRichText)
  .settings(
    name        := "scala-ee-ui-ember-code",
    moduleName  := "scala-ee-ui-ember-code",
    description := "Code blocks with typed language metadata, independent of highlighting."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// X01: tables with their own selection contract. On the rich-text profile, because a cell holds
// paragraphs; the formats and the browser bindings live in `standard` and `browser-support`, so a
// headless server can edit tables without linking either.
lazy val emberTable = projectMatrix
  .in(file("ember-table"))
  .withId("ember-table")
  .dependsOn(emberCore, emberRichText, emberFormat, emberHistory % "test->compile")
  .settings(
    name        := "scala-ee-ui-ember-table",
    moduleName  := "scala-ee-ui-ember-table",
    description := "Tables with rectangular cell selection, structural commands and normalisation."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects =
        Seq("ember-core", "ember-rich-text", "ember-format", "ember-history"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// WL4: the browser's painters of `ember-decoration` (docs/WORD-LEVEL-PLAN.md, 5.8): inline decorations through the CSS
// Custom Highlight API, node decorations through a scoped stylesheet. On `ui` because it finds a run's text nodes, and on
// nothing above it.
lazy val emberBrowserDecoration = projectMatrix
  .in(file("ember-browser-decoration"))
  .withId("ember-browser-decoration")
  .dependsOn(emberCore, emberDecoration, emberUi)
  .settings(
    name        := "scala-ee-ui-ember-browser-decoration",
    moduleName  := "scala-ee-ui-ember-browser-decoration",
    description := "Paints Ember decorations in the browser: the CSS Custom Highlight API and scoped stylesheets."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq("ember-core", "ember-decoration", "ember-ui"),
      forbiddenImports = forbiddenUpwardImports.filterNot(_ == "ember.editor.ui") ++
        Seq(
          "ember.editor.html",
          "ember.editor.markdown",
          "ember.editor.json",
          "ember.editor.standard"
        ),
      allowedModules = uiModules
    )
  )

// X02: syntax highlighting as a view extension. The lexers and the scheduler are plain Scala and
// run anywhere; `CodeDecorations` paints the result with the CSS Custom Highlight API and never
// writes the document DOM. It sits on `ui` because it has to find a run's text node, and on
// nothing above it -- the browser controller, forms and the toolbar do not know it exists.
lazy val emberCodeHighlighting = projectMatrix
  .in(file("ember-code-highlighting"))
  .withId("ember-code-highlighting")
  .dependsOn(emberCore, emberCode, emberUi, emberDecoration, emberBrowserDecoration)
  .settings(
    name        := "scala-ee-ui-ember-code-highlighting",
    moduleName  := "scala-ee-ui-ember-code-highlighting",
    description := "Syntax highlighting for Ember code blocks as derived view decorations."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects =
        Seq("ember-core", "ember-code", "ember-ui", "ember-decoration", "ember-browser-decoration"),
      forbiddenImports = forbiddenUpwardImports.filterNot(_ == "ember.editor.ui") ++
        Seq(
          "ember.editor.html",
          "ember.editor.markdown",
          "ember.editor.json",
          "ember.editor.standard"
        ),
      allowedModules = uiModules
    )
  )

// §6: LinkNode, Link-Commands und Link-URL-Policy. Wie `list` auf dem Rich-Text-Profil, weil
// ein Link Inline-Inhalte enthaelt (§8.2) -- Textlaeufe, spaeter auch Inline-Atome.
lazy val emberLink = projectMatrix
  .in(file("ember-link"))
  .withId("ember-link")
  .dependsOn(emberCore, emberRichText)
  .settings(
    name        := "scala-ee-ui-ember-link",
    moduleName  := "scala-ee-ui-ember-link",
    description := "Typed inline links with a validated URL policy for the Ember editor."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// §6: Scala-Syntaxparser, Writer, SourceMap und typisierte AST-Adapter-SPI. Haengt allein am
// Kern, und das ist die Aussage: der Parser baut einen Syntaxbaum, kein Dokument. Welcher
// NodeType aus einem Heading wird, entscheidet `standard` (§18.1) -- deshalb kennt dieses
// Modul weder `rich-text` noch `list`, `link`, `code` oder `image`.
//
// Enthaelt eine Portierung von commonmark.js (BSD-2-Clause, Copyright (c) 2014 John
// MacFarlane); der Lizenztext steht in `ember-markdown/NOTICE`.
lazy val emberMarkdown = projectMatrix
  .in(file("ember-markdown"))
  .withId("ember-markdown")
  .dependsOn(emberCore)
  .settings(
    name        := "scala-ee-ui-ember-markdown",
    moduleName  := "scala-ee-ui-ember-markdown",
    description := "CommonMark block parser, syntax AST and source map for the Ember editor."
  )
  .settings(testSettings)
  .settings(publishSettings)
  // The BSD-2-Clause licence of commonmark.js requires its notice in binary redistributions,
  // so it ships at the root of the published jars and not only in the repository.
  //
  // As a package mapping, not as a resource: sbt 2 leaves a resource that lies outside the
  // resource directories out of `packageBin`, and `mappings` takes virtual file references
  // (the same route the scalajs-ui build notes for its README). From the module directory, which
  // a matrix row's `baseDirectory` is not (see FX0 above).
  .settings(
    Compile / packageBin / mappings += {
      val notice = projectMatrixBaseDirectory.value / "NOTICE"
      fileConverter.value.toVirtualFile(notice.toPath) -> "NOTICE"
    },
    Compile / packageSrc / mappings += {
      val notice = projectMatrixBaseDirectory.value / "NOTICE"
      fileConverter.value.toVirtualFile(notice.toPath) -> "NOTICE"
    }
  )
  // Die Konformitaetsfixtures werden zu Scala-Quelltext erzeugt, statt zur Laufzeit gelesen:
  // ein Scala.js-Test hat kein Dateisystem und keinen Classpath (siehe `SpecFixtures`).
  // FX0: the same generator for both rows; each row writes into its own `sourceManaged`.
  .settings(
    Test / sourceGenerators += Def.task {
      MarkdownSpecFixtures.generate(
        specFile = (Test / resourceDirectory).value / "markdown" / "spec-0.31.2.txt",
        target = (Test / sourceManaged).value,
        log = streams.value.log
      )
    }.taskValue
  )
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq(
          "ember.editor.richtext",
          "ember.editor.list",
          "ember.editor.link",
          "ember.editor.code",
          "ember.editor.image",
          "ember.editor.html",
          "ember.editor.json"
        )
    )
  )

// §6: Input, SelectionPort, Composition, Mutationen, Fokus und Hydration-Aktivierung.
// P20 baut davon die Hydration; Eingabe und Selection sind P21 bis P23.
//
// §6 haelt ausdruecklich fest, dass es keine Rueckkante `browser → forms` gibt: das
// Formularmodul konsumiert die Hydration, nicht umgekehrt. Deshalb kennt dieses Modul weder
// `ember.editor.forms` noch `ember.editor.ui`, und der Lint haelt beides nach.
//
// FX2: since 2.1 the parts that need no browser are in `input`, in the same package; this module
// keeps what touches the DOM, the browser scope or the view, and the types whose subject is the
// DOM (the `inputType` table, selection reads and writes, mutations, hydration and repair).
lazy val emberBrowser = projectMatrix
  .in(file("ember-browser"))
  .withId("ember-browser")
  .dependsOn(emberCore, emberRichText, emberHtml, emberInput, emberUi)
  .settings(
    name        := "scala-ee-ui-ember-browser",
    moduleName  := "scala-ee-ui-ember-browser",
    description := "Hydration activation, input and selection for the Ember editor."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-html",
        "ember-input",
        "ember-ui"
      ),
      // Der Browser ist hier der Sinn der Sache, die Projektion ebenfalls. Verboten bleiben
      // `forms` und `ui` -- die liegen darueber (§6).
      forbiddenImports = forbiddenUpwardImports
        .filterNot(name =>
          Set("ember.editor.ui", "ember.editor.browser", "ember.editor.input")(name)
        ),
      allowedModules = uiModules
    )
  )

// §6: Die konkrete Verdrahtung der Features an die Browsereingabe. P22.
//
// Getrennt von `browser`, weil `browser` die Features nicht kennen darf (§7): eine
// Eingabeabsicht ist Browservokabular, welches Command daraus wird, weiss erst dieses Modul.
// Damit bleibt `browser` in einem Profil ohne Listen genauso brauchbar -- es gibt dann einfach
// keine Bindung fuer `insertUnorderedList`, und das Ereignis bleibt nativ.
lazy val emberBrowserSupport = projectMatrix
  .in(file("ember-browser-support"))
  .withId("ember-browser-support")
  .dependsOn(
    emberCore,
    emberRichText,
    emberList,
    emberLink,
    emberCode,
    emberTable,
    emberHistory,
    emberInputSupport,
    emberUi,
    emberBrowser,
    emberDecoration,
    emberBrowserDecoration
  )
  .settings(
    name        := "scala-ee-ui-ember-browser-support",
    moduleName  := "scala-ee-ui-ember-browser-support",
    description := "Concrete input and keyboard bindings for the Ember editor features."
  )
  .settings(testSettings)
  .settings(publishSettings)
  // Wie bei `standard`: dieses Modul liegt *ueber* `browser` und ist genau der Ort, an dem
  // Browserabsichten auf Feature-Commands treffen. `forms` und `ui` bleiben verboten.
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-table",
        "ember-history",
        "ember-input-support",
        "ember-ui",
        "ember-browser",
        "ember-decoration",
        "ember-browser-decoration"
      ),
      forbiddenImports = forbiddenUpwardImports
        .filterNot(name =>
          Set("ember.editor.ui", "ember.editor.browser", "ember.editor.input")(name)
        ),
      allowedModules = uiModules
    )
  )

// §6: Clipboard consumes browser ownership and injected format adapters.
// Standard profiles are exercised through test-only dependencies below.
lazy val emberClipboard = projectMatrix
  .in(file("ember-clipboard"))
  .withId("ember-clipboard")
  .dependsOn(emberCore, emberRichText, emberJson, emberHtml, emberClipboardCore, emberBrowser)
  .settings(
    name       := "scala-ee-ui-ember-clipboard",
    moduleName := "scala-ee-ui-ember-clipboard",
    description := "Validated document fragments, clipboard event adapters and structured drag/drop."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-json",
        "ember-html",
        "ember-clipboard-core",
        "ember-browser"
      ),
      forbiddenImports =
        Seq("ember.editor.forms", "ember.editor.standard", "ember.editor.toolbar"),
      allowedModules = uiModules
    )
  )

// §6: Markdown-/JSON-Feld, Textarea-Fallback, Submit/Reset, Media-Service-Port und
// Multipart-Vertrag. P19b baut davon den Feldteil; der Media-Service ist P26.
lazy val emberForms = projectMatrix
  .in(file("ember-forms"))
  .withId("ember-forms")
  .dependsOn(
    emberCore,
    emberMarkdown,
    emberJson,
    emberHtml,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberUi % "compile->compile;test->test",
    emberBrowser,
    emberImage,
    emberClipboard,
    // FX5: the DOM-free half; its test fixtures (the test profile and rules) serve the view's suite too.
    emberFormsCore % "compile->compile;test->test",
    emberHistory   % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-forms",
    moduleName  := "scala-ee-ui-ember-forms",
    description := "Form fields, source drafts and the no-JavaScript fallback for Ember."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-ui",
        "ember-browser",
        "ember-image",
        "ember-clipboard",
        "ember-history",
        "ember-forms-core"
      ),
      // `ui` und `browser` fehlen hier mit Absicht: ein Formularfeld traegt eine Vorschau
      // (eine DocumentView) und aktiviert sie per Hydration (P20). `ui` bleibt verboten.
      forbiddenImports = forbiddenUpwardImports
        .filterNot(name => name == "ember.editor.ui" || name == "ember.editor.browser"),
      allowedModules = uiModules
    )
  )

// §6: Wire-ADT, Node-Codecs, Schema-/Dokumentversionen, Validierung. Haengt nur am Kern --
// Persistenz ist keine Frage des Renderers, und ein Server, der Dokumente speichert, soll
// weder UI noch HTML mitlinken muessen.
//
// FX0: the one module with platform code. `JsonText` reads text through
// `JsonTextPlatform`: `js.JSON.parse` on Scala.js (src/main/scala-js), a strict parser of its own
// with the same results on the JVM (src/main/scala-jvm).
lazy val emberJson = projectMatrix
  .in(file("ember-json"))
  .withId("ember-json")
  .dependsOn(emberCore)
  .settings(
    name        := "scala-ee-ui-ember-json",
    moduleName  := "scala-ee-ui-ember-json",
    description := "Versioned JSON wire format, node codecs and schema migration for Ember."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.richtext", "ember.editor.html", "ember.editor.markdown")
    )
  )

// §6: Undo/Redo, Gruppierung, Limits, History-Commands. Haengt nur am Kern -- §14 fuehrt das
// Modul als "headless und optional", und eine Anwendung ohne Undo linkt es nicht mit.
lazy val emberHistory = projectMatrix
  .in(file("ember-history"))
  .withId("ember-history")
  .dependsOn(emberCore)
  .settings(
    name        := "scala-ee-ui-ember-history",
    moduleName  := "scala-ee-ui-ember-history",
    description := "Deterministic undo and redo with explicit grouping rules for Ember."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// WL4: decorations (docs/WORD-LEVEL-PLAN.md, 5.8): `DecorationSet`, mapped through every commit, the sources, the
// layer that holds them per session, the block-analysis scheduler, and spelling as a source over the `SpellChecker` SPI.
// Headless and cross-built on the kernel alone; the painters live in `ember-browser-decoration` and `ember-fx-decoration`.
lazy val emberDecoration = projectMatrix
  .in(file("ember-decoration"))
  .withId("ember-decoration")
  .dependsOn(emberCore, emberRichText % "test->compile", emberHistory % "test->compile")
  .settings(
    name        := "scala-ee-ui-ember-decoration",
    moduleName  := "scala-ee-ui-ember-decoration",
    description := "Decorations for the Ember editor: sets mapped through commits, sources, a block scheduler, spelling."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text", "ember-history"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// WL4: find and replace over every story (docs/WORD-LEVEL-PLAN.md, 5.8): queries with Word's options, matches that
// follow the document, next and previous, replace and replace all through the rich-text commands, the matches as
// decorations. No platform and no UI: the dialogs are the editors'.
lazy val emberSearch = projectMatrix
  .in(file("ember-search"))
  .withId("ember-search")
  .dependsOn(emberCore, emberRichText, emberDecoration, emberHistory % "test->compile")
  .settings(
    name        := "scala-ee-ui-ember-search",
    moduleName  := "scala-ee-ui-ember-search",
    description := "Find and replace for the Ember editor, over every story, with its matches as decorations."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text", "ember-decoration", "ember-history"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// FX3: the keyed projection's algorithm -- which views to build, move, splice, reorder, update,
// replace and forget after a commit, in which order -- over a platform backend. `ui`'s
// `DocumentProjection` is its browser backend, `fx`'s `FxDocumentView` its JavaFX one. It knows only
// the core: no UI runtime, no format, no node type.
lazy val emberView = projectMatrix
  .in(file("ember-view"))
  .withId("ember-view")
  .dependsOn(emberCore, emberRichText % "test->compile")
  .settings(
    name        := "scala-ee-ui-ember-view",
    moduleName  := "scala-ee-ui-ember-view",
    description := "Ember's keyed document projection over a platform backend, without a UI runtime."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// Zunaechst nur die Semantik-SPI. Parser und Importregeln folgen mit P24; §19.1 haelt fest,
// dass `HtmlFragment` dabei keine eigene Update-/Diff-Laufzeit bekommt -- es ist eine
// Beschreibung, kein View-Baum.
lazy val emberHtml = projectMatrix
  .in(file("ember-html"))
  .withId("ember-html")
  .dependsOn(emberCore)
  .settings(
    name        := "scala-ee-ui-ember-html",
    moduleName  := "scala-ee-ui-ember-html",
    description := "Semantic HTML contract and fragment representation for the Ember editor."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports
    )
  )

// FX2: the half of `browser` that needs no browser -- input intents and their bindings, the
// composition protocol with its protected regions and the deferred-intent queue, the operation
// log, and the focus, Tab and editability rules of §22 -- on both platforms, so that a second
// surface (JavaFX) shares them. Package `ember.editor.input` from 3.0 (C-WL15, Q-WL12; in 2.1
// `ember.editor.browser`, Q-FX4), so that nothing on the JVM imports a package named after the
// browser (F-FX4-1). It knows only the core; its tests borrow the rich-text profile for a document
// to compose in.
lazy val emberInput = projectMatrix
  .in(file("ember-input"))
  .withId("ember-input")
  // Rich text for `Flow`: a composition protects a block of its own story (C-WL16).
  .dependsOn(emberCore, emberRichText)
  .settings(
    name        := "scala-ee-ui-ember-input",
    moduleName  := "scala-ee-ui-ember-input",
    description := "Input intents, bindings, composition and editor rules for Ember, without a browser."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-rich-text"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// FX0: the format half of `standard` -- the HTML import rules, the JSON codecs and the Markdown
// rules of the built-in node types, and the mark-to-tag table -- on both platforms. Same package,
// `ember.editor.standard`: `standard` depends on it, so a Scala.js application sees the same
// names in the same place as in 2.0. No view, no UI runtime: the lint bans `ember.editor.ui` and
// Scala EE UI here, which is the line between the two modules.
//
// FX2a: also the semantic HTML of the standard nodes (`*Semantics`) and the table formats
// (`TableFormats`); the `*Support` objects of `standard` forward to them and add the views. It
// depends on `table` for that, as `standard` always did; no bundle includes tables, and the
// Scala.js linker keeps their code out unless an application reaches `TableFormats`.
lazy val emberStandardFormats = projectMatrix
  .in(file("ember-standard-formats"))
  .withId("ember-standard-formats")
  .dependsOn(
    emberCore,
    emberRichText,
    emberList,
    emberLink,
    emberCode,
    emberImage,
    emberTable,
    emberMarkdown,
    emberJson,
    emberHtml,
    // The tests of stories and the head (docs/WORD-LEVEL-PLAN.md, WL1) drive sessions with undo.
    emberHistory % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-standard-formats",
    moduleName  := "scala-ee-ui-ember-standard-formats",
    description := "HTML import, JSON codecs and Markdown rules of Ember's standard node types."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-history"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports
    )
  )

// docs/WORD-LEVEL-PLAN.md, section 7: the Word profile, its headless half, as
// `ember-standard-formats` is the standard profile's. The JSON of `ember-format`'s marks,
// properties and styles, the HTML of formatted text with its presentation (`shapeIn`), the import
// of `style` and of Word's dialect, and the profile's set of extensions. Same package for its
// views: `ember-document` and `ember-fx-document` add them in `ember.editor.document`.
lazy val emberDocumentFormats = projectMatrix
  .in(file("ember-document-formats"))
  .withId("ember-document-formats")
  .dependsOn(
    emberFormat,
    emberStandardFormats,
    emberDecoration,
    emberHistory % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-document-formats",
    moduleName  := "scala-ee-ui-ember-document-formats",
    description := "JSON, HTML, the HTML import and spelling of Ember's Word profile."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-history",
        "ember-decoration"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports
    )
  )

// WL7, stages DX1 to DX3 (docs/WORD-LEVEL-PLAN.md, 5.10 and appendix B): DOCX as an exchange format of the Word
// profile. An own ZIP container and an own strict XML reader and writer, the Open Packaging Conventions, the mapping
// of WordprocessingML to Ember and back, preservation of what the mapping does not understand and the loss report.
// DX3 maps sections, headers and footers, notes and fields onto the nodes of `ember-section`, `-note` and `-field`.
// Headless and cross-built; no view module and no third-party library (section 7).
lazy val emberDocx = projectMatrix
  .in(file("ember-docx"))
  .withId("ember-docx")
  .dependsOn(
    emberDocumentFormats,
    emberSection,
    emberNote,
    emberField,
    emberReview,
    emberAddin,
    emberSdt,
    emberHistory % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-docx",
    moduleName  := "scala-ee-ui-ember-docx",
    description := "DOCX import and export of Ember's Word profile: container, XML, mapping, preservation."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-history",
        "ember-decoration",
        "ember-document-formats",
        "ember-section",
        "ember-note",
        "ember-field",
        "ember-review",
        "ember-addin",
        "ember-sdt"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports
    )
  )

// WL10: ODT (docs/WORD-LEVEL-PLAN.md, 5.13): OpenDocument text of the Word profile, import and export, on the ZIP and
// XML layer of `ember-docx` (D-WL248).
lazy val emberOdt = projectMatrix
  .in(file("ember-odt"))
  .withId("ember-odt")
  .dependsOn(
    emberDocx,
    emberHistory % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-odt",
    moduleName  := "scala-ee-ui-ember-odt",
    description := "ODT import and export of Ember's Word profile: OpenDocument text for LibreOffice and others."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-history",
        "ember-decoration",
        "ember-document-formats",
        "ember-section",
        "ember-note",
        "ember-field",
        "ember-review",
        "ember-docx",
        "ember-addin",
        "ember-sdt"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports
    )
  )

// WL10: the template gallery (docs/WORD-LEVEL-PLAN.md, 5.13): templates as documents, a new document from one, a
// document given a template's styles, Ember's own templates, and the Templates group as an editor addition (D-WL257).
lazy val emberTemplates = projectMatrix
  .in(file("ember-templates"))
  .withId("ember-templates")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberList,
    emberTable,
    emberActions,
    emberToolbarCore,
    // Where the group goes in a ribbon (docs/RIBBON-PLAN.md, 6.3).
    emberRibbonCore,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile",
    emberOdt             % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-templates",
    moduleName  := "scala-ee-ui-ember-templates",
    description := "The template gallery of Ember's Word profile: new documents from templates, their styles."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-history",
        "ember-decoration",
        "ember-document-formats",
        "ember-section",
        "ember-note",
        "ember-field",
        "ember-review",
        "ember-docx",
        "ember-addin",
        "ember-sdt",
        "ember-odt",
        "ember-actions",
        "ember-toolbar-core",
        "ember-ribbon-core"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar")) :+ "ember.editor.markdown"
    )
  )

// FX4 of docs/JAVAFX-PLAN.md: the platform-neutral half of `ember-browser-support`, as `ember-standard-formats` is of
// `ember-standard`. The binding tables of every feature over `ember-input`'s intents and key chords, and the caret
// motion by visual line (XT-WL3 and XT-WL6 of the word-processor plan), for the browser and JavaFX alike.
lazy val emberInputSupport = projectMatrix
  .in(file("ember-input-support"))
  .withId("ember-input-support")
  .dependsOn(emberCore, emberInput, emberRichText, emberList, emberLink, emberCode, emberTable, emberHistory)
  .settings(
    name        := "scala-ee-ui-ember-input-support",
    moduleName  := "scala-ee-ui-ember-input-support",
    description := "Input and keyboard bindings of the Ember editor features, and caret motion, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-input",
        "ember-rich-text",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-table",
        "ember-history"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(_ == "ember.editor.input") ++
        Seq("ember.editor.html", "ember.editor.markdown", "ember.editor.json")
    )
  )

// FX4: the platform-neutral half of `ember-clipboard` -- fragments, their formats, paste and move -- in the same
// package, so that code using `scala-ee-ui-ember-clipboard` compiles unchanged. The DOM adapters stay there.
lazy val emberClipboardCore = projectMatrix
  .in(file("ember-clipboard-core"))
  .withId("ember-clipboard-core")
  .dependsOn(emberCore, emberRichText, emberJson, emberHtml)
  .settings(
    name        := "scala-ee-ui-ember-clipboard-core",
    moduleName  := "scala-ee-ui-ember-clipboard-core",
    description := "Validated document fragments, their clipboard formats, paste and move, without a browser."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-json",
        "ember-html"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports ++
        Seq("ember.editor.standard", "ember.editor.markdown")
    )
  )

// FX5: the platform-neutral half of `ember-forms` -- the field codecs, the encoded field value, source drafts, submit
// and intent policies, and the media coordinator -- in the same package, so that code using `scala-ee-ui-ember-forms`
// compiles unchanged. The DOM parts (the field's view, the browser's file picker and previews) stay there.
lazy val emberFormsCore = projectMatrix
  .in(file("ember-forms-core"))
  .withId("ember-forms-core")
  .dependsOn(emberCore, emberMarkdown, emberJson, emberImage, emberClipboardCore, emberHistory % "test->compile")
  .settings(
    name        := "scala-ee-ui-ember-forms-core",
    moduleName  := "scala-ee-ui-ember-forms-core",
    description := "Form field codecs, source drafts and the media coordinator of Ember, without a browser."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-markdown",
        "ember-json",
        "ember-image",
        "ember-clipboard-core",
        "ember-history"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports.filterNot(_ == "ember.editor.forms")
    )
  )

// FX5, XT-WL4 of the word-processor plan: the platform-neutral half of `ember-toolbar` -- the toolbar model
// (`ToolbarAction`, `ToolbarGroup`, `CommandState`, `ToolbarState`, `ToolbarFailure`) and the dialogs' document
// operations (`EditorDialogService`, `DialogTarget`) -- in the same package, so that the browser's toolbar and the
// JavaFX one share one model. The DOM components stay in `ember-toolbar`.
lazy val emberToolbarCore = projectMatrix
  .in(file("ember-toolbar-core"))
  .withId("ember-toolbar-core")
  .dependsOn(emberCore, emberRichText, emberLink, emberImage, emberClipboardCore, emberHistory % "test->compile")
  .settings(
    name        := "scala-ee-ui-ember-toolbar-core",
    moduleName  := "scala-ee-ui-ember-toolbar-core",
    description := "The command toolbar's model and the editor dialogs' document operations, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-link",
        "ember-image",
        "ember-clipboard-core",
        "ember-history"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports.filterNot(_ == "ember.editor.toolbar") ++
        Seq("ember.editor.standard", "ember.editor.markdown", "ember.editor.html")
    )
  )

// RB1 of docs/RIBBON-PLAN.md: the ribbon without a screen: its definition over the toolbar model's items, by id, and
// every decision two renderers must share: the merge of what modules contribute, which layout a width gets, where an
// arrow key goes, key tips, contexts, where a popup stands, what is remembered. It knows no platform and no document.
lazy val emberRibbonCore = projectMatrix
  .in(file("ember-ribbon-core"))
  .withId("ember-ribbon-core")
  .dependsOn(emberCore, emberToolbarCore)
  .settings(
    name        := "scala-ee-ui-ember-ribbon-core",
    moduleName  := "scala-ee-ui-ember-ribbon-core",
    description := "The ribbon's definition, scaling, keyboard model and key tips, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-core", "ember-toolbar-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports.filterNot(_ == "ember.editor.toolbar") ++
        Seq("ember.editor.standard", "ember.editor.markdown", "ember.editor.html", "ember.editor.actions")
    )
  )

// RB1: the icons that ship, a subset of Material Symbols as path data (docs/RIBBON-PLAN.md, 5.7; Q-RB1). A module of its
// own: an application that names no `EmberIcons` links none of it. The Scala source is generated from the pinned
// `icons.json` by `generate.mjs` and checked in; nothing is fetched. The Apache licence wants its notice and its text
// in what is distributed: package mappings, as for the Markdown NOTICE above.
lazy val emberIcons = projectMatrix
  .in(file("ember-icons"))
  .withId("ember-icons")
  .dependsOn(emberToolbarCore)
  .settings(
    name        := "scala-ee-ui-ember-icons",
    moduleName  := "scala-ee-ui-ember-icons",
    description := "The icons of Ember's ribbon: a subset of Material Symbols as path data, on any platform.",
    licenses += "Apache-2.0" -> uri("https://www.apache.org/licenses/LICENSE-2.0")
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(
    Compile / packageBin / mappings ++= {
      val module = projectMatrixBaseDirectory.value
      Seq("NOTICE", "LICENSE-Apache-2.0.txt").map(name => fileConverter.value.toVirtualFile((module / name).toPath) -> name)
    },
    Compile / packageSrc / mappings ++= {
      val module = projectMatrixBaseDirectory.value
      Seq("NOTICE", "LICENSE-Apache-2.0.txt").map(name => fileConverter.value.toVirtualFile((module / name).toPath) -> name)
    }
  )
  .pipe(
    crossRows(
      allowedProjects = Seq("ember-toolbar-core"),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports.filterNot(_ == "ember.editor.toolbar") ++
        Seq("ember.editor.actions", "ember.editor.ribbon")
    )
  )

// WL2: the Word profile's action model (docs/WORD-LEVEL-PLAN.md, 5.12): its toolbar groups over `ember-toolbar-core`'s
// items, the font and paragraph dialogs' settings, read from the selection's resolved formatting and set through
// `ember-format`'s commands. Headless and cross-built: the browser's toolbar and JavaFX's draw the same actions.
lazy val emberActions = projectMatrix
  .in(file("ember-actions"))
  .withId("ember-actions")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberHistory,
    emberToolbarCore,
    // RB2: the ribbon's definition and its items (docs/RIBBON-PLAN.md, 5.4 and 5.6).
    emberRibbonCore,
    emberInput,
    emberList,
    emberTable,
    emberLink,
    emberImage,
    emberClipboardCore,
    emberDecoration,
    emberSearch,
    emberInputSupport % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-actions",
    moduleName  := "scala-ee-ui-ember-actions",
    description := "The action model of Ember's Word profile: toolbar groups and dialog settings, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-history",
        "ember-toolbar-core",
        "ember-ribbon-core",
        "ember-input",
        "ember-table",
        "ember-list",
        "ember-link",
        "ember-image",
        "ember-clipboard-core",
        "ember-decoration",
        "ember-search",
        "ember-input-support"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar", "ember.editor.input")) ++
        Seq("ember.editor.standard", "ember.editor.markdown", "ember.editor.html")
    )
  )

// WL5: the Layout group of the Word profile (docs/WORD-LEVEL-PLAN.md, 5.12): margins, orientation, size, columns,
// breaks and the Page Setup dialog over `ember-section`, in `ember-actions`' model, for both platforms. An
// application hands it to a document editor that shows pages (`ToolbarAddition`, D-WL112); the controls do not
// depend on it, so that the mail profile pays nothing for sections.
// WL6 adds the Header & Footer groups and the References group over `ember-note` and `ember-field`.
lazy val emberPageActions = projectMatrix
  .in(file("ember-page-actions"))
  .withId("ember-page-actions")
  .dependsOn(
    emberCore,
    emberRichText,
    emberSection,
    emberNote,
    emberField,
    emberMerge,
    emberImage,
    emberActions,
    emberRibbonCore,
    emberToolbarCore,
    emberHistory         % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-page-actions",
    moduleName  := "scala-ee-ui-ember-page-actions",
    description :=
      "The Layout, Header & Footer, References and Mailings groups of Ember's Word profile, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-section",
        "ember-note",
        "ember-field",
        "ember-merge",
        "ember-image",
        "ember-actions",
        "ember-ribbon-core",
        "ember-toolbar-core",
        "ember-history",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar")) ++
        Seq("ember.editor.standard", "ember.editor.markdown", "ember.editor.html")
    )
  )

// WL11: direct manipulation in the Word profile (docs/WORD-LEVEL-PLAN.md, appendix X): the handles of a selected
// picture and of a table, their geometry, the gestures as edits of the model, the keys that do each gesture, and the
// commands a ribbon or a context menu offers for them. Headless; `ember-browser-handles` and `ember-fx-handles` draw
// the handles and turn the pointer into these edits. Only the Word editors name it, so that the mail profile pays
// nothing for it.
lazy val emberHandles = projectMatrix
  .in(file("ember-handles"))
  .withId("ember-handles")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberImage,
    emberSection,
    emberTable,
    emberLayout,
    emberDocumentFormats,
    emberClipboardCore,
    emberInput,
    emberActions,
    emberToolbarCore,
    emberHistory % "test->compile",
    emberReview  % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-handles",
    moduleName  := "scala-ee-ui-ember-handles",
    description :=
      "The handles of pictures and tables in Ember's Word profile: geometry, gestures as edits, keys, commands."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-image",
        "ember-section",
        "ember-table",
        "ember-layout",
        "ember-document-formats",
        "ember-clipboard-core",
        "ember-input",
        "ember-actions",
        "ember-toolbar-core",
        "ember-history",
        "ember-review"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar", "ember.editor.input")) ++
        Seq("ember.editor.standard", "ember.editor.markdown", "ember.editor.html")
    )
  )

// FX5: the platform-neutral half of `ember-control`: the persisted Markdown dialect (`UiMarkdownCodec`, the image
// grammar with `{width=N}`, the media URL policy), the control's message keys, its command groups and the content of
// its link and image dialogs, in the same package. The browser's control and the JavaFX one (`ember-fx-control`)
// read and write the same Markdown, offer the same commands and share one catalogue of messages. It knows Scala EE
// UI's core (i18n, components), nothing of a platform.
lazy val emberControlCore = projectMatrix
  .in(file("ember-control-core"))
  .withId("ember-control-core")
  .dependsOn(
    emberCore,
    emberRichText,
    emberList,
    emberLink,
    emberImage,
    emberCode,
    emberTable,
    emberHistory,
    emberMarkdown,
    emberFormsCore,
    emberToolbarCore,
    emberStandardFormats
  )
  .settings(
    name        := "scala-ee-ui-ember-control-core",
    moduleName  := "scala-ee-ui-ember-control-core",
    description := "The Markdown dialect and the messages of Ember's form control, on any platform.",
    libraryDependencies += "com.anjunar" %% "scala-ee-ui-core" % scalaEeUiV
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-list",
        "ember-link",
        "ember-image",
        "ember-code",
        "ember-table",
        "ember-history",
        "ember-markdown",
        "ember-forms-core",
        "ember-toolbar-core",
        "ember-standard-formats"
      ),
      // Scala EE UI's core alone: i18n, components and Property. No platform of it, and nothing above Ember's forms.
      forbiddenImports = Seq(
        "org.scalajs.dom",
        "com.anjunar.scalaee.ui.browser",
        "com.anjunar.scalaee.ui.html",
        "com.anjunar.scalaee.ui.ssr",
        "com.anjunar.scalaee.ui.javafx",
        "com.anjunar.scalaee.ui.forms",
        "com.anjunar.scalaee.ui.viewport",
        "ember.editor.ui",
        "ember.editor.browser",
        "ember.editor.input",
        "ember.editor.html"
      ),
      allowedModules = Seq("scala-ee-ui-core_")
    )
  )

// Ember's words in the languages beside English: the labels of the document editor, its ribbon and its additions, and
// the messages of the Markdown control. A module of its own, so that a browser bundle has the languages it asks for.
lazy val emberLanguages = projectMatrix
  .in(file("ember-languages"))
  .withId("ember-languages")
  .dependsOn(
    emberActions,
    emberControlCore,
    emberHandles       % "test->compile",
    emberPageActions   % "test->compile",
    emberReviewActions % "test->compile",
    emberAutocorrect   % "test->compile",
    emberTemplates     % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-languages",
    moduleName  := "scala-ee-ui-ember-languages",
    description := "Ember's labels and messages in fifteen languages beside English, on any platform.",
    libraryDependencies += "com.anjunar" %% "scala-ee-ui-core" % scalaEeUiV
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-image",
        "ember-code",
        "ember-table",
        "ember-history",
        "ember-input",
        "ember-html",
        "ember-json",
        "ember-markdown",
        "ember-decoration",
        "ember-search",
        "ember-clipboard-core",
        "ember-forms-core",
        "ember-toolbar-core",
        "ember-ribbon-core",
        "ember-standard-formats",
        "ember-document-formats",
        "ember-section",
        "ember-note",
        "ember-field",
        "ember-merge",
        "ember-layout",
        "ember-review",
        "ember-actions",
        "ember-control-core",
        "ember-handles",
        "ember-page-actions",
        "ember-review-actions",
        "ember-autocorrect",
        "ember-templates"
      ),
      // Words alone: no platform, and no module whose words they are but for their keys' sake in the tests.
      forbiddenImports = Seq(
        "org.scalajs.dom",
        "com.anjunar.scalaee.ui.browser",
        "com.anjunar.scalaee.ui.html",
        "com.anjunar.scalaee.ui.ssr",
        "com.anjunar.scalaee.ui.javafx",
        "com.anjunar.scalaee.ui.forms",
        "com.anjunar.scalaee.ui.viewport",
        "ember.editor.ui",
        "ember.editor.browser",
        "ember.editor.input",
        "ember.editor.html"
      ),
      allowedModules = Seq("scala-ee-ui-core_")
    )
  )

// The Scala.js rows of the cross modules, for the browser-only modules below.
lazy val emberCoreJS            = emberCore.js(scalaV)
lazy val emberRichTextJS        = emberRichText.js(scalaV)
lazy val emberListJS            = emberList.js(scalaV)
lazy val emberFormatJS          = emberFormat.js(scalaV)
lazy val emberLinkJS            = emberLink.js(scalaV)
lazy val emberImageJS           = emberImage.js(scalaV)
lazy val emberCodeJS            = emberCode.js(scalaV)
lazy val emberTableJS           = emberTable.js(scalaV)
lazy val emberHistoryJS         = emberHistory.js(scalaV)
lazy val emberDecorationJS      = emberDecoration.js(scalaV)
lazy val emberSearchJS          = emberSearch.js(scalaV)
lazy val emberSectionJS         = emberSection.js(scalaV)
lazy val emberNoteJS            = emberNote.js(scalaV)
lazy val emberFieldJS           = emberField.js(scalaV)
lazy val emberAddinJS           = emberAddin.js(scalaV)
lazy val emberSdtJS             = emberSdt.js(scalaV)
lazy val emberWebJS             = emberWeb.js(scalaV)
lazy val emberWebActionsJS      = emberWebActions.js(scalaV)
lazy val emberMergeJS           = emberMerge.js(scalaV)
lazy val emberAutocorrectJS     = emberAutocorrect.js(scalaV)
lazy val emberReviewJS          = emberReview.js(scalaV)
lazy val emberReviewActionsJS   = emberReviewActions.js(scalaV)
lazy val emberLayoutJS          = emberLayout.js(scalaV)
lazy val emberViewJS            = emberView.js(scalaV)
lazy val emberHtmlJS            = emberHtml.js(scalaV)
lazy val emberMarkdownJS        = emberMarkdown.js(scalaV)
lazy val emberJsonJS            = emberJson.js(scalaV)
lazy val emberInputJS           = emberInput.js(scalaV)
lazy val emberStandardFormatsJS = emberStandardFormats.js(scalaV)
lazy val emberDocumentFormatsJS = emberDocumentFormats.js(scalaV)
lazy val emberDocxJS            = emberDocx.js(scalaV)
lazy val emberOdtJS             = emberOdt.js(scalaV)
lazy val emberTemplatesJS       = emberTemplates.js(scalaV)
lazy val emberInputSupportJS    = emberInputSupport.js(scalaV)
lazy val emberClipboardCoreJS   = emberClipboardCore.js(scalaV)
lazy val emberFormsCoreJS       = emberFormsCore.js(scalaV)
lazy val emberToolbarCoreJS     = emberToolbarCore.js(scalaV)
lazy val emberRibbonCoreJS      = emberRibbonCore.js(scalaV)
lazy val emberIconsJS           = emberIcons.js(scalaV)
lazy val emberActionsJS         = emberActions.js(scalaV)
lazy val emberPageActionsJS     = emberPageActions.js(scalaV)
lazy val emberHandlesJS         = emberHandles.js(scalaV)
lazy val emberControlCoreJS     = emberControlCore.js(scalaV)

// The modules that render with Scala EE UI (`viewRows`).
lazy val emberUiJS                = emberUi.js(scalaV)
lazy val emberBrowserJS           = emberBrowser.js(scalaV)
lazy val emberBrowserDecorationJS = emberBrowserDecoration.js(scalaV)
lazy val emberCodeHighlightingJS  = emberCodeHighlighting.js(scalaV)
lazy val emberBrowserSupportJS    = emberBrowserSupport.js(scalaV)
lazy val emberClipboardJS         = emberClipboard.js(scalaV)
lazy val emberFormsJS             = emberForms.js(scalaV)
lazy val emberStandardJS          = emberStandard.js(scalaV)
lazy val emberToolbarJS           = emberToolbar.js(scalaV)
lazy val emberControlJS           = emberControl.js(scalaV)
lazy val emberDocumentJS          = emberDocument.js(scalaV)
lazy val emberPageJS              = emberPage.js(scalaV)
lazy val emberDocumentControlJS   = emberDocumentControl.js(scalaV)
lazy val emberBrowserReviewJS     = emberBrowserReview.js(scalaV)
lazy val emberBrowserHandlesJS    = emberBrowserHandles.js(scalaV)
lazy val emberBrowserAddinJS      = emberBrowserAddin.js(scalaV)
lazy val emberBrowserSdtJS        = emberBrowserSdt.js(scalaV)
lazy val emberRibbonJS            = emberRibbon.js(scalaV)
lazy val emberBrowserInspectorJS  = emberBrowserInspector.js(scalaV)
lazy val emberIslandJS            = emberIsland.js(scalaV)

lazy val viewModules = Seq(
  emberUi,
  emberBrowser,
  emberBrowserDecoration,
  emberCodeHighlighting,
  emberBrowserSupport,
  emberClipboard,
  emberForms,
  emberStandard,
  emberToolbar,
  emberControl,
  emberDocument,
  emberPage,
  emberDocumentControl,
  emberBrowserReview,
  emberBrowserHandles,
  emberBrowserAddin,
  emberBrowserSdt,
  emberRibbon,
  emberBrowserInspector,
  emberAddinCdi,
  emberIsland
)

/** Every cross module; their rows are aggregated by the root and named by `jvmRows`. */
lazy val crossModules = Seq(
  emberCore,
  emberDecoration,
  emberSearch,
  emberSection,
  emberNote,
  emberAddin,
  emberSdt,
  emberWeb,
  emberWebActions,
  emberField,
  emberMerge,
  emberAutocorrect,
  emberReview,
  emberReviewActions,
  emberLayout,
  emberRichText,
  emberList,
  emberFormat,
  emberLink,
  emberImage,
  emberCode,
  emberTable,
  emberHistory,
  emberView,
  emberHtml,
  emberMarkdown,
  emberJson,
  emberInput,
  emberStandardFormats,
  emberDocumentFormats,
  emberDocx,
  emberOdt,
  emberTemplates,
  emberInputSupport,
  emberClipboardCore,
  emberFormsCore,
  emberToolbarCore,
  emberRibbonCore,
  emberIcons,
  emberActions,
  emberPageActions,
  emberHandles,
  emberControlCore,
  emberLanguages
)

/** The sbt IDs of the JVM rows, for the `testJVM` and `publishLocalJVM` aliases. */
lazy val jvmRows = (crossModules ++ viewModules).map(_.jvm(scalaV).id)

// Das einzige publizierte Modul, das UI kennt. Es haengt an `ui-core` -- einem auf Maven
// Central veroeffentlichten Artefakt --, die Publish-Regel aus §6 ist damit gewahrt: der POM
// zeigt auf `com.anjunar:scalajs-ui-core`, nicht auf ein Verzeichnis.
lazy val emberUi = projectMatrix
  .in(file("ember-ui"))
  .withId("ember-ui")
  .dependsOn(emberCore, emberHtml, emberView)
  .settings(
    name        := "scala-ee-ui-ember-ui",
    moduleName  := "scala-ee-ui-ember-ui",
    description := "Keyed document projection onto the UI runtime for the Ember editor."
  )
  .settings(testSettings)
  .settings(uiCoreSettings)
  .settings(publishSettings)
  // UI ist hier der Sinn der Sache -- aber nur der Kern. §7 gibt dieser Schicht `ui-core`
  // und sonst nichts; `ui-forms`, `ui-viewport` und der Rest bleiben verboten. Solange
  // ui-core eine Quell-Abhaengigkeit war, sagte das der Projektgraph; jetzt sagt es der Lint.
  .pipe(
    viewRows(
      allowedProjects = Seq("ember-core", "ember-html", "ember-view"),
      forbiddenImports = forbiddenUpwardImports,
      allowedModules = uiModules
    )
  )

// Das Integrationsmodul aus §6: einzeln waehlbare Standardadapter. Es ist der einzige Ort, an
// dem Feature-Nodes und Renderer einander kennen -- deshalb kennen die Node-Module weder UI
// noch HTML, und die Format-SPIs keine konkreten Feature-Nodes.
//
// FX0: the format half (HTML import, JSON codecs, Markdown rules) is `standard-formats`, built for
// both platforms; this module keeps the views and depends on it, so its users see no change.
lazy val emberStandard = projectMatrix
  .in(file("ember-standard"))
  .withId("ember-standard")
  .dependsOn(
    emberClipboard % "test->compile",
    emberHistory % "test->compile",
    emberCore,
    emberRichText,
    emberList,
    emberLink,
    emberCode,
    emberImage,
    emberTable,
    emberMarkdown,
    emberJson,
    emberHtml,
    emberStandardFormats,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberUi % "compile->compile;test->test"
  )
  .settings(
    name        := "scala-ee-ui-ember-standard",
    moduleName  := "scala-ee-ui-ember-standard",
    description := "Selectable standard adapters wiring Ember node types to renderers."
  )
  .settings(testSettings)
  .settings(publishSettings)
  // UI ist hier zwangslaeufig sichtbar: `standard` liefert NodeViews, und deren
  // `create` gibt eine UI-Komponente zurueck -- die API von `ember-ui` besteht aus
  // ui-core-Typen. §6 fuehrt `ui` deshalb als Abhaengigkeit von `standard`.
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-clipboard",
        "ember-history",
        "ember-core",
        "ember-rich-text",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-ui"
      ),
      // `ember.editor.ui` fehlt hier mit Absicht: `standard` liegt in §6 *ueber* dem
      // UI-Modul und ist gerade der Ort, an dem NodeViews entstehen.
      forbiddenImports = forbiddenUpwardImports.filterNot(_ == "ember.editor.ui"),
      allowedModules = uiModules
    )
  )

// WL2 of docs/WORD-LEVEL-PLAN.md: the Word profile in the browser, the twin of `ember-fx-document`: the views of
// `ember-document-formats`' shapes, formatted text with its resolved formatting as typed CSS.
lazy val emberDocument = projectMatrix
  .in(file("ember-document"))
  .withId("ember-document")
  .dependsOn(
    emberCore,
    emberFormat,
    emberDocumentFormats,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberUi % "compile->compile;test->test"
  )
  .settings(
    name        := "scala-ee-ui-ember-document",
    moduleName  := "scala-ee-ui-ember-document",
    description := "The views of Ember's Word profile in the browser."
  )
  .settings(testSettings)
  .settings(stylesheet("ember-labels.css", in = "document", name = "LabelsCss"))
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-document-formats",
        "ember-ui"
      ),
      forbiddenImports = forbiddenUpwardImports.filterNot(_ == "ember.editor.ui"),
      allowedModules = uiModules
    )
  )

// WL5: the page view of the Word profile in the browser (docs/WORD-LEVEL-PLAN.md, 5.7.4): page boxes in the one
// editable host, a paragraph across a page edge in two elements with its text divided between them, laid out by
// `ember-layout`'s composer. An application hands it to the editor; the mail profile does without it.
lazy val emberPage = projectMatrix
  .in(file("ember-page"))
  .withId("ember-page")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberSection,
    emberNote,
    emberField,
    emberLayout,
    emberDocumentFormats,
    emberDocument,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberUi % "compile->compile;test->test",
    emberList  % "test->compile",
    emberTable % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-page",
    moduleName  := "scala-ee-ui-ember-page",
    description := "The page view of Ember's Word profile in the browser: pages, page edges across paragraphs, print."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-section",
        "ember-note",
        "ember-field",
        "ember-layout",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-markdown",
        "ember-json",
        "ember-html",
        "ember-standard-formats",
        "ember-document-formats",
        "ember-document",
        "ember-ui"
      ),
      forbiddenImports = forbiddenUpwardImports.filterNot(_ == "ember.editor.ui"),
      allowedModules = uiModules
    )
  )

// WL2: the editor of the Word profile in the browser (docs/WORD-LEVEL-PLAN.md, 5.12): the toolbar of `ember-actions`
// over the views of `ember-document`, with input, clipboard and history. Its value is Ember JSON. It does not depend
// on a page module: pages are an addition an application hands it (FlowOnly costs nothing).
lazy val emberDocumentControl = projectMatrix
  .in(file("ember-document-control"))
  .withId("ember-document-control")
  .dependsOn(
    emberDocument,
    emberActions,
    emberToolbar,
    emberBrowserSupport,
    emberClipboard,
    emberHistory,
    emberDecoration,
    emberBrowserDecoration,
    emberSearch
  )
  .settings(
    name        := "scala-ee-ui-ember-document-control",
    moduleName  := "scala-ee-ui-ember-document-control",
    description := "The editor of Ember's Word profile in the browser, with Ember JSON as its value."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-list",
        "ember-link",
        "ember-code",
        "ember-image",
        "ember-table",
        "ember-history",
        "ember-html",
        "ember-json",
        "ember-input",
        "ember-clipboard",
        "ember-clipboard-core",
        "ember-ui",
        "ember-browser",
        "ember-browser-support",
        "ember-toolbar",
        "ember-toolbar-core",
        "ember-actions",
        "ember-document-formats",
        "ember-document",
        "ember-decoration",
        "ember-browser-decoration",
        "ember-search"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// WL8: the review in the browser's document editor: the display, the change bars and the reviewing pane
// (docs/WORD-LEVEL-PLAN.md, 5.9; D-WL202). An application adds it to the editor; the editor does not depend on it.
lazy val emberBrowserReview = projectMatrix
  .in(file("ember-browser-review"))
  .withId("ember-browser-review")
  .dependsOn(
    emberDocumentControl,
    emberReview,
    emberReviewActions,
    emberBrowser,
    emberBrowserDecoration,
    emberDecoration,
    emberActions
  )
  .settings(
    name        := "scala-ee-ui-ember-browser-review",
    moduleName  := "scala-ee-ui-ember-browser-review",
    description := "Comments and tracked changes in the browser's document editor: the display, change bars, the reviewing pane."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-review",
        "ember-review-actions",
        "ember-document-control",
        "ember-browser",
        "ember-browser-decoration",
        "ember-decoration",
        "ember-actions",
        "ember-toolbar-core",
        "ember-ui"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// WL11: the handles of pictures and tables in the browser's document editor (docs/WORD-LEVEL-PLAN.md, appendix X):
// the frame, gestures and keys of `ember-handles` drawn in a layer over the editor, and the context menus behind a
// seam of their own (`MenuHost`). An application names `BrowserHandles` among the editor's additions; the mail
// profile does not.
lazy val emberBrowserHandles = projectMatrix
  .in(file("ember-browser-handles"))
  .withId("ember-browser-handles")
  .dependsOn(
    emberHandles,
    emberDocumentControl,
    emberPage,
    emberBrowser,
    emberActions,
    emberToolbarCore,
    emberTable,
    emberImage,
    emberCore
  )
  .settings(
    name        := "scala-ee-ui-ember-browser-handles",
    moduleName  := "scala-ee-ui-ember-browser-handles",
    description := "The handles of pictures and tables in the browser's document editor, and their context menus."
  )
  .settings(testSettings)
  .settings(stylesheet("ember-context-menu.css", in = "browserhandles", name = "ContextMenuCss"))
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-handles",
        "ember-document-control",
        "ember-page",
        "ember-browser",
        "ember-actions",
        "ember-toolbar-core",
        "ember-table",
        "ember-image",
        "ember-core"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// Add-ins in the browser: the parts of `ember-addin` as components of Scala EE UI in every view of a profile, and for
// the document editor their catalogue, their settings, a frame around the selected one and their panes.
lazy val emberBrowserAddin = projectMatrix
  .in(file("ember-browser-addin"))
  .withId("ember-browser-addin")
  .dependsOn(
    emberAddin,
    emberDocumentControl,
    emberDocument,
    emberPage,
    emberBrowser,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberUi % "compile->compile;test->test",
    emberToolbar,
    emberActions,
    emberRibbonCore,
    emberToolbarCore,
    emberDocumentFormats,
    emberInput,
    emberHtml,
    emberRichText,
    emberCore
  )
  .settings(
    name        := "scala-ee-ui-ember-browser-addin",
    moduleName  := "scala-ee-ui-ember-browser-addin",
    description := "Add-ins in the browser: their parts as components, and their catalogue, settings and panes in the document editor."
  )
  .settings(testSettings)
  .settings(stylesheet("ember-addin.css", in = "browseraddin", name = "AddInCss"))
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-addin",
        "ember-document-control",
        "ember-document",
        "ember-page",
        "ember-browser",
        "ember-ui",
        "ember-toolbar",
        "ember-actions",
        "ember-ribbon-core",
        "ember-toolbar-core",
        "ember-document-formats",
        "ember-input",
        "ember-html",
        "ember-rich-text",
        "ember-core"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// Regions: a page whose layout and content are apart (W1.4 of the add-ins' plan), with the two functions that put them
// together and take them apart.
lazy val emberSdt = projectMatrix
  .in(file("ember-sdt"))
  .withId("ember-sdt")
  .dependsOn(
    emberCore,
    emberRichText,
    emberImage,
    emberFormat,
    emberJson,
    emberHtml,
    emberClipboardCore   % "test->compile",
    emberField           % "test->compile",
    emberHistory         % "test->compile",
    emberLink            % "test->compile",
    emberList            % "test->compile",
    emberNote            % "test->compile",
    emberReview          % "test->compile",
    emberTable           % "test->compile",
    emberDocumentFormats % "test->compile"
  )
  .settings(
    name        := "scala-ee-ui-ember-sdt",
    moduleName  := "scala-ee-ui-ember-sdt",
    description := "Regions for Ember: a page from a layout per device and a content per language, and back."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-image",
        "ember-format",
        "ember-json",
        "ember-html",
        "ember-clipboard-core",
        "ember-field",
        "ember-history",
        "ember-link",
        "ember-list",
        "ember-note",
        "ember-review",
        "ember-table",
        "ember-document-formats"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// The Word profile as a web page (W2.2 of the add-ins' plan): a section as a band, a table as a grid, text boxes in the
// text, lengths in pixels. Its tests write the page as DOCX and ODT too, to see both report what they have no place for.
lazy val emberWeb = projectMatrix
  .in(file("ember-web"))
  .withId("ember-web")
  .dependsOn(
    emberCore,
    emberRichText,
    emberFormat,
    emberJson,
    emberHtml,
    emberLink,
    emberList,
    emberImage,
    emberTable,
    emberSection,
    emberDocumentFormats,
    emberHistory % "test->compile",
    emberDocx    % "test->compile",
    emberOdt     % "test->compile",
    emberSdt     % "compile->compile;test->test"
  )
  .settings(
    name        := "scala-ee-ui-ember-web",
    moduleName  := "scala-ee-ui-ember-web",
    description := "Web pages for Ember's Word profile: bands, grids, web properties and lengths in pixels."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-json",
        "ember-html",
        "ember-link",
        "ember-list",
        "ember-image",
        "ember-table",
        "ember-section",
        "ember-document-formats",
        "ember-history",
        "ember-docx",
        "ember-odt",
        "ember-sdt"
      ),
      forbiddenImports = forbiddenJfxImports ++ forbiddenUpwardImports :+ "ember.editor.markdown"
    )
  )

// What an author does to a web page's layout (W2.2 of the add-ins' plan, 12.2): the Layout tab with bands, grids and looks.
lazy val emberWebActions = projectMatrix
  .in(file("ember-web-actions"))
  .withId("ember-web-actions")
  .dependsOn(
    emberWeb % "compile->compile;test->test",
    emberCore,
    emberRichText,
    emberFormat,
    emberImage,
    emberTable,
    emberSection,
    emberActions,
    emberRibbonCore,
    emberToolbarCore
  )
  .settings(
    name        := "scala-ee-ui-ember-web-actions",
    moduleName  := "scala-ee-ui-ember-web-actions",
    description := "The Layout tab of a web page: bands, grids and looks, with their dialogs, on any platform."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .pipe(
    crossRows(
      allowedProjects = Seq(
        "ember-web",
        "ember-core",
        "ember-rich-text",
        "ember-format",
        "ember-image",
        "ember-table",
        "ember-section",
        "ember-actions",
        "ember-ribbon-core",
        "ember-toolbar-core"
      ),
      forbiddenImports = forbiddenJfxImports ++
        forbiddenUpwardImports.filterNot(Set("ember.editor.toolbar")) ++
        Seq("ember.editor.standard", "ember.editor.markdown", "ember.editor.html")
    )
  )

// A page's regions in the browser's document editor (W2.1 of the add-ins' plan): the commands, the frames and the
// question before a region goes for good.
lazy val emberBrowserSdt = projectMatrix
  .in(file("ember-browser-sdt"))
  .withId("ember-browser-sdt")
  .dependsOn(
    emberSdt,
    emberDocumentControl,
    emberPage,
    emberActions,
    emberRibbonCore,
    emberToolbarCore,
    emberDocumentFormats,
    emberRichText,
    emberCore
  )
  .settings(
    name        := "scala-ee-ui-ember-browser-sdt",
    moduleName  := "scala-ee-ui-ember-browser-sdt",
    description := "A page's regions in the document editor: commands, frames, and the question before one is deleted."
  )
  .settings(testSettings)
  .settings(stylesheet("ember-regions.css", in = "browsersdt", name = "RegionsCss"))
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-sdt",
        "ember-document-control",
        "ember-page",
        "ember-actions",
        "ember-ribbon-core",
        "ember-toolbar-core",
        "ember-document-formats",
        "ember-rich-text",
        "ember-core"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// The add-ins of an application as beans (W1.3 of the add-ins' plan): the one module that knows a container.
lazy val emberAddinCdi = projectMatrix
  .in(file("ember-addin-cdi"))
  .withId("ember-addin-cdi")
  .dependsOn(emberCore, emberJson, emberAddin, emberBrowserAddin)
  .enablePlugins(ScalaEeCdiPlugin)
  .settings(
    name        := "scala-ee-ui-ember-addin-cdi",
    moduleName  := "scala-ee-ui-ember-addin-cdi",
    description := "The add-ins of an application as beans of Scala EE CDI.",
    reflectionScope               := ReflectionScope.Annotated,
    ReflectTest / reflectionScope := ReflectionScope.Annotated,
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-cdi-api"     % scalaEeCdiV,
      // The suites start a container.
      "com.anjunar" %% "scala-ee-cdi-runtime" % scalaEeCdiV % Test
    )
  )
  .settings(testSettings)
  .settings(uiCoreSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq("ember-core", "ember-json", "ember-addin", "ember-browser-addin"),
      forbiddenImports = Seq("org.scalajs.dom", "ember.editor.documentcontrol"),
      allowedModules = uiModules
    )
  )

// 3.8: the big editor as an island of a page (docs/ISLAND.md). This is the page's half: the format of its documents, the
// component that stands in the page and what it says to the editor. The page may run in the browser or on a server
// (Scala EE Remote); the JVM row's JAR has the program and the styles of the other half, `ember-island-client`, as
// resources beside `PageEditor`.
lazy val emberIsland = projectMatrix
  .in(file("ember-island"))
  .withId("ember-island")
  .dependsOn(
    emberCore,
    emberJson,
    emberHtml,
    emberAddin,
    // Its suites have its test add-in.
    emberBrowserAddin % "compile->compile;test->test",
    emberDocumentFormats,
    emberToolbarCore,
    emberRibbonCore,
    emberActions,
    emberField,
    emberSdt,
    emberWeb,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberUi % "compile->compile;test->test"
  )
  .settings(
    name        := "scala-ee-ui-ember-island",
    moduleName  := "scala-ee-ui-ember-island",
    description := "Ember's editor for web pages as a field of a page that may run on a server.",
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-ui-browser-forms"   % scalaEeUiV,
      // A page without a browser, whose UI thread the suites hold in their hand.
      "com.anjunar" %% "scala-ee-ui-browser-testkit" % scalaEeUiV % Test,
      "com.anjunar" %% "scala-ee-ui-testkit"         % scalaEeUiV % Test
    )
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-json",
        "ember-html",
        "ember-addin",
        "ember-browser-addin",
        "ember-document-formats",
        "ember-toolbar-core",
        "ember-ribbon-core",
        "ember-actions",
        "ember-field",
        "ember-sdt",
        "ember-web",
        "ember-ui"
      ),
      forbiddenImports = Seq("org.scalajs.dom", "ember.editor.documentcontrol", "ember.editor.control", "ui.viewport"),
      // The framework's forms bring its controls and its viewport.
      allowedModules = uiModules ++ Seq(
        "scala-ee-ui-forms_",
        "scala-ee-ui-browser-forms_",
        "scala-ee-ui-browser-controls_",
        "scala-ee-ui-browser-viewport_",
        // Its suites only.
        "scala-ee-ui-browser-testkit_",
        "scala-ee-ui-testkit_"
      ),
      // The browser gets them from the server's class path.
      jvmSettings = Seq(
        // The ribbon's icons are in the program.
        licenses += "Apache-2.0" -> uri("https://www.apache.org/licenses/LICENSE-2.0"),
        Compile / resourceGenerators += Def.task {
          val _      = (LocalProject("ember-island-client") / Compile / fullLinkJS).value
          val linked =
            (LocalProject("ember-island-client") / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
          val base   = (LocalRootProject / baseDirectory).value
          val target = (Compile / resourceManaged).value / "ember" / "editor" / "island"
          val script = target / "page-editor.js"
          val styles = target / "page-editor.css"
          val sheets = Seq(
            base / "ember-toolbar" / "src" / "main" / "resources" / "ember-toolbar.css",
            base / "ember-ribbon" / "src" / "main" / "resources" / "ember-ribbon.css",
            base / "ember-browser-inspector" / "src" / "main" / "resources" / "ember-inspector.css",
            base / "ember-document" / "src" / "main" / "resources" / "ember-labels.css",
            base / "ember-browser-handles" / "src" / "main" / "resources" / "ember-context-menu.css",
            base / "ember-browser-addin" / "src" / "main" / "resources" / "ember-addin.css",
            base / "ember-browser-sdt" / "src" / "main" / "resources" / "ember-regions.css",
            base / "ember-island-client" / "src" / "main" / "css" / "page-editor.css"
          )
          IO.write(script, IO.read(linked / "main.js"))
          IO.write(styles, sheets.map(IO.read(_)).mkString("\n"))
          Seq(script, styles)
        }.taskValue,
        Compile / resourceGenerators += iconLicences.taskValue
      )
    )
  )

// The other half (docs/ISLAND.md): the program that fills the element of a page editor in the browser. As a library it is
// for an application whose add-ins have code of their own in the editor, which links a program with them.
lazy val emberIslandClient =
  Project(id = "ember-island-client", base = file("ember-island-client"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(
      emberIslandJS,
      emberDocumentControlJS,
      emberRibbonJS,
      emberBrowserInspectorJS,
      emberBrowserHandlesJS,
      emberBrowserAddinJS,
      emberBrowserSdtJS,
      emberWebActionsJS,
      emberReviewJS,
      emberIconsJS
    )
    .settings(
      name        := "scala-ee-ui-ember-island-client",
      moduleName  := "scala-ee-ui-ember-island-client",
      description := "Ember's editor for web pages in the browser, in the element of a page that may run on a server.",
      Compile / mainClass             := Some("ember.editor.island.client.Main"),
      scalaJSUseMainModuleInitializer := true,
      Test / scalaJSUseMainModuleInitializer := false
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(domSettings)
    .settings(uiCoreSettings)
    .settings(commonJsSettings)
    .settings(islandProgram("ember-page-editor"))
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-island",
          "ember-document-control",
          "ember-ribbon",
          "ember-browser-inspector",
          "ember-browser-handles",
          "ember-browser-addin",
          "ember-browser-sdt",
          "ember-web-actions",
          "ember-review",
          "ember-icons"
        ),
        forbiddenImports = Seq("ember.editor.page", "ember.editor.docx", "ember.editor.standard"),
        allowedModules = uiModules ++ Seq(
          "scala-ee-ui-forms_",
          "scala-ee-ui-browser-forms_",
          "scala-ee-ui-browser-controls_",
          "scala-ee-ui-browser-viewport_"
        )
      )
    )

// RB3: the ribbon in the browser (docs/RIBBON-PLAN.md, section 13): the renderer of `ember-ribbon-core`'s model in
// the place of the document editor's toolbar. The document control does not know it: an application that wants a
// ribbon names `EditorRibbon.addition`, and one that does not links none of it.
lazy val emberRibbon = projectMatrix
  .in(file("ember-ribbon"))
  .withId("ember-ribbon")
  .dependsOn(
    emberDocumentControl,
    emberRibbonCore,
    emberActions,
    emberToolbarCore,
    emberBrowser,
    emberInput,
    emberCore
  )
  .settings(
    name        := "scala-ee-ui-ember-ribbon",
    moduleName  := "scala-ee-ui-ember-ribbon",
    description := "The ribbon of Ember's document editor in the browser: tabs, groups that shrink by the width, popups, key tips."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .settings(stylesheet("ember-ribbon.css", in = "ribbon", name = "RibbonCss"))
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-ribbon-core",
        "ember-toolbar-core",
        "ember-actions",
        "ember-document-control",
        "ember-browser",
        "ember-input",
        "ember-ui"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// The inspector: a pane beside the document with everything there is to set about the selection, drawn over
// `ember-actions`' model of it. The document control does not know it: an application names `BrowserInspector` among
// the editor's additions, and one that does not links none of it.
lazy val emberBrowserInspector = projectMatrix
  .in(file("ember-browser-inspector"))
  .withId("ember-browser-inspector")
  .dependsOn(
    emberDocumentControl,
    emberRibbonCore,
    emberActions,
    emberToolbarCore,
    emberBrowser,
    emberInput,
    emberCore
  )
  .settings(
    name        := "scala-ee-ui-ember-browser-inspector",
    moduleName  := "scala-ee-ui-ember-browser-inspector",
    description := "The inspector of Ember's document editor in the browser: the fields and commands of what is selected, beside the document or as a sheet from below."
  )
  .settings(testSettings)
  .settings(publishSettings)
  .settings(uiCoreSettings)
  .settings(stylesheet("ember-inspector.css", in = "browserinspector", name = "InspectorCss"))
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-ribbon-core",
        "ember-toolbar-core",
        "ember-actions",
        "ember-document-control",
        "ember-browser",
        "ember-input",
        "ember-ui"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ember.editor.control", "ui.forms", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// Optional command UI. Native dialogs use ui-core; no forms service or viewport runtime.
lazy val emberToolbar = projectMatrix
  .in(file("ember-toolbar"))
  .withId("ember-toolbar")
  .dependsOn(
    emberCore,
    emberRichText,
    emberHistory,
    emberLink,
    emberImage,
    emberClipboard,
    emberUi,
    emberBrowser,
    emberToolbarCore
  )
  .settings(
    name        := "scala-ee-ui-ember-toolbar",
    moduleName  := "scala-ee-ui-ember-toolbar",
    description := "Optional accessible command toolbar and native editor dialogs."
  )
  .settings(testSettings)
  .settings(uiCoreSettings)
  .settings(publishSettings)
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-core",
        "ember-rich-text",
        "ember-history",
        "ember-link",
        "ember-image",
        "ember-clipboard",
        "ember-ui",
        "ember-browser",
        "ember-toolbar-core"
      ),
      forbiddenImports = Seq("ember.editor.forms", "ui.forms", "ui.control", "ui.viewport"),
      allowedModules = uiModules
    )
  )

// The editor as a form control of Scala EE UI: scalajs-ui 1.1.7's `scalajs-ui-editor` (`ui.editor`), which moved here
// as scalajs-ui 2.0 decided (its Q-U5, ADR-U09), as the module that adapts ember to the framework's forms. Its value is
// Markdown; the server renders it read-only as Markdown's HTML, or editable as a textarea the browser enhances.
lazy val emberControl = projectMatrix
  .in(file("ember-control"))
  .withId("ember-control")
  // The suites' form model is marked @reflect; the plug-in lists the described classes of the test program.
  .enablePlugins(ScalaEeReflectionPlugin)
  .dependsOn(
    emberBrowserSupport,
    // Its suites take the UI thread as a turn with `UiTurns`.
    emberStandard % "compile->compile;test->test",
    emberToolbar,
    emberForms,
    emberTable,
    emberCodeHighlighting,
    // FX5: the Markdown dialect and the messages, shared with the JavaFX control.
    emberControlCore
  )
  .settings(
    name        := "scala-ee-ui-ember-control",
    moduleName  := "scala-ee-ui-ember-control",
    reflectionScope := ReflectionScope.Annotated,
    description := "The Ember editor as a form control of Scala EE UI, with Markdown as its value.",
    libraryDependencies ++= Seq(
      "com.anjunar" %% "scala-ee-ui-browser-forms"    % scalaEeUiV,
      "com.anjunar" %% "scala-ee-ui-browser-viewport" % scalaEeUiV,
      // Test nodes and a test root on Node.js: a render root of its own cannot be written outside the framework.
      "com.anjunar" %% "scala-ee-ui-browser-testkit"  % scalaEeUiV % Test
    )
  )
  .settings(testSettings)
  .settings(uiCoreSettings)
  .settings(publishSettings)
  // The topmost library: it may import every module below it, and the framework's forms and viewport.
  .pipe(
    viewRows(
      allowedProjects = Seq(
        "ember-browser-support",
        "ember-standard",
        "ember-toolbar",
        "ember-forms",
        "ember-table",
        "ember-code-highlighting",
        "ember-control-core"
      ),
      forbiddenImports = Seq.empty,
      allowedModules = uiModules ++ Seq(
        "scala-ee-ui-forms_",
        "scala-ee-ui-browser-forms_",
        "scala-ee-ui-browser-controls_",
        "scala-ee-ui-browser-viewport_",
        // Its suites only.
        "scala-ee-ui-browser-testkit_"
      ),
      // A page on a server has the editor from here, too: the program of the other half, `ember-control-client`, and
      // its styles stand beside `EditorProgram`. The browser gets them from the server's class path.
      jvmSettings = Seq(
        // The toolbar's icons are in the program.
        licenses += "Apache-2.0" -> uri("https://www.apache.org/licenses/LICENSE-2.0"),
        Compile / resourceGenerators += Def.task {
          val _      = (LocalProject("ember-control-client") / Compile / fullLinkJS).value
          val linked =
            (LocalProject("ember-control-client") / Compile / fullLinkJS / scalaJSLinkerOutputDirectory).value
          val base   = (LocalRootProject / baseDirectory).value
          val target = (Compile / resourceManaged).value / "ember" / "editor" / "control"
          val script = target / "markdown-editor.js"
          val styles = target / "markdown-editor.css"
          IO.write(script, IO.read(linked / "main.js"))
          IO.copyFile(base / "ember-control-client" / "src" / "main" / "css" / "markdown-editor.css", styles)
          Seq(script, styles)
        }.taskValue,
        Compile / resourceGenerators += iconLicences.taskValue
      )
    )
  )

// The program that shows the control in the browser for a page that runs on a server (docs/MARKDOWN-ISLAND.md). An
// application gets it from the JAR of `ember-control` for the JVM and does not need this module.
lazy val emberControlClient =
  Project(id = "ember-control-client", base = file("ember-control-client"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(emberControlJS, emberIconsJS)
    .settings(
      name        := "scala-ee-ui-ember-control-client",
      moduleName  := "scala-ee-ui-ember-control-client",
      description := "Ember's form control in the browser, in the element of a page that may run on a server.",
      Compile / mainClass                    := Some("ember.editor.control.client.Main"),
      scalaJSUseMainModuleInitializer        := true,
      Test / scalaJSUseMainModuleInitializer := false
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(domSettings)
    .settings(uiCoreSettings)
    .settings(commonJsSettings)
    .settings(islandProgram("ember-markdown-editor"))
    .settings(
      boundarySettings(
        allowedProjects = Seq("ember-control", "ember-icons"),
        forbiddenImports = Seq("ember.editor.document", "ember.editor.documentcontrol", "ember.editor.island"),
        allowedModules = uiModules ++ Seq(
          "scala-ee-ui-forms_",
          "scala-ee-ui-browser-forms_",
          "scala-ee-ui-browser-controls_",
          "scala-ee-ui-browser-viewport_"
        )
      )
    )

// Unpublished browser test application with its own linked output.
lazy val emberIntegration =
  Project(id = "ember-integration", base = file("ember-integration"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(
      emberDocumentJS,
      emberDocumentControlJS,
      emberClipboardJS,
      emberPageJS,
      emberPageActionsJS,
      emberCoreJS,
      emberRichTextJS,
      emberMarkdownJS,
      emberHtmlJS,
      emberUiJS,
      emberBrowserJS,
      emberBrowserSupportJS,
      emberFormsJS,
      emberToolbarJS,
      emberStandardJS,
      emberCodeHighlightingJS,
      emberTableJS,
      emberControlJS,
      emberDecorationJS,
      emberDocxJS,
      emberOdtJS,
      emberReviewJS,
      emberReviewActionsJS,
      emberBrowserReviewJS,
      emberRibbonJS,
      emberIconsJS,
      // The ribbon's fixture has every addition of the demos (WL10's among them).
      emberAutocorrectJS,
      emberTemplatesJS,
      // The handles of pictures and tables (WL11).
      emberBrowserHandlesJS,
      // The inspector beside the document.
      emberBrowserInspectorJS,
      // Add-ins and their parts as components.
      emberAddinJS,
      emberBrowserAddinJS,
      // A page's regions.
      emberSdtJS,
      emberBrowserSdtJS,
      // A document as a web page, and its Layout tab.
      emberWebJS,
      emberWebActionsJS,
      // The big editor as an island: the page's half. The other half is a program of its own.
      emberIslandJS
    )
    .settings(
      name                            := "scala-ee-ui-ember-integration",
      moduleName                      := "scala-ee-ui-ember-integration",
      description                     := "Browser harness for the Ember editor. Never published.",
      scalaJSUseMainModuleInitializer := false,
      publish / skip                  := true,
      Compile / unmanagedSources += (LocalRootProject / baseDirectory).value / "benchmarks" / "EditorBench.scala",
      // Der Harness-Server liest genau hier. `fullLinkJS`, weil die Abnahme gegen die
      // tatsaechlich ausgelieferte Linkerausgabe laufen soll und nicht gegen einen Dev-Build.
      Compile / fullLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "ember-browser-tests",
      // The pages with an editor as an island need those programs too, which know nothing of this one.
      Compile / fullLinkJS := (Compile / fullLinkJS)
        .dependsOn(
          LocalProject("ember-island-client") / Compile / fullLinkJS,
          LocalProject("ember-control-client") / Compile / fullLinkJS
        )
        .value,
      Compile / fastLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "ember-browser-tests-fast"
    )
    .settings(testSettings)
    .settings(domSettings)
    .settings(uiCoreSettings)
    .settings(commonJsSettings)
    // Hier ist der Browser ausdruecklich erlaubt -- das ist der Sinn des Moduls. Verboten
    // bleiben die Editor-Schichten oberhalb, die es noch gar nicht gibt, der Prototyp im
    // Nachbar-Repo und jedes UI-Modul ausser dem Kern.
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-clipboard",
          "ember-core",
          "ember-rich-text",
          "ember-markdown",
          "ember-html",
          "ember-ui",
          "ember-browser",
          "ember-browser-support",
          "ember-forms",
          "ember-toolbar",
          "ember-standard",
          "ember-list",
          "ember-link",
          "ember-code",
          "ember-history",
          "ember-image",
          "ember-code-highlighting",
          "ember-table",
          "ember-control",
          "ember-format",
          "ember-standard-formats",
          "ember-document-formats",
          "ember-document",
          "ember-document-control",
          "ember-actions",
          "ember-toolbar-core",
          "ember-decoration",
          "ember-section",
          "ember-note",
          "ember-field",
          "ember-layout",
          "ember-page",
          "ember-page-actions",
          "ember-docx",
          "ember-sdt",
          "ember-web",
          "ember-web-actions",
          "ember-odt",
          "ember-review",
          "ember-review-actions",
          "ember-browser-review",
          "ember-ribbon",
          "ember-ribbon-core",
          "ember-icons",
          "ember-autocorrect",
          "ember-templates",
          "ember-handles",
          "ember-browser-handles",
          "ember-browser-inspector",
          "ember-addin",
          "ember-browser-addin",
          "ember-browser-sdt",
          "ember-island"
        ),
        // Wie bei `standard` fehlt `ember.editor.ui` mit Absicht: der Harness haengt an der
        // Projektion, das ist seit P09 sein Zweck. Seit P19b faehrt er ausserdem das
        // Formularfeld -- der Harness liegt ueber allen Modulen, nicht unter ihnen.
        forbiddenImports = forbiddenUpwardImports.filterNot(name =>
          name == "ember.editor.ui" || name == "ember.editor.forms" ||
            name == "ember.editor.browser" || name == "ember.editor.input" ||
            name == "ember.editor.toolbar" || name == "ember.editor.control"
        ),
        // The editor control's fixture (UI8) brings the framework's forms and viewport.
        allowedModules = uiModules ++ Seq(
          "scala-ee-ui-forms_",
          "scala-ee-ui-browser-forms_",
          "scala-ee-ui-browser-controls_",
          "scala-ee-ui-browser-viewport_"
        )
      )
    )

// Die Demo. Nicht publiziert, wie der Harness -- eine Anwendung, keine Bibliothek, und damit
// von der Publish-Regel aus §6 gar nicht erst beruehrt.
//
// Sie ist der erste Konsument, der die Module so zusammensetzt, wie eine Anwendung es taete:
// Kern, Profil, Persistenz, Semantik, Projektion und Adapter zugleich. Was dabei umstaendlich
// ist, ist ein Befund ueber die API, nicht ueber die Demo.
lazy val emberDemo =
  Project(id = "ember-demo", base = file("ember-demo"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(
      emberCoreJS,
      emberRichTextJS,
      emberListJS,
      emberLinkJS,
      emberCodeJS,
      emberImageJS,
      emberJsonJS,
      emberHistoryJS,
      emberHtmlJS,
      emberUiJS,
      emberBrowserJS,
      emberBrowserSupportJS,
      emberClipboardJS,
      emberToolbarJS,
      emberStandardJS,
      emberCodeHighlightingJS,
      emberTableJS,
      // The Word editor's page (D-WL123), with the review (WL8).
      emberDocumentControlJS,
      emberPageJS,
      emberPageActionsJS,
      emberReviewJS,
      emberReviewActionsJS,
      emberBrowserReviewJS,
      // The handles of pictures and tables (WL11), and the inspector beside the document.
      emberBrowserHandlesJS,
      emberBrowserInspectorJS,
      // The ribbon over the Word page, with a File tab that opens and saves DOCX (docs/RIBBON-PLAN.md, 6.5).
      emberRibbonJS,
      emberIconsJS,
      emberDocxJS,
      // Autocorrect and its options (WL10).
      emberAutocorrectJS,
      // The template gallery (WL10).
      emberTemplatesJS,
      // An example add-in on the Word page.
      emberAddinJS,
      emberBrowserAddinJS
    )
    .settings(
      name                                 := "scala-ee-ui-ember-demo",
      moduleName                           := "scala-ee-ui-ember-demo",
      description                          := "Runnable demo of the Ember editor. Never published.",
      scalaJSUseMainModuleInitializer      := false,
      publish / skip                       := true,
      libraryDependencies += "com.anjunar" %% "scala-ee-ui-browser-viewport" % scalaEeUiV,
      // The Word sample, which the JavaFX demo compiles too (D-WL123).
      Compile / unmanagedSourceDirectories += baseDirectory.value / "shared" / "scala-3",
      // Der Dev-Server liest genau hier. `fastLinkJS` fuer die Schleife, `fullLinkJS` fuer
      // einen Blick auf die tatsaechlich ausgelieferte Groesse.
      Compile / fastLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "ember-demo",
      Compile / fullLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "ember-demo-full"
    )
    .settings(testSettings)
    .settings(domSettings)
    .settings(uiCoreSettings)
    .settings(commonJsSettings)
    // Der Browser ist hier der Sinn der Sache, und die Demo liegt ueber allen Modulen.
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-core",
          "ember-rich-text",
          "ember-list",
          "ember-link",
          "ember-code",
          "ember-image",
          "ember-json",
          "ember-history",
          "ember-html",
          "ember-ui",
          "ember-browser",
          "ember-browser-support",
          "ember-clipboard",
          "ember-toolbar",
          "ember-standard",
          "ember-code-highlighting",
          "ember-table",
          "ember-document-control",
          "ember-page",
          "ember-page-actions",
          "ember-review",
          "ember-review-actions",
          "ember-browser-review",
          "ember-handles",
          "ember-browser-handles",
          "ember-browser-inspector",
          "ember-ribbon",
          "ember-ribbon-core",
          "ember-icons",
          "ember-docx",
          "ember-sdt",
          "ember-autocorrect",
          "ember-templates",
          "ember-addin",
          "ember-browser-addin"
        ),
        forbiddenImports = forbiddenUpwardImports
          .filterNot(name =>
            name == "ember.editor.ui" || name == "ember.editor.browser" || name == "ember.editor.input" ||
              name == "ember.editor.toolbar"
          ),
        allowedModules = uiModules :+ "scala-ee-ui-browser-viewport_"
      )
    )

def editorProfile(profile: String): Project =
  Project(id = s"ember-profile-$profile", base = file(s"benchmarks/profiles/$profile"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(
      emberCoreJS,
      emberRichTextJS,
      emberHistoryJS,
      emberStandardJS,
      emberUiJS,
      emberBrowserJS,
      emberBrowserSupportJS
    )
    .settings(commonJsSettings)
    .settings(uiCoreSettings)
    .settings(domSettings)
    .settings(
      publish / skip := true,
      Compile / unmanagedSourceDirectories += (LocalRootProject / baseDirectory).value / "benchmarks" / "profiles" / "shared",
      Compile / fullLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "editor-profiles" / profile
    )

// M1 of the CMS plan (Ember add-ins, section 16): what a visitor's page needs of Ember, and what an author's page adds.
// `benchmarks/display.mjs` measures both, the render of a page on Node with them.
lazy val editorDisplayProfile =
  Project(id = "ember-profile-display", base = file("benchmarks/profiles/display"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(emberDocumentJS, emberSectionJS, emberNoteJS, emberFieldJS)
    .settings(commonJsSettings)
    .settings(uiCoreSettings)
    .settings(domSettings)
    .settings(
      publish / skip := true,
      Compile / unmanagedSourceDirectories +=
        (LocalRootProject / baseDirectory).value / "benchmarks" / "profiles" / "page",
      Compile / fullLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "editor-profiles" / "display"
    )

lazy val editorDocumentProfile =
  Project(id = "ember-profile-document", base = file("benchmarks/profiles/document"))
    .enablePlugins(ScalaJSPlugin)
    .dependsOn(
      emberDocumentJS,
      emberSectionJS,
      emberNoteJS,
      emberFieldJS,
      emberDocumentControlJS,
      emberRibbonJS,
      emberBrowserHandlesJS,
      emberBrowserReviewJS,
      emberDocxJS
    )
    .settings(commonJsSettings)
    .settings(uiCoreSettings)
    .settings(domSettings)
    .settings(
      publish / skip := true,
      Compile / unmanagedSourceDirectories +=
        (LocalRootProject / baseDirectory).value / "benchmarks" / "profiles" / "page",
      Compile / fullLinkJS / scalaJSLinkerOutputDirectory :=
        (LocalRootProject / baseDirectory).value / "target" / "editor-profiles" / "document"
    )

lazy val editorTextProfile     = editorProfile("text")
lazy val editorMarkdownProfile = editorProfile("markdown")
lazy val editorStandardProfile = editorProfile("standard")

// OpenJFX, for the JavaFX modules below.
lazy val openJfxV = "25.0.5.1"

// Apache Lucene, for its Hunspell (ember-fx-spelling only).
lazy val luceneV = "10.6.1"

lazy val openJfxPlatform: String = {
  val os   = sys.props("os.name").toLowerCase(java.util.Locale.ROOT)
  val arch = sys.props("os.arch")
  val arm  = arch == "aarch64" || arch == "arm64"
  if (os.startsWith("windows")) if (arm) "win-aarch64" else "win"
  else if (os.startsWith("mac")) if (arm) "mac-aarch64" else "mac"
  else if (os.startsWith("linux")) if (arm) "linux-aarch64" else "linux"
  else sys.error(s"Unsupported OpenJFX platform: $os ($arch)")
}

// FX3 of docs/JAVAFX-PLAN.md: the JavaFX modules, JVM only.
//
// They depend on Scala EE UI's JavaFX module (`scala-ee-ui-javafx`, whose POM names the platform-neutral OpenJFX
// artifacts) and on OpenJFX's controls. The platform's native jars are `Provided` here: this build needs them to
// compile and test, an application brings its own platform's, as it does for Scala EE UI on JavaFX.
//
// Their lint: no Scala.js (`org.scalajs`, `scala.scalajs`, any `_sjs1` artifact), none of the browser modules of
// Ember or Scala EE UI, no HTML. Everything below them is a cross module, which bans `javafx` already.
lazy val fxForbiddenImports =
  Seq(
    "org.scalajs",
    "scala.scalajs",
    "com.anjunar.scalaee.ui.browser",
    "com.anjunar.scalaee.ui.html",
    "com.anjunar.scalaee.ui.ssr",
    "ember.editor.html",
    "ember.editor.standard"
  ) ++ forbiddenUpwardImports

lazy val fxForbiddenModules =
  Seq(
    "scalajs-ui",
    "scalajs-lexical",
    "scalajs-dom",
    "scalajs-library",
    "scala-ee-ui-browser",
    "scala-ee-ui-ssr",
    "_sjs1",
    "org.apache.lucene:"
  )

lazy val fxSettings = Seq(
  libraryDependencies ++= Seq(
    "com.anjunar" %% "scala-ee-ui-javafx" % scalaEeUiV,
    "org.openjfx"  % "javafx-controls"    % openJfxV
  ),
  libraryDependencies ++= Seq("javafx-base", "javafx-graphics", "javafx-controls").map(m =>
    ("org.openjfx" % m % openJfxV % Provided).classifier(openJfxPlatform)
  ),
  // The platform's native jars are this build's, not the users': kept out of the POM, as Scala EE UI does for its
  // JavaFX modules. OpenJFX's own POMs choose the platform's classes for an application. The test kit is not published,
  // so its test-scoped entry goes too.
  pomPostProcess := { (node: scala.xml.Node) =>
    new scala.xml.transform.RuleTransformer(new scala.xml.transform.RewriteRule {
      override def transform(n: scala.xml.Node): Seq[scala.xml.Node] = n match {
        case e: scala.xml.Elem
            if e.label == "dependency" && (e \ "groupId").text == "org.openjfx" && (e \ "classifier").text.nonEmpty =>
          Nil
        case e: scala.xml.Elem if e.label == "dependency" && (e \ "artifactId").text.startsWith("ember-fx-testkit") =>
          Nil
        case other => other
      }
    }).transform(node).head
  },
  // The suites start the JavaFX toolkit: never in the sbt server, and with a display only (they cancel without).
  Test / fork := true,
  // One suite after the other: two windows at once take the focus from each other, and with it every open popup.
  Test / testForkedParallel := false,
  Test / javaOptions += "--enable-native-access=ALL-UNNAMED"
)

// The JavaFX test runtime: a copy of the one in scala-ee-ui's JavaFX test sources (XR-FX1 of the plan is open). Not
// published; the FX suites use it as `test->compile`.
lazy val emberFxTestkit =
  Project(id = "ember-fx-testkit", base = file("ember-fx-testkit"))
    .settings(
      name           := "ember-fx-testkit",
      publish / skip := true,
      libraryDependencies += "org.scalatest" %% "scalatest" % "3.2.19"
    )
    .settings(fxSettings)

// The editor's view on JavaFX: the projection onto JavaFX nodes (`ember-view`'s algorithm), text blocks, the position
// map, caret and selection, the viewport cull, basic accessibility, and the Scala EE UI component. No node type but
// the root: those are `fx-standard`'s.
lazy val emberFx =
  Project(id = "ember-fx", base = file("ember-fx"))
    .dependsOn(
      emberCore.jvm(scalaV),
      emberView.jvm(scalaV),
      emberRichText.jvm(scalaV) % "test->compile",
      emberFxTestkit            % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx",
      moduleName  := "scala-ee-ui-ember-fx",
      description := "The Ember editor's document view on JavaFX with Scala EE UI."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-coreJVM",
          "ember-viewJVM",
          "ember-rich-textJVM",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules
      )
    )

// WL4: JavaFX's painter of `ember-decoration` (docs/WORD-LEVEL-PLAN.md, 5.8): `Path`s in the document view's overlay
// from the range, underline and strike-through shapes of its text flows.
lazy val emberFxDecoration =
  Project(id = "ember-fx-decoration", base = file("ember-fx-decoration"))
    .dependsOn(
      emberFx,
      emberCore.jvm(scalaV),
      emberDecoration.jvm(scalaV),
      emberFxStandard % "test->test",
      emberFxTestkit  % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-decoration",
      moduleName  := "scala-ee-ui-ember-fx-decoration",
      description := "Paints Ember decorations on JavaFX: paths over the text flows."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-coreJVM",
          "ember-decorationJVM",
          "ember-fx-standard",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules
      )
    )

// WL4: Hunspell dictionaries for the spelling SPI of `ember-decoration` (docs/WORD-LEVEL-PLAN.md, 5.8, Q-WL7), over
// the pure-Java `Hunspell` of Apache Lucene. JavaFX has no spell checker of its own. The only module with a
// third-party dependency: every other module keeps Lucene out (`forbiddenArtifacts`, `fxForbiddenModules`). It needs no
// JavaFX itself; its suites drive the JavaFX editor with it, so JavaFX is a test dependency here.
lazy val emberFxSpelling =
  Project(id = "ember-fx-spelling", base = file("ember-fx-spelling"))
    .dependsOn(
      emberDecoration.jvm(scalaV),
      emberFxDocumentControl % "test->compile",
      emberFxTestkit         % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-spelling",
      moduleName  := "scala-ee-ui-ember-fx-spelling",
      description := "Hunspell dictionaries for Ember's spell check on the JVM, over Apache Lucene's Hunspell.",
      libraryDependencies += "org.apache.lucene" % "lucene-analysis-common" % luceneV,
      libraryDependencies ++= Seq("javafx-base", "javafx-graphics", "javafx-controls").map(m =>
        ("org.openjfx" % m % openJfxV % Test).classifier(openJfxPlatform)
      ),
      pomPostProcess      := (emberFx / pomPostProcess).value,
      Test / fork         := true,
      Test / javaOptions += "--enable-native-access=ALL-UNNAMED"
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-decorationJVM",
          "ember-fx-document-control",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules,
        allowedModules = Seq("org.apache.lucene:")
      )
    )

// The JavaFX views of the standard nodes: paragraph, heading, quote, break, list, link, image, code block, table, and
// the standard marks' styles.
lazy val emberFxStandard =
  Project(id = "ember-fx-standard", base = file("ember-fx-standard"))
    .dependsOn(
      emberFx,
      emberCore.jvm(scalaV),
      emberRichText.jvm(scalaV),
      emberList.jvm(scalaV),
      emberLink.jvm(scalaV),
      emberImage.jvm(scalaV),
      emberCode.jvm(scalaV),
      emberTable.jvm(scalaV),
      emberFxTestkit % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-standard",
      moduleName  := "scala-ee-ui-ember-fx-standard",
      description := "JavaFX views of Ember's standard nodes."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-coreJVM",
          "ember-rich-textJVM",
          "ember-listJVM",
          "ember-linkJVM",
          "ember-imageJVM",
          "ember-codeJVM",
          "ember-tableJVM",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules
      )
    )

// WL2 of docs/WORD-LEVEL-PLAN.md: the Word profile on JavaFX, the twin of `ember-document` in the browser: text
// blocks with their resolved formatting and the emulations of section 8 of the plan.
lazy val emberFxDocument =
  Project(id = "ember-fx-document", base = file("ember-fx-document"))
    .dependsOn(
      emberFx,
      emberFxStandard,
      emberCore.jvm(scalaV),
      emberRichText.jvm(scalaV),
      emberFormat.jvm(scalaV),
      emberTable.jvm(scalaV),
      emberDocumentFormats.jvm(scalaV),
      emberFxTestkit % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-document",
      moduleName  := "scala-ee-ui-ember-fx-document",
      description := "JavaFX views of Ember's Word profile."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-fx-standard",
          "ember-coreJVM",
          "ember-rich-textJVM",
          "ember-formatJVM",
          "ember-tableJVM",
          "ember-document-formatsJVM",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules
      )
    )

// WL2: the editor of the Word profile on JavaFX, the twin of `ember-document-control`: the toolbar of `ember-actions`
// over the editable view of `ember-fx-document`. Its value is Ember JSON; it does not depend on a page module.
lazy val emberFxDocumentControl =
  Project(id = "ember-fx-document-control", base = file("ember-fx-document-control"))
    .dependsOn(
      emberFx,
      emberFxDocument,
      emberFxInput,
      emberFxToolbar,
      emberActions.jvm(scalaV),
      emberInputSupport.jvm(scalaV),
      emberDocumentFormats.jvm(scalaV),
      emberFxDecoration,
      emberDecoration.jvm(scalaV),
      emberSearch.jvm(scalaV),
      emberFxTestkit % "test->compile",
      emberFxPage    % "test->compile",
      emberPageActions.jvm(scalaV) % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-document-control",
      moduleName  := "scala-ee-ui-ember-fx-document-control",
      description := "The editor of Ember's Word profile on JavaFX, with Ember JSON as its value.",
      libraryDependencies += "com.anjunar" %% "scala-ee-ui-javafx-controls" % scalaEeUiV
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-fx-standard",
          "ember-fx-document",
          "ember-fx-input",
          "ember-fx-toolbar",
          "ember-actionsJVM",
          "ember-input-supportJVM",
          "ember-document-formatsJVM",
          "ember-fx-decoration",
          "ember-decorationJVM",
          "ember-searchJVM",
          "ember-fx-testkit",
          "ember-fx-page",
          "ember-page-actionsJVM"
        ),
        forbiddenImports = fxForbiddenImports.filterNot(name =>
          Set("ember.editor.input", "ember.editor.toolbar")(name)
        ),
        forbiddenModules = fxForbiddenModules
      )
    )

// WL8: the review in the JavaFX document editor, the twin of `ember-browser-review` (docs/WORD-LEVEL-PLAN.md, 5.9;
// D-WL202): the display, the change bars, the reviewing pane.
lazy val emberFxReview =
  Project(id = "ember-fx-review", base = file("ember-fx-review"))
    .dependsOn(
      emberFx,
      emberFxDecoration,
      emberFxDocumentControl,
      emberReview.jvm(scalaV),
      emberReviewActions.jvm(scalaV),
      emberDecoration.jvm(scalaV),
      emberActions.jvm(scalaV),
      emberFxTestkit % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-review",
      moduleName  := "scala-ee-ui-ember-fx-review",
      description := "Comments and tracked changes in the JavaFX document editor: the display, change bars, the reviewing pane."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-fx-decoration",
          "ember-fx-document-control",
          "ember-reviewJVM",
          "ember-review-actionsJVM",
          "ember-decorationJVM",
          "ember-actionsJVM",
          "ember-toolbar-coreJVM",
          "ember-coreJVM",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports.filterNot(name => Set("ember.editor.toolbar")(name)),
        forbiddenModules = fxForbiddenModules
      )
    )

// WL11 of docs/WORD-LEVEL-PLAN.md: the handles of pictures and tables in the JavaFX document editor, the twin of
// `ember-browser-handles`, over the headless `ember-handles`.
lazy val emberFxHandles =
  Project(id = "ember-fx-handles", base = file("ember-fx-handles"))
    .dependsOn(
      emberHandles.jvm(scalaV),
      emberFx,
      emberFxDocumentControl,
      emberFxPage,
      emberFxInput,
      emberActions.jvm(scalaV),
      emberToolbarCore.jvm(scalaV),
      emberTable.jvm(scalaV),
      emberImage.jvm(scalaV),
      emberLayout.jvm(scalaV),
      emberSection.jvm(scalaV),
      emberInput.jvm(scalaV),
      emberCore.jvm(scalaV),
      emberRichText.jvm(scalaV)      % "test->compile",
      emberFormat.jvm(scalaV)        % "test->compile",
      emberJson.jvm(scalaV)          % "test->compile",
      emberPageActions.jvm(scalaV)   % "test->compile",
      emberDocumentFormats.jvm(scalaV) % "test->compile",
      emberHistory.jvm(scalaV)       % "test->compile",
      emberFxTestkit                 % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-handles",
      moduleName  := "scala-ee-ui-ember-fx-handles",
      description := "The handles of pictures and tables in the JavaFX document editor: resize, turn, crop, drag, table handles, context menus."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-handlesJVM",
          "ember-fx",
          "ember-fx-document-control",
          "ember-fx-page",
          "ember-fx-input",
          "ember-actionsJVM",
          "ember-toolbar-coreJVM",
          "ember-tableJVM",
          "ember-imageJVM",
          "ember-layoutJVM",
          "ember-sectionJVM",
          "ember-inputJVM",
          "ember-coreJVM",
          "ember-rich-textJVM",
          "ember-formatJVM",
          "ember-page-actionsJVM",
          "ember-jsonJVM",
          "ember-document-formatsJVM",
          "ember-historyJVM",
          "ember-fx-testkit"
        ),
        // `ember.editor.toolbar` holds the toolbar items a context menu finds by id, `ember.editor.input` the chords
        // of the keys; both are the neutral cross modules, not the browser's.
        forbiddenImports = fxForbiddenImports.filterNot(name => Set("ember.editor.toolbar", "ember.editor.input")(name)),
        forbiddenModules = fxForbiddenModules
      )
    )

// RB3 of docs/RIBBON-PLAN.md: the ribbon on JavaFX, the twin of `ember-ribbon`: the classic ribbon over the headless
// `ember-ribbon-core`, in the place of an `FxDocumentEditor`'s toolbar.
lazy val emberFxRibbon =
  Project(id = "ember-fx-ribbon", base = file("ember-fx-ribbon"))
    .dependsOn(
      emberRibbonCore.jvm(scalaV),
      emberActions.jvm(scalaV),
      emberFxDocumentControl,
      emberFxInput,
      emberFxPage                      % "test->compile",
      emberFxReview                    % "test->compile",
      emberPageActions.jvm(scalaV)     % "test->compile",
      emberIcons.jvm(scalaV)           % "test->compile",
      // The fixture has every addition of the demos (WL10's among them).
      emberAutocorrect.jvm(scalaV)     % "test->compile",
      emberTemplates.jvm(scalaV)       % "test->compile",
      emberFxTestkit                   % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-ribbon",
      moduleName  := "scala-ee-ui-ember-fx-ribbon",
      description := "The ribbon of Ember's editors on JavaFX: tabs, groups that follow the width, popups, key tips."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-ribbon-coreJVM",
          "ember-actionsJVM",
          "ember-fx-document-control",
          "ember-fx-input",
          "ember-toolbar-coreJVM",
          "ember-coreJVM",
          "ember-inputJVM",
          "ember-fx",
          "ember-fx-page",
          "ember-fx-review",
          "ember-page-actionsJVM",
          "ember-iconsJVM",
          "ember-autocorrectJVM",
          "ember-templatesJVM",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports.filterNot(name =>
          Set("ember.editor.input", "ember.editor.toolbar")(name)
        ),
        forbiddenModules = fxForbiddenModules
      )
    )

// WL5: the page view on JavaFX, the twin of `ember-page`: `ember-layout`'s pages drawn with JavaFX's own layout, a
// paragraph across a page edge as mirrored flows, printing through `PrinterJob`. The controls do not depend on it
// (D-WL77): an application that wants pages hands its views to the editor.
lazy val emberFxPage =
  Project(id = "ember-fx-page", base = file("ember-fx-page"))
    .dependsOn(
      emberFx,
      emberFxDocument,
      emberCore.jvm(scalaV),
      emberRichText.jvm(scalaV),
      emberFormat.jvm(scalaV),
      emberSection.jvm(scalaV),
      emberNote.jvm(scalaV),
      emberField.jvm(scalaV),
      emberImage.jvm(scalaV),
      emberLayout.jvm(scalaV),
      emberDocumentFormats.jvm(scalaV),
      emberFxInput               % "test->compile",
      emberHistory.jvm(scalaV)   % "test->compile",
      emberClipboardCore.jvm(scalaV) % "test->compile",
      emberList.jvm(scalaV)      % "test->compile",
      emberTable.jvm(scalaV)     % "test->compile",
      emberMerge.jvm(scalaV)     % "test->compile",
      emberFxTestkit             % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-page",
      moduleName  := "scala-ee-ui-ember-fx-page",
      description := "The page view of Ember's Word profile on JavaFX: pages, page edges across paragraphs, printing."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-coreJVM",
          "ember-rich-textJVM",
          "ember-formatJVM",
          "ember-sectionJVM",
          "ember-noteJVM",
          "ember-fieldJVM",
          "ember-imageJVM",
          "ember-layoutJVM",
          "ember-document-formatsJVM",
          "ember-fx-document",
          "ember-fx-input",
          "ember-historyJVM",
          "ember-clipboard-coreJVM",
          "ember-listJVM",
          "ember-tableJVM",
          "ember-mergeJVM",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules
      )
    )

/** The JavaFX modules, aggregated by the root and named by the JVM aliases. */
// FX4 of docs/JAVAFX-PLAN.md: keyboard, mouse, input methods, clipboard and drag and drop for the JavaFX view, over
// the same binding tables as the browser (`ember-input-support`) and the platform-neutral clipboard.
lazy val emberFxInput =
  Project(id = "ember-fx-input", base = file("ember-fx-input"))
    .dependsOn(
      emberFx,
      emberCore.jvm(scalaV),
      emberRichText.jvm(scalaV),
      emberHistory.jvm(scalaV),
      emberInput.jvm(scalaV),
      emberInputSupport.jvm(scalaV),
      emberClipboardCore.jvm(scalaV),
      emberFxStandard           % "test->compile",
      emberStandardFormats.jvm(scalaV) % "test->compile",
      emberList.jvm(scalaV)     % "test->compile",
      emberLink.jvm(scalaV)     % "test->compile",
      emberImage.jvm(scalaV)    % "test->compile",
      emberCode.jvm(scalaV)     % "test->compile",
      emberTable.jvm(scalaV)    % "test->compile",
      emberJson.jvm(scalaV)     % "test->compile",
      emberHtml.jvm(scalaV)     % "test->compile",
      emberFxTestkit            % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-input",
      moduleName  := "scala-ee-ui-ember-fx-input",
      description := "Keyboard, mouse, input methods, clipboard and drag and drop for Ember's JavaFX view."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-coreJVM",
          "ember-rich-textJVM",
          "ember-historyJVM",
          "ember-inputJVM",
          "ember-input-supportJVM",
          "ember-clipboard-coreJVM",
          "ember-fx-standard",
          "ember-standard-formatsJVM",
          "ember-listJVM",
          "ember-linkJVM",
          "ember-imageJVM",
          "ember-codeJVM",
          "ember-tableJVM",
          "ember-jsonJVM",
          "ember-htmlJVM",
          "ember-fx-testkit"
        ),
        // `ember.editor.input` holds `ember-input`'s intents and chords, which this module reads, and
        // `ember.editor.standard` is also the package of `ember-standard-formats`, whose codecs the tests use; the DOM
        // module of that package is kept out by the allowed projects above. `ember.editor.browser` is forbidden.
        forbiddenImports =
          fxForbiddenImports.filterNot(name => name == "ember.editor.input" || name == "ember.editor.standard"),
        forbiddenModules = fxForbiddenModules
      )
    )

// FX5: the command toolbar and the editor dialogs on Scala EE UI's JavaFX controls, over the browser's toolbar model
// (`ember-toolbar-core`).
lazy val emberFxToolbar =
  Project(id = "ember-fx-toolbar", base = file("ember-fx-toolbar"))
    .dependsOn(
      emberCore.jvm(scalaV),
      emberLink.jvm(scalaV),
      emberToolbarCore.jvm(scalaV),
      emberHistory.jvm(scalaV) % "test->compile",
      emberFxTestkit           % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-toolbar",
      moduleName  := "scala-ee-ui-ember-fx-toolbar",
      description := "Ember's command toolbar and editor dialogs on JavaFX with Scala EE UI.",
      libraryDependencies += "com.anjunar" %% "scala-ee-ui-javafx-controls" % scalaEeUiV
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-coreJVM",
          "ember-linkJVM",
          "ember-toolbar-coreJVM",
          "ember-historyJVM",
          "ember-fx-testkit"
        ),
        // `ember.editor.toolbar` is also the package of `ember-toolbar-core`; the DOM toolbar is kept out by the
        // allowed projects above.
        forbiddenImports = fxForbiddenImports.filterNot(_ == "ember.editor.toolbar"),
        forbiddenModules = fxForbiddenModules
      )
    )

// FX5: the editor as a form control of Scala EE UI on JavaFX, Markdown as its value: `ember-control`'s counterpart,
// on the same dialect, commands and messages (`ember-control-core`).
lazy val emberFxControl =
  Project(id = "ember-fx-control", base = file("ember-fx-control"))
    // The suites' form model is marked @reflect; the plug-in lists the described classes of the test program.
    .enablePlugins(ScalaEeReflectionPlugin)
    .dependsOn(
      emberFx,
      emberFxStandard,
      emberFxInput,
      emberFxToolbar,
      emberControlCore.jvm(scalaV),
      emberInputSupport.jvm(scalaV),
      emberStandardFormats.jvm(scalaV),
      emberFxTestkit % "test->compile"
    )
    .settings(
      name            := "scala-ee-ui-ember-fx-control",
      moduleName      := "scala-ee-ui-ember-fx-control",
      reflectionScope := ReflectionScope.Annotated,
      description     := "The Ember editor as a form control of Scala EE UI on JavaFX, with Markdown as its value.",
      libraryDependencies ++= Seq(
        "com.anjunar" %% "scala-ee-ui-forms"           % scalaEeUiV,
        "com.anjunar" %% "scala-ee-ui-javafx-controls" % scalaEeUiV
      )
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-fx",
          "ember-fx-standard",
          "ember-fx-input",
          "ember-fx-toolbar",
          "ember-control-coreJVM",
          "ember-input-supportJVM",
          "ember-standard-formatsJVM",
          "ember-fx-testkit"
        ),
        // `ember-input`'s package, and the packages that are also those of cross modules: `ember-forms-core`,
        // `ember-toolbar-core`, `ember-control-core` and `ember-standard-formats`. The DOM modules of those packages
        // are kept out by the allowed projects above; `ember.editor.browser` is forbidden.
        forbiddenImports = fxForbiddenImports.filterNot(name =>
          Set(
            "ember.editor.input",
            "ember.editor.forms",
            "ember.editor.toolbar",
            "ember.editor.control",
            "ember.editor.standard"
          )(name)
        ),
        forbiddenModules = fxForbiddenModules
      )
    )

// FX6: the runnable JavaFX demo, not published: `sbt ember-fx-demo/run`. An application, so it brings OpenJFX's native
// jars of this platform at run time, which the libraries leave to their users.
// Add-ins in the JavaFX document editor: their parts as placeholders, or with a view of their own.
lazy val emberFxAddin =
  Project(id = "ember-fx-addin", base = file("ember-fx-addin"))
    .dependsOn(
      emberAddin.jvm(scalaV),
      emberFx,
      emberFxDocumentControl,
      emberDocumentFormats.jvm(scalaV),
      emberCore.jvm(scalaV),
      emberActions.jvm(scalaV)  % "test->compile",
      emberRichText.jvm(scalaV) % "test->compile",
      emberHistory.jvm(scalaV)  % "test->compile",
      emberJson.jvm(scalaV)     % "test->compile",
      emberFxPage               % "test->compile",
      emberFxTestkit            % "test->compile"
    )
    .settings(
      name        := "scala-ee-ui-ember-fx-addin",
      moduleName  := "scala-ee-ui-ember-fx-addin",
      description := "The parts of add-ins in Ember's JavaFX document editor."
    )
    .settings(testSettings)
    .settings(publishSettings)
    .settings(fxSettings)
    .settings(
      boundarySettings(
        allowedProjects = Seq(
          "ember-addinJVM",
          "ember-fx",
          "ember-fx-document-control",
          "ember-document-formatsJVM",
          "ember-coreJVM",
          "ember-actionsJVM",
          "ember-rich-textJVM",
          "ember-historyJVM",
          "ember-jsonJVM",
          "ember-fx-page",
          "ember-fx-testkit"
        ),
        forbiddenImports = fxForbiddenImports,
        forbiddenModules = fxForbiddenModules
      )
    )

lazy val emberFxDemo =
  Project(id = "ember-fx-demo", base = file("ember-fx-demo"))
    // The demo's model is marked @reflect; the plug-in describes it for the form.
    .enablePlugins(ScalaEeReflectionPlugin)
    .dependsOn(
      emberFxControl,
      // The Word editor's tab (D-WL123), with the review (WL8).
      emberFxDocumentControl,
      emberFxPage,
      emberPageActions.jvm(scalaV),
      emberFxReview,
      // The handles of pictures and tables (WL11).
      emberFxHandles,
      // The ribbon over it, with its drawings, and the File tab's DOCX.
      emberFxRibbon,
      emberRibbonCore.jvm(scalaV),
      emberIcons.jvm(scalaV),
      emberDocx.jvm(scalaV),
      emberAutocorrect.jvm(scalaV),
      emberTemplates.jvm(scalaV),
      // The example add-in, which the browser demo has too.
      emberAddin.jvm(scalaV),
      emberFxAddin,
      emberFxTestkit % "test->compile"
    )
    .settings(
      name                      := "ember-fx-demo",
      publish / skip            := true,
      reflectionScope           := ReflectionScope.Annotated,
      // The Word sample, which the browser demo compiles too (D-WL123).
      Compile / unmanagedSourceDirectories += (LocalRootProject / baseDirectory).value / "ember-demo" / "shared" / "scala-3",
      Compile / run / mainClass := Some("ember.editor.fxdemo.FxDemo"),
      run / fork                := true,
      run / javaOptions += "--enable-native-access=ALL-UNNAMED",
      libraryDependencies ++= Seq("javafx-base", "javafx-graphics", "javafx-controls").map(m =>
        ("org.openjfx" % m % openJfxV).classifier(openJfxPlatform)
      )
    )
    .settings(testSettings)
    .settings(fxSettings)

lazy val fxModules =
  Seq(
    emberFxTestkit,
    emberFx,
    emberFxStandard,
    emberFxDecoration,
    emberFxDocument,
    emberFxInput,
    emberFxToolbar,
    emberFxControl,
    emberFxDocumentControl,
    emberFxSpelling,
    emberFxPage,
    emberFxReview,
    emberFxHandles,
    emberFxAddin,
    emberFxRibbon,
    emberFxDemo
  )

// Both rows of every cross module, then the Scala.js-only modules. `Test/testOnly *` and
// `publishLocal` from here cover both platforms.
lazy val root = Project(id = "ember-root", base = file("."))
  .aggregate(
    ((crossModules ++ viewModules).flatMap(_.projectRefs) ++ Seq[ProjectReference](
      editorTextProfile,
      editorMarkdownProfile,
      editorStandardProfile,
      editorDisplayProfile,
      editorDocumentProfile,
      emberIslandClient,
      emberControlClient,
      emberIntegration,
      emberDemo
    ) ++ fxModules.map(m => m: ProjectReference))*
  )
  .settings(
    name           := "scala-ee-ui-ember",
    publish / skip := true,
    // The JVM rows alone (FX0), e.g. `sbt --server testJVM`.
    addCommandAlias(
      "testJVM",
      (jvmRows ++ fxModules.map(_.id)).map(id => s"$id/Test/testOnly *").mkString(";", ";", "")
    ),
    addCommandAlias(
      "publishLocalJVM",
      (jvmRows ++ Seq(
        emberFx.id,
        emberFxStandard.id,
        emberFxDecoration.id,
        emberFxDocument.id,
        emberFxInput.id,
        emberFxToolbar.id,
        emberFxControl.id,
        emberFxDocumentControl.id,
        emberFxSpelling.id,
        emberFxPage.id,
        emberFxReview.id,
        emberFxHandles.id,
        emberFxAddin.id,
        emberFxRibbon.id
      ))
        .map(_ + "/publishLocal")
        .mkString(";", ";", "")
    )
  )
