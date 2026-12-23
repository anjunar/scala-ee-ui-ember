package ember.editor.addincdi

import com.anjunar.scalaee.cdi.event.{Observes, Startup}
import com.anjunar.scalaee.cdi.inject.{Instance, Produces, Singleton}
import ember.editor.addin.AddInFilter
import ember.editor.browseraddin.{BrowserAddIn, BrowserAddIns}

/** The add-ins of a deployment in the browser, and in a program that renders its pages: every bean
  * that is a [[BrowserAddIn]]. An application injects [[BrowserAddIns]]; its `registry` holds the
  * add-ins they show.
  *
  * An [[AddInFilter]] that is a bean says which parts the application offers. One in the request's
  * scope is asked anew in each request.
  */
@Singleton object PageAddIns:

  @Produces
  @Singleton
  def addIns(found: Instance[BrowserAddIn], filter: Instance[AddInFilter]): BrowserAddIns =
    BrowserAddIns.of(
      found.iterator.toVector.sortBy(_.addIn.manifest.id.value),
      AddIns.filterOf(filter)
    )

  def started(@Observes event: Startup, addIns: BrowserAddIns): Unit = ()
