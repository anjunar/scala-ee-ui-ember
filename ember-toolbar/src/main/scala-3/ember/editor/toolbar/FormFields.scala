package ember.editor.toolbar

import com.anjunar.scalaee.ui.component.{AbstractComponent, Runtime}
import com.anjunar.scalaee.ui.html.{ElementComponent, TextComponent}
import org.scalajs.dom

/** The fields of a form's sections: a fieldset per section, a text box (with its suggestions), a
  * list or a check box per field. [[FormDialog]] is made of them, and an application's own dialog
  * or pane may be (the settings of an add-in's part, `ember-browser-addin`). A check box of a mixed
  * selection starts undecided (`indeterminate`) and stays so until it is clicked.
  */
final class FormFields(sections: Vector[FormSection]):

  private var inputs = Vector.empty[(FormField, ElementComponent)]

  /** Builds the fieldsets as the next children of `form`, once. */
  def mountInto(form: AbstractComponent): Unit =
    sections.foreach { section =>
      val set = new ElementComponent:
        val tagName                  = "fieldset"
        override def compose(): Unit =
          // A form of one group may leave it without a name: the title says it all.
          if section.label.nonEmpty then
            val legend = new ElementComponent:
              val tagName                  = "legend"
              override def compose(): Unit = Runtime.mount(TextComponent(section.label), this)
            Runtime.mount(legend, this)
          section.fields.foreach(field => Runtime.mount(row(field), this))
      Runtime.mount(set, form)
    }

  /** Told once the fields are in a visible element: undecided boxes show it, and the labels of
    * every group take one width, `--ember-form-label` of `within`.
    */
  def shown(within: dom.HTMLElement): Unit =
    inputs.foreach {
      case (FormField.Check(_, _, ""), input) =>
        ToolbarField
          .element[dom.HTMLInputElement](input)
          .foreach(box => box.asInstanceOf[scala.scalajs.js.Dynamic].indeterminate = true)
      case _ => ()
    }
    alignFields(within)

  /** Puts the focus into the first field. */
  def focus(): Unit =
    inputs.headOption
      .flatMap((_, input) => ToolbarField.element[dom.HTMLElement](input))
      .foreach(_.focus())

  /** The fields' values by key, as [[DialogForm.submit]] takes them. */
  def values: Map[String, String] =
    inputs.map { (field, control) =>
      val value = field match
        case _: FormField.Check =>
          ToolbarField
            .element[dom.HTMLInputElement](control)
            .map(box =>
              if box.asInstanceOf[scala.scalajs.js.Dynamic].indeterminate.asInstanceOf[Boolean]
              then ""
              else box.checked.toString
            )
            .getOrElse(field.value)
        case _: FormField.Choice =>
          ToolbarField.element[dom.HTMLSelectElement](control).map(_.value).getOrElse(field.value)
        case _: FormField.Text | _: FormField.Secret =>
          ToolbarField.element[dom.HTMLInputElement](control).map(_.value).getOrElse(field.value)
        case _: FormField.Lines =>
          ToolbarField
            .element[dom.HTMLTextAreaElement](control)
            .map(_.value.replace("\r\n", "\n"))
            .getOrElse(field.value)
      field.key -> value
    }.toMap

  // The fields of every group in one line: each row is a grid of its own, so the widest label,
  // measured once the dialog is shown, is the first column of all of them (`--ember-form-label` in
  // the stylesheet). A check box and a text of several lines have no column for a label.
  private def alignFields(element: dom.HTMLElement): Unit =
    val widest = inputs.iterator
      .collect { case (_: FormField.Text | _: FormField.Choice | _: FormField.Secret, input) =>
        input
      }
      .flatMap(input => ToolbarField.element[dom.HTMLElement](input))
      .flatMap(control =>
        Option(control.parentElement).flatMap(row => Option(row.querySelector("span")))
      )
      .map(_.getBoundingClientRect().width)
      .maxOption
    widest.filter(_ > 0).foreach { width =>
      element.style.setProperty("--ember-form-label", s"${math.ceil(width)}px")
    }

  private def row(field: FormField): ElementComponent =
    new ElementComponent:
      val tagName                  = "label"
      override def compose(): Unit =
        addClass("ember-form-row")
        setAttribute("data-field", field.key)
        val caption = new ElementComponent:
          val tagName                  = "span"
          override def compose(): Unit = Runtime.mount(TextComponent(field.label), this)
        val control = field match
          case FormField.Text(key, label, value, suggestions, columns) =>
            val listId = ToolbarField.nextId("ember-form-list")
            val input  = new ElementComponent:
              val tagName                  = "input"
              override def compose(): Unit =
                setAttribute("type", "text")
                setAttribute("name", key)
                setAttribute("value", value)
                setAttribute("size", columns.toString)
                setAttribute("autocomplete", "off")
                if suggestions.nonEmpty then setAttribute("list", listId)
            if suggestions.nonEmpty then
              val list = new ElementComponent:
                val tagName                  = "datalist"
                override def compose(): Unit =
                  setAttribute("id", listId)
                  suggestions.foreach { suggestion =>
                    val option = new ElementComponent:
                      val tagName                  = "option"
                      override def compose(): Unit = setAttribute("value", suggestion)
                    Runtime.mount(option, this)
                  }
              Runtime.mount(list, this)
            input
          case FormField.Choice(key, label, options, value) =>
            new ElementComponent:
              val tagName                  = "select"
              override def compose(): Unit =
                setAttribute("name", key)
                if value.isEmpty then
                  val blank = new ElementComponent:
                    val tagName                  = "option"
                    override def compose(): Unit =
                      setAttribute("value", "")
                      setAttribute("selected", "")
                  Runtime.mount(blank, this)
                options.foreach { option =>
                  val element = new ElementComponent:
                    val tagName                  = "option"
                    override def compose(): Unit =
                      setAttribute("value", option.value)
                      if option.value == value then setAttribute("selected", "")
                      option.color.foreach(rgb =>
                        setAttribute("style", ToolbarField.swatchStyle(rgb))
                      )
                      Runtime.mount(TextComponent(option.label), this)
                  Runtime.mount(element, this)
                }
          case FormField.Check(key, label, value) =>
            new ElementComponent:
              val tagName                  = "input"
              override def compose(): Unit =
                setAttribute("type", "checkbox")
                setAttribute("name", key)
                if value == "true" then setAttribute("checked", "")
          case FormField.Lines(key, label, value, rows, columns) =>
            new ElementComponent:
              val tagName                  = "textarea"
              override def compose(): Unit =
                setAttribute("name", key)
                setAttribute("rows", rows.toString)
                setAttribute("cols", columns.toString)
                setAttribute("spellcheck", "false")
                Runtime.mount(TextComponent(value), this)
          case FormField.Secret(key, label, columns, _) =>
            new ElementComponent:
              val tagName                  = "input"
              override def compose(): Unit =
                setAttribute("type", "password")
                setAttribute("name", key)
                setAttribute("size", columns.toString)
                setAttribute("autocomplete", "new-password")
        field match
          case _: FormField.Check =>
            Runtime.mount(control, this)
            Runtime.mount(caption, this)
          case _ =>
            Runtime.mount(caption, this)
            Runtime.mount(control, this)
        inputs :+= field -> control
