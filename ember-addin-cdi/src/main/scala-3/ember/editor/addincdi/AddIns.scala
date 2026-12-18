package ember.editor.addincdi

import com.anjunar.scalaee.cdi.event.{Observes, Startup}
import com.anjunar.scalaee.cdi.inject.{Instance, Produces, Singleton}
import ember.editor.addin.{AddIn, AddInFilter, AddInRegistry}

/** The add-ins of a deployment: every bean that is an [[AddIn]]. A module declares its add-in as a
  * bean and nothing else, and an application injects the [[AddInRegistry]].
  *
  * Add-ins that do not fit together, such as two with a part of the same key, fail when the
  * container starts.
  */
@Singleton object AddIns:

  @Produces
  @Singleton
  def registry(found: Instance[AddIn]): AddInRegistry =
    AddInRegistry.of(found.iterator.toVector.sortBy(_.manifest.id.value))

  def started(@Observes event: Startup, registry: AddInRegistry): Unit = ()

  /** The filter an application declares as a bean, or else the one that offers everything. A filter
    * in a scope is asked through its proxy, so that it may answer for the request it is asked in.
    */
  private[addincdi] def filterOf(declared: Instance[AddInFilter]): AddInFilter =
    if declared.isUnsatisfied then AddInFilter.all else declared.get
