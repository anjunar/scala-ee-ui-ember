package ember.editor.control

import com.anjunar.scalaee.ui.browser.testkit.TestElement

import scala.scalajs.js.Dynamic.literal

/** What the browser tells the page, as a page in the same browser hears of it. */
private[control] object IslandEvent {

  def fire(element: TestElement, name: String, holds: String, said: String = ""): Unit = {
    val target = literal(value = holds)
    val _      = element.fire(name, literal(target = target, currentTarget = target, detail = said))
  }
}
