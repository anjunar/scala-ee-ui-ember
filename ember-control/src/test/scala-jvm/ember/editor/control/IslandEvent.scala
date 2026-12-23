package ember.editor.control

import com.anjunar.scalaee.ui.browser.UiEvent
import com.anjunar.scalaee.ui.browser.testkit.TestElement

import scala.collection.mutable

/** What the browser tells the page, as a page on a server hears of it. */
private[control] object IslandEvent {

  // The test nodes take an event's value and detail from a native event, and here is no browser to
  // make one. So their listeners get an event that says both itself, as Scala EE Remote's do.
  private val listeners = {
    val field = classOf[TestElement].getDeclaredFields.find(_.getName.endsWith("listeners")).get
    field.setAccessible(true)
    field
  }

  def fire(element: TestElement, name: String, holds: String, said: String = ""): Unit = {
    val event = new UiEvent {
      def raw: Any                = null
      def preventDefault(): Unit  = ()
      def stopPropagation(): Unit = ()
      override def value: String  = holds
      override def detail: String = said
    }
    listeners
      .get(element)
      .asInstanceOf[mutable.Map[String, mutable.Buffer[UiEvent => Unit]]]
      .get(name)
      .toVector
      .flatten
      .foreach(_(event))
  }
}
