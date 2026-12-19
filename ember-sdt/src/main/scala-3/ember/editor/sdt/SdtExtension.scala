package ember.editor.sdt

import ember.editor.core.*

/** The regions' nodes for a schema: what it takes to read, compose and show a page. With a source
  * of node ids it is also what an editor needs: the commands of [[RegionCommands]] and the rules
  * that keep a page one while it is edited, so that [[Regions.split]] takes it apart again.
  */
final class SdtExtension private (
    generator: Option[NodeIdGenerator],
    standsAlone: EditorNode => Boolean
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
      )
    )
    generator.fold(nodes)(ids =>
      nodes.copy(
        fields = Vector(ReturnedRegions),
        transforms = Vector(new PageRules(ids, standsAlone)),
        commands = Vector(
          CommandRegistration(RegionCommands.Insert)((scope, _) =>
            RegionEditing.insert(scope, ids)
          ),
          CommandRegistration(RegionCommands.Place)(RegionEditing.place(_, _, ids)),
          CommandRegistration(RegionCommands.Release)(RegionEditing.release(_, _, ids)),
          CommandRegistration(RegionCommands.Hide)(RegionEditing.hide(_, _)),
          CommandRegistration(RegionCommands.Split)((scope, _) => RegionEditing.split(scope, ids)),
          CommandRegistration(RegionCommands.Join)((scope, _) => RegionEditing.join(scope)),
          CommandRegistration(RegionCommands.Delete)(RegionEditing.delete(_, _)),
          CommandRegistration(RegionCommands.Settle) { (scope, _) =>
            new Settling(scope, ids, standsAlone = standsAlone).run()
            CommandResult.Handled
          }
        )
      )
    )

object SdtExtension:

  val id: ExtensionId = ExtensionId("ember.sdt")

  /** For a reader, or for a program that composes and splits. */
  def apply(): SdtExtension = new SdtExtension(None, _ => false)

  /** For an editor. */
  def apply(generator: NodeIdGenerator): SdtExtension = apply(generator, _ => false)

  /** For an editor in which some blocks never share a region with text: what an edit brings on the
    * page of them is a region of its own. A block that says the same in every language is one, or
    * one that authors move about as a whole, such as a part of an add-in.
    */
  def apply(generator: NodeIdGenerator, standsAlone: EditorNode => Boolean): SdtExtension =
    new SdtExtension(Some(generator), standsAlone)
