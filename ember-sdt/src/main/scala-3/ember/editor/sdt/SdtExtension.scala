package ember.editor.sdt

import ember.editor.core.*
import ember.editor.richtext.RichText

/** The regions' nodes for a schema: what it takes to read, compose and show a page. With a source
  * of node ids it is also what an editor needs: the commands of [[RegionCommands]] and the rules
  * that keep a page one while it is edited, so that [[Regions.split]] takes it apart again.
  */
final class SdtExtension private (
    generator: Option[NodeIdGenerator],
    blocks: PageBlocks
) extends Extension:

  val id: ExtensionId = SdtExtension.id

  override val dependsOn: Vector[ExtensionId] = Vector(ExtensionId("ember.rich-text"))

  override def contribute: ExtensionContributions =
    val nodes = ExtensionContributions(
      nodeTypes = Vector(
        RegionBlockNode,
        RegionInlineNode,
        RegionRestNode,
        HiddenRegionsNode,
        ComposedNode
      ),
      properties = Vector(DeviceBlock)
    )
    generator.fold(nodes)(ids =>
      nodes.copy(
        fields = Vector(ReturnedRegions),
        transforms = Vector(new PageRules(ids, blocks)),
        commands = Vector(
          CommandRegistration(RegionCommands.Insert)((scope, _) =>
            RegionEditing.insert(scope, ids)
          ),
          CommandRegistration(RegionCommands.Place)(RegionEditing.place(_, _, ids)),
          CommandRegistration(RegionCommands.Move)(RegionEditing.shift(_, _)),
          CommandRegistration(RegionCommands.Release)(RegionEditing.release(_, _, ids)),
          CommandRegistration(RegionCommands.Hide)(RegionEditing.hide(_, _)),
          CommandRegistration(RegionCommands.Split)((scope, _) => RegionEditing.split(scope, ids)),
          CommandRegistration(RegionCommands.Join)((scope, _) => RegionEditing.join(scope)),
          CommandRegistration(RegionCommands.Delete)(RegionEditing.delete(_, _)),
          CommandRegistration(RegionCommands.ToDevice)(RegionEditing.toDevice(_, _)),
          CommandRegistration(RegionCommands.ToContent)(RegionEditing.toContent(_, _, ids)),
          CommandRegistration(
            RichText.DeleteBackward,
            CommandPriority.High,
            (scope, _) => RegionEditing.leaveBlank(scope, backward = true)
          ),
          CommandRegistration(
            RichText.DeleteForward,
            CommandPriority.High,
            (scope, _) => RegionEditing.leaveBlank(scope, backward = false)
          ),
          CommandRegistration(RegionCommands.Settle) { (scope, _) =>
            new Settling(scope, ids, blocks = blocks).run()
            CommandResult.Handled
          }
        )
      )
    )

object SdtExtension:

  val id: ExtensionId = ExtensionId("ember.sdt")

  /** For a reader, or for a program that composes and splits. */
  def apply(): SdtExtension = new SdtExtension(None, PageBlocks.none)

  /** For an editor. */
  def apply(generator: NodeIdGenerator): SdtExtension = apply(generator, PageBlocks.none)

  /** For an editor of pages with more than text on them. */
  def apply(generator: NodeIdGenerator, blocks: PageBlocks): SdtExtension =
    new SdtExtension(Some(generator), blocks)
