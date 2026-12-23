// Ember 3.7.0 as it was published, for what an application of that release has stored and shows, and for whether it reads
// what is stored today (docs/MIGRATION-3.8.md). A build of its own: nothing of the editor's build depends on it.
//
//   sbt write/fastLinkJS                                    in this directory
//   node target/write/main.js                               writes ember-island/src/test/.../Ember37.scala
//   node target/write/main.js read page.json other.json     says whether 3.7.0 reads these documents, and how it writes them
import org.scalajs.linker.interface.ModuleKind

lazy val write = project
  .in(file("."))
  .enablePlugins(ScalaJSPlugin)
  .settings(
    scalaVersion := "3.9.0",
    libraryDependencies ++= Seq("document", "web", "sdt", "field", "addin", "browser-addin").map(module =>
      "com.anjunar" %% s"scala-ee-ui-ember-$module" % "3.7.0"
    ),
    Compile / unmanagedSources += baseDirectory.value.getParentFile.getParentFile / "ember-island" / "src" / "test" / "scala-3" / "ember" / "editor" / "island" / "EveryPage.scala",
    scalaJSUseMainModuleInitializer := true,
    scalaJSLinkerConfig ~= (_.withModuleKind(ModuleKind.CommonJSModule)),
    Compile / fastLinkJS / scalaJSLinkerOutputDirectory := baseDirectory.value / "target" / "write"
  )
