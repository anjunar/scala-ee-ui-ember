package ember.editor.sdt

import ember.editor.core.*

/** The regions' nodes for a schema: what it takes to read, compose and show a page. */
final class SdtExtension private () extends Extension:

  val id: ExtensionId = SdtExtension.id

  override val dependsOn: Vector[ExtensionId] = Vector(ExtensionId("ember.rich-text"))

  override def contribute: ExtensionContributions =
    ExtensionContributions(
      nodeTypes = Vector(
        RegionBlockNode,
        RegionInlineNode,
        RegionRestNode,
        HiddenRegionsNode,
        ComposedNode
      )
    )

object SdtExtension:

  val id: ExtensionId = ExtensionId("ember.sdt")

  def apply(): SdtExtension = new SdtExtension()
