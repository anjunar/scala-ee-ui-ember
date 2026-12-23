package ember.editor.control.client

import com.anjunar.scalaee.property.{Property, Subscription}
import com.anjunar.scalaee.ui.browser.{IslandElement, UiBrowser}
import com.anjunar.scalaee.ui.component.Runtime
import com.anjunar.scalaee.ui.i18n.{I18nLocale, I18nRuntime}
import ember.editor.control.*
import ember.editor.control.EditorIsland.View
import org.scalajs.dom

import scala.scalajs.js

/** The editor in the element that an `Editor` has beside its text area (docs/MARKDOWN-ISLAND.md):
  * the same control once more, in the browser and set up as the page has said, over the Markdown
  * that is the element's value.
  */
final class MarkdownIsland private (island: IslandElement):
  import EditorIsland as Names

  private val label        = island.property(Names.Label, "")
  private val hint         = island.property(Names.Hint, "")
  private val isLocked     = island.property("readOnly", false)
  private val isSource     = island.property(Names.Source, false)
  private val language     = island.property(Names.Language, "")
  private val viewSelector = island.property(Names.ViewSelector, false)
  private val toolbar      = island.property(Names.Toolbar, "")
  private val pictures     = island.property(Names.Pictures, "")
  private val addresses    = island.property(Names.PictureAddresses, "")
  private val words        = island.property(Names.Words, "")
  private val plugins      = island.property(Names.Plugins, "")

  private val locale = language.map(code => I18nLocale(if code.isEmpty then "en" else code))

  private var open      = Option.empty[MarkdownBox]
  private var place     = Option.empty[AuthorsPlace]
  private var isStale   = false
  private var isLooking = false
  private var isWaiting = false
  private var isGone    = false

  // What the page has: it is not told that again, for its answer may be on the way and be another.
  private var pagesText    = ""
  private var pagesView    = View.Text
  private var pagesUploads = MediaUploadStatus()

  // The page's value makes the first editor, and that one begins where the author was.
  island.view(() => open.map(_.place).orElse(place).fold("")(_.write)) { said =>
    val before = AuthorsPlace.read(said)
    open match
      case None      => place = before
      case Some(box) => before.foreach(box.goTo)
  }
  island.field(() => open.fold("")(_.editor.valueProperty.get)) { text =>
    pagesText = text
    if open.isEmpty then begin() else open.foreach(_.editor.valueProperty.set(text))
  }
  Vector(viewSelector, toolbar, pictures, addresses, words, plugins).foreach(property =>
    island.own(property.onChange((_, _) => renew()))
  )
  Vector(isLocked, isSource).foreach(property => island.own(property.onChange((_, _) => look())))
  island.onFocus(open.foreach(_.focus()))
  island.own(Subscription.onClose {
    isGone = true
    close()
  })

  /** What the page has the author look at. */
  private def wanted: View =
    if isLocked.get then View.Reading else if isSource.get then View.Source else View.Text

  /** Goes on when the page has said all that it had to say at once. */
  private def soon(next: => Unit): Unit =
    val task: js.Function0[Unit] = () => next
    js.Dynamic.global.queueMicrotask(task): Unit

  private def look(): Unit = if !isLooking then
    isLooking = true
    soon {
      isLooking = false
      open.foreach { box =>
        pagesView = wanted
        box.lookAt(wanted)
      }
    }

  /** Another editor, with the text as it is now. */
  private def renew(): Unit = if !isStale then
    isStale = true
    soon {
      isStale = false
      if !isGone then
        if open.isEmpty then begin()
        else
          val hadFocus = island.element.contains(dom.document.activeElement)
          val text     = held
          place = open.map(_.place)
          close()
          make(text)
          if hadFocus then open.foreach(_.focus())
    }

  private def held: String = island.element.asInstanceOf[js.Dynamic].value.asInstanceOf[String]

  /** The page's text area, in which an author may have begun before the program was there. */
  private def area: Option[dom.HTMLTextAreaElement] =
    Option(island.element.nextElementSibling)
      .flatMap(beside => Option(beside.querySelector("textarea")))
      .collect { case area: dom.HTMLTextAreaElement => area }

  /** Takes the place of the text area, but not from under the author's fingers. Before the page has
    * said what editor this is there is none: a page on a server may still sleep.
    */
  private def begin(): Unit = if plugins.get.nonEmpty && !isWaiting then
    area.filter(_ == dom.document.activeElement) match
      case Some(busy) if busy.value.nonEmpty =>
        isWaiting = true
        val left: js.Function1[dom.Event, Unit] = _ =>
          isWaiting = false
          if !isGone && open.isEmpty then make(busy.value)
        busy.addEventListener("blur", left, new dom.EventListenerOptions { once = true })
      case found =>
        make(held)
        if found.nonEmpty then open.foreach(_.focus())

  private def make(text: String): Unit =
    val runtime = I18nRuntime(
      // The control follows another language by itself.
      Property(locale.get),
      EditorWords.read(words.get, locale.get)
    )
    val view = if viewSelector.get then place.fold(wanted)(_.view) else wanted
    val box  = UiBrowser.render(island.element, UiBrowser.environment(runtime))(
      new MarkdownBox(
        MarkdownBox.Setup(
          text = text,
          view = view,
          place = place,
          plugins = plugins.get.split(' ').toVector,
          toolbar = EditorToolbarMode.values
            .find(_.toString == toolbar.get)
            .getOrElse(EditorToolbarMode.Ribbon),
          viewSelector = viewSelector.get,
          uploader = Option.when(pictures.get.nonEmpty)(new PostedPictures(pictures.get, runtime)),
          pictures =
            if addresses.get.isEmpty then MediaUrlPolicy.internal
            else MediaUrlPolicy.matching(addresses.get)
        ),
        label,
        hint,
        tell
      )
    )
    place = None
    open = Some(box)
    box.own(locale.onChange((_, next) => runtime.setLocale(next)))
    box.own(box.editor.valueProperty.onChange((_, text) => tellText(text)))
    // Both together are the view, and one changes after the other.
    Vector(box.editor.editableProperty, box.editor.markdownModeProperty).foreach(property =>
      box.own(property.onChange((_, _) => soon(tellView())))
    )
    // The author had another one, or the text is one the editor has only as Markdown.
    pagesView = wanted
    tellView()

  private def tellText(text: String): Unit = if text != pagesText then
    pagesText = text
    island.changed()

  private def tellView(): Unit = open.map(_.view).filter(_ != pagesView).foreach { view =>
    pagesView = view
    island.tell(Names.LooksAt, view.key)
  }

  private def tell(uploads: MediaUploadStatus): Unit = if uploads != pagesUploads then
    pagesUploads = uploads
    island.tell(Names.Uploads, Names.write(uploads))

  private def close(): Unit =
    open.foreach(Runtime.unmount(_))
    open = None
    // What was on its way does not arrive any more.
    if !isGone then tell(MediaUploadStatus())

object MarkdownIsland:

  /** Fills the editors of the document, those there are and those there will be. */
  def define(): Unit = IslandElement.define(EditorIsland.TagName)(new MarkdownIsland(_): Unit)
