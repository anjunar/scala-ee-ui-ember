# scala-ee-ui-ember-addin-cdi

The add-ins of an application as beans of [Scala EE CDI](https://github.com/anjunar/scala-ee-cdi). A module declares
its add-in as a bean and nothing else; there is no list to keep. This is the only module of Ember that knows a
container. Without one, `AddInRegistry.of` and `BrowserAddIns.of` take the add-ins directly.

| | |
| --- | --- |
| sbt ID | `ember-addin-cdi` (JVM row `ember-addin-cdiJVM`) |
| Artifact | `com.anjunar:scala-ee-ui-ember-addin-cdi` |
| Platforms | Scala.js (`_sjs1_3`) and JVM (`_3`) |
| Scala package | `ember.editor.addincdi` |
| Production dependencies | `scala-ee-ui-ember-addin`, `scala-ee-ui-ember-browser-addin`, `scala-ee-cdi-api` |

## Overview

| Injected | Made of | Platforms |
| --- | --- | --- |
| `AddInRegistry` | every bean that is an `AddIn` | JVM and Scala.js |
| `BrowserAddIns` | every bean that is a `BrowserAddIn`, and the `AddInFilter` bean if there is one | JVM (from 3.8 on) and Scala.js |

Both are there once per container, in the order of the add-ins' ids. Add-ins that do not fit together, such as two
with a part of the same key, stop the container when it starts, so a test of the application finds them.

An `AddInFilter` in the application's scope may ask beans of the request, such as the features the request's site has
switched on: the filter is asked each time a part is shown, never kept. Without such a bean everything is offered.

## Example

```scala
// The shop's module: its add-in in the browser is a bean with what its views need.
@ApplicationScoped
class ShopBrowserAddIn(products: ProductViews) extends BrowserAddIn:
  def addIn = ShopAddIn
  def views = Vector(ProductListView(products))

// The application.
class Page(addIns: BrowserAddIns):
  val profile = new DocumentProfile(additions = Vector(addIns.profile))
```

The modules that declare beans and the application use Scala EE CDI's sbt plug-in, as its README shows. `def` instead
of `val` in a bean of a normal scope lets the container make a proxy of the class.

Available from 3.6.0:

```scala
libraryDependencies += "com.anjunar" %%% "scala-ee-ui-ember-addin-cdi" % "3.8.0"
```
