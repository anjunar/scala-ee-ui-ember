package ember.editor.ui

import com.anjunar.scalaee.ui.browser.UiBrowser
import org.scalatest.{Outcome, TestSuite}

/** A suite whose tests mount views and change them: each test is one turn of the UI thread, and the
  * trees it mounts belong to that turn (Scala EE UI, 12.5).
  */
trait UiTurns extends TestSuite:
  private val dispatcher = UiBrowser.environment().dispatcher

  override def withFixture(test: NoArgTest): Outcome =
    dispatcher.turn(super.withFixture(test))
