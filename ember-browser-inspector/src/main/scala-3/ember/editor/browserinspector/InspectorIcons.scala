package ember.editor.browserinspector

import ember.editor.toolbar.{IconSet, IconShape}

/** The few drawings the inspector needs whatever icons its application brings: the ones the sets
  * that ship do not have. They are Ember's own, in the manner of the Material Symbols the others
  * are.
  */
private[browserinspector] object InspectorIcons extends IconSet:

  private val shapes: Map[String, String] = Map(
    // A cell's content in the middle: two arrows towards a line.
    "vertical_align_center" -> ("M160-450v-60h640v60H160Z" +
      "M450-880h60v186l67-67 43 43-140 140-140-140 43-43 67 67v-186Z" +
      "M450-80v-186l-67 67-43-43 140-140 140 140-43 43-67-67v186h-60Z"),
    // A text: a large and a small T.
    "text_fields" -> ("M120-760h400v80H360v440h-80v-440H120v-80Z" +
      "M520-560h320v80H720v240h-80v-240H520v-80Z"),
    // The part of an add-in: three tiles and one that is its own.
    "widgets" -> ("M120-520v-320h320v320H120Zm80-80h160v-160H200v160Z" +
      "M520-520v-320h320v320H520Zm80-80h160v-160H600v160Z" +
      "M120-120v-320h320v320H120Zm80-80h160v-160H200v160Z" +
      "M520-240v-80h120v-120h80v120h120v80H720v120h-80v-120H520Z"),
    "close" -> ("m256-200-56-56 224-224-224-224 56-56 224 224 224-224 56 56-224 224 224 224-56 56" +
      "-224-224-224 224Z"),
    "keyboard_arrow_down" -> "M480-344 240-584l56-56 184 184 184-184 56 56-240 240Z",
    "keyboard_arrow_up"   -> "M480-528 296-344l-56-56 240-240 240 240-56 56-184-184Z",
    "view_sidebar" -> ("M120-200v-560h720v560H120Zm80-80h320v-400H200v400Zm400 0h160v-400H600" +
      "v400Z")
  )

  def shape(name: String): Option[IconShape] = shapes.get(name).map(new IconShape(_, 0, -960, 960))
