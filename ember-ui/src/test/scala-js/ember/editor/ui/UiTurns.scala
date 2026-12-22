package ember.editor.ui

import org.scalatest.TestSuite

/** A suite whose tests mount views and change them: each test is one turn of the UI thread. A
  * JavaScript engine gives it anyway; on the JVM the test takes it (see `scala-jvm`).
  */
trait UiTurns extends TestSuite
