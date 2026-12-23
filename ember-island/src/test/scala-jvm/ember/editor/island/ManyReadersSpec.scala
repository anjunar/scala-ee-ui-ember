package ember.editor.island

import ember.editor.document.DocumentViews
import ember.editor.ui.DocumentView
import org.scalatest.funsuite.AnyFunSuite
import org.scalatest.matchers.should.Matchers

import java.util.concurrent.{Callable, Executors, TimeUnit}

/** A server draws the pages of many readers at once, with one [[PageDocuments]] for all of them. */
final class ManyReadersSpec extends AnyFunSuite with Matchers:

  private val Readers = 8
  private val Rounds  = 25

  test("pages that are drawn at the same moment are each drawn as they are alone") {
    val documents = PageDocuments(PageFormat(), EveryPage.addIns.profile, EveryPage.pictures)
    val views     = DocumentViews.of(documents.profile)
    val pages     = EveryPage.all(documents.schema)
    val threads   = Executors.newFixedThreadPool(Readers)
    try
      // Each reader goes round the pages from another one on, so that the pages meet in every way.
      val drawn = (0 until Readers).map { reader =>
        threads.submit(
          (
              () =>
                for
                  round <- 0 until Rounds * pages.size
                  (name, document) = pages((reader + round) % pages.size)
                  if DocumentView.renderToHtml(document, views) != Ember37.all(name)._2
                yield name
          ): Callable[Seq[String]]
        )
      }
      drawn.flatMap(_.get(1, TimeUnit.MINUTES)).toSet shouldBe empty
    finally threads.shutdownNow()
  }
