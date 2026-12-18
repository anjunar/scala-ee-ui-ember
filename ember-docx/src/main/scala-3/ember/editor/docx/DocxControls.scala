package ember.editor.docx

import ember.editor.addin.{AddInJson, PartBlockNode, PartInlineNode, PartPayload}
import ember.editor.core.*
import ember.editor.json.{DecodeLimits, JsonText, JsonValue}
import ember.editor.sdt.{RegionBlockNode, RegionInlineNode, RegionKey, RegionRestNode}

import scala.collection.mutable

/** What a content control stands for that Ember writes itself. */
private[docx] enum Control:

  /** A region of a layout. */
  case Region(key: RegionKey)

  /** The place of a layout that shows the regions it does not place. */
  case Rest

  /** A part of an add-in. */
  case Part(payload: PartPayload)

/** Content controls (`w:sdt`) that are more to Ember than a wrapper around content: the regions of
  * a layout and the parts of add-ins.
  *
  * A region is a control with the region's key as its tag. Whoever writes a template in Word makes
  * one the same way: a content control for text with a tag. Other controls, such as a date picker,
  * a list to choose from or one bound to data, stay what the file says ([[DocxWrapper]]).
  *
  * A part is a locked control that holds the part in words. Its settings stand in the document's
  * variables (`w:docVars`), where Word keeps them and shows them to nobody. A control without its
  * variable is content like any other.
  */
private[docx] object DocxControls:

  private val RestTag  = "ember:rest"
  private val PartTag  = "ember:part:"
  private val Variable = "ember.part."

  /** Word takes variables of up to 65,280 characters. */
  val MaxVariable: Int = 65_000

  /** What makes a control one for something else than text. */
  private val ofItsOwn: Set[XName] =
    "dataBinding equation comboBox date docPartObj docPartList dropDownList picture citation group bibliography"
      .split(' ')
      .map(Wml.w)
      .toSet

  /** Whether a schema has the regions of a layout: then its controls are mapped. */
  def regions(schema: Schema): Boolean =
    schema.knows(RegionBlockNode.typeId) && schema.knows(RegionInlineNode.typeId) &&
      schema.knows(RegionRestNode.typeId)

  /** Whether a schema has the parts of add-ins. */
  def parts(schema: Schema): Boolean =
    schema.knows(PartBlockNode.typeId) && schema.knows(PartInlineNode.typeId)

  // -------------------------------------------------------------------------------------------
  // Reading
  // -------------------------------------------------------------------------------------------

  private def properties(control: XElem): Vector[XElem] =
    control.child(Wml.w("sdtPr")).toVector.flatMap(_.elements)

  def tagOf(control: XElem): Option[String] =
    properties(control).find(_.name == Wml.w("tag")).flatMap(Field.value)

  /** The region or the rest a control stands for. */
  def region(control: XElem): Option[Control] =
    val set = properties(control)
    // The check box and the repeated section are of Word 2010 and 2013, in namespaces of their own.
    def special(name: XName) = ofItsOwn(name) ||
      (name.namespace != Wml.W && (name.local == "checkbox" || name.local == "dataBinding" ||
        name.local.startsWith("repeatingSection")))
    if set.exists(property => special(property.name)) then None
    else
      tagOf(control).flatMap {
        case RestTag => Some(Control.Rest)
        case tag     => RegionKey.parse(tag).map(Control.Region(_))
      }

  /** The part a control stands for; `known` are the parts of the document's variables. */
  def part(control: XElem, known: Map[String, PartPayload]): Option[Control] =
    tagOf(control)
      .filter(_.startsWith(PartTag))
      .flatMap(tag => known.get(tag.stripPrefix(PartTag)))
      .map(Control.Part(_))

  /** The content of a control; none where Word shows the words that ask for some. */
  def contentOf(control: XElem): Vector[XElem] =
    if properties(control).exists(p => p.name == Wml.w("showingPlcHdr") && !isOff(p)) then
      Vector.empty
    else control.child(Wml.w("sdtContent")).toVector.flatMap(_.elements)

  private def isOff(toggle: XElem): Boolean =
    Field.value(toggle).exists(value => value == "0" || value == "false" || value == "off")

  /** The parts in the variables of the settings, each by its number. */
  def partsOf(settings: Option[XElem], losses: DocxLoss.Report): Map[String, PartPayload] =
    variables(settings).flatMap { variable =>
      val read = for
        text    <- variable.attr(Wml.w("val"))
        json    <- JsonText.parse(text, DecodeLimits.default).toOption
        fields  <- Option(json).collect { case found: JsonValue.Obj => found }
        payload <- AddInJson.payloadOf(fields).toOption
      yield payload
      if read.isEmpty then
        losses.add(DocxLossKind.BrokenReference, "the settings of a part of an add-in")
      read.map(nameOf(variable).stripPrefix(Variable) -> _)
    }.toMap

  private def nameOf(variable: XElem): String = variable.attr(Wml.w("name")).getOrElse("")

  private def isPart(variable: XElem): Boolean =
    variable.name == Wml.w("docVar") && nameOf(variable).startsWith(Variable)

  private def variables(settings: Option[XElem]): Vector[XElem] =
    settings.flatMap(_.child(Wml.w("docVars"))).toVector.flatMap(_.elements).filter(isPart)

  // -------------------------------------------------------------------------------------------
  // Writing
  // -------------------------------------------------------------------------------------------

  private def control(name: String, tag: String, more: Vector[XElem], content: Vector[XElem]) =
    XElem(
      Wml.w("sdt"),
      children = Vector(
        XElem(
          Wml.w("sdtPr"),
          children =
            Vector(Field.element("alias", "val" -> name), Field.element("tag", "val" -> tag)) ++
              more
        ),
        XElem(Wml.w("sdtContent"), children = content)
      )
    )

  /** The words of an empty control: Word shows them until somebody writes, and an import knows that
    * they are no content.
    */
  private def asking(words: String): XElem =
    XElem(
      Wml.w("r"),
      children = Vector(
        XElem(Wml.w("rPr"), children = Vector(Field.element("color", "val" -> "808080"))),
        XElem(Wml.w("t"), children = Vector(XText(words)))
      )
    )

  /** A region of blocks around its content as written. */
  def blockRegion(key: RegionKey, content: Vector[XElem]): XElem =
    if content.forall(isBlank) && content.length <= 1 then
      control(
        key.value,
        key.value,
        Vector(Field.element("showingPlcHdr")),
        Vector(XElem(Wml.w("p"), children = Vector(asking(key.value))))
      )
    else control(key.value, key.value, Vector.empty, content)

  /** A region in a line around its content as written. */
  def lineRegion(key: RegionKey, content: Vector[XElem]): XElem =
    if content.isEmpty then
      control(
        key.value,
        key.value,
        Vector(Field.element("showingPlcHdr")),
        Vector(asking(key.value))
      )
    else control(key.value, key.value, Vector.empty, content)

  /** The rest around the regions it shows. */
  def rest(content: Vector[XElem]): XElem =
    control(
      "Other content",
      RestTag,
      Vector.empty,
      if content.isEmpty then Vector(XElem(Wml.w("p"))) else content
    )

  private def isBlank(element: XElem): Boolean =
    element.name == Wml.w("p") && element.elements.isEmpty

  /** Whether an element is a control the export writes for a region or the rest. */
  def isRegion(element: XElem): Boolean =
    element.name == Wml.w("sdt") && region(element).isDefined

  /** Whether `content` ends with a table, also inside of regions: Word wants a paragraph behind one
    * at the end of a cell.
    */
  def endsInTable(content: Vector[XElem]): Boolean = content.lastOption.exists { last =>
    last.name == Wml.w("tbl") || (isRegion(last) && endsInTable(contentOf(last)))
  }

  /** The numbers of the parts an export writes. Parts with the same settings share one. */
  final class Parts:

    private val numbers = mutable.LinkedHashMap.empty[PartPayload, (String, String)]

    /** The control of a part around its words as written; `None` if its settings are larger than
      * Word takes.
      */
    def control(payload: PartPayload, words: XElem): Option[XElem] =
      val known = numbers.get(payload).map(_._1).orElse {
        val text = JsonText.render(AddInJson.payload(payload))
        Option.when(text.length <= MaxVariable) {
          val number = (numbers.size + 1).toString
          numbers(payload) = (number, text)
          number
        }
      }
      known.map(number =>
        DocxControls.control(
          payload.key.toString,
          PartTag + number,
          // What a part says is its settings' doing: it can be taken out in Word, not rewritten.
          Vector(Field.element("lock", "val" -> "contentLocked")),
          Vector(words)
        )
      )

    def isEmpty: Boolean = numbers.isEmpty

    /** `settings` with the variables of these parts in place of those it had. */
    def into(settings: XElem): XElem =
      withVariables(
        settings,
        numbers.valuesIterator
          .map((number, text) =>
            Field.element("docVar", "name" -> (Variable + number), "val" -> text)
          )
          .toVector
      )

  /** The settings without the variables of parts: the parts stand in the document. */
  def withoutParts(settings: XElem): XElem = withVariables(settings, Vector.empty)

  private def withVariables(settings: XElem, parts: Vector[XElem]): XElem =
    if variables(Some(settings)) == parts then settings
    else
      val name   = Wml.w("docVars")
      val others = settings.child(name).toVector.flatMap(_.elements).filterNot(isPart)
      val rest   = settings.children.filter {
        case element: XElem => element.name != name
        case _              => true
      }
      val all = others ++ parts
      settings.copy(children =
        if all.isEmpty then rest
        else DocxSections.inserted(rest, XElem(name, children = all), DocxSections.settingsOrder)
      )
