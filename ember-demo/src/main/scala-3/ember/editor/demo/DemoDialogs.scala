package ember.editor.demo

import ember.editor.browser.SelectionPort
import ember.editor.input.WriteIntent
import ember.editor.core.*
import ember.editor.clipboard.ClipboardCommands
import ember.editor.code.{CodeBlockNode, CodeCommands, CodeInfo, CodeLanguage}
import ember.editor.image.*
import ember.editor.link.Links
import ember.editor.toolbar.*
import org.scalajs.dom
import com.anjunar.scalaee.ui.component.AbstractComponent
import com.anjunar.scalaee.ui.dsl.DslLayer
import com.anjunar.scalaee.ui.viewport.Viewport

/** Demo-specific forms, directly hosted in the application's UI Viewport. */
final class DemoDialogs(
    editor: DemoSession,
    selection: SelectionPort,
    editable: () => Boolean,
    owner: AbstractComponent
):
  private val service = new EditorDialogService(editor.session, editor.generator, editable)
  private var finish: () => Unit = () => ()
  private var opened             = false
  private var disposed           = false

  /** The languages the demo offers -- the names `ember-code-highlighting` colours. */
  private val languages = Vector(
    ""           -> "No language",
    "scala"      -> "Scala",
    "javascript" -> "JavaScript",
    "typescript" -> "TypeScript",
    "json"       -> "JSON",
    "html"       -> "HTML",
    "css"        -> "CSS",
    "shell"      -> "Shell",
    "markdown"   -> "Markdown"
  )

  def link(): Either[EditorError, Unit] =
    val link = editor.session.selection
      .collect { case range: RangeSelection => range.focus }
      .flatMap(Links.linkAt(editor.session.document, _))
    capture(
      "Edit link",
      Vector(
        "Address"          -> link.map(_.target.url.value).getOrElse(""),
        "Title (optional)" -> link.flatMap(_.target.title).getOrElse("")
      )
    )(
      (target, values) => service.setLink(target, values(0), values(1)),
      Option.when(link.nonEmpty)(
        "Remove link" -> ((target: DialogTarget, _: Vector[String]) => service.removeLink(target))
      )
    )

  /** Turns the current block into code with a language, or changes the language of a code block.
    *
    * The language is chosen when the block is made, because a code block without one stays
    * uncoloured -- and afterwards, because a pasted listing is often in a different language than
    * the one first guessed. Inside a code block the same button offers to turn it back into text.
    * The meta half of the info string (`{highlight=3-5}`) is kept: it belongs to the fence.
    */
  def codeBlock(): Either[EditorError, Unit] =
    if selection.scope.focusWithin then selection.importNative()
    val current  = currentCodeBlock
    val language = current.flatMap(_.info.language).map(_.value).getOrElse("")
    // A language the list does not know -- `rust` from an imported fence -- stays selectable, so
    // that opening the dialog and pressing apply does not silently remove it.
    val options =
      if languages.exists(_._1 == language) then languages else languages :+ (language -> language)
    capture(
      if current.nonEmpty then "Edit code block" else "Insert code block",
      Vector("Language" -> language),
      Map("Language"    -> options)
    )(
      (target, values) =>
        val chosen = CodeLanguage.parse(values(0))
        current match
          case Some(block) =>
            service.run(target)(
              _.dispatch(CodeCommands.SetCodeInfo, block.info.copy(language = chosen))
            )
          case None =>
            service.run(target)(_.dispatch(CodeCommands.ToggleCodeBlock, CodeInfo(chosen)))
      ,
      Option.when(current.nonEmpty)(
        "Remove code block" -> ((target: DialogTarget, _: Vector[String]) =>
          service.run(target)(_.dispatch(CodeCommands.ToggleCodeBlock, CodeInfo.empty))
        )
      )
    )

  private def currentCodeBlock: Option[CodeBlockNode] =
    val document = editor.session.document
    editor.session.selection
      .collect { case range: RangeSelection => range.focus.owner }
      .flatMap { start =>
        Iterator
          .iterate(Option(start))(_.flatMap(document.parentOf))
          .takeWhile(_.nonEmpty)
          .flatten
          .flatMap(document.node)
          .collectFirst { case code: CodeBlockNode => code }
      }

  def image(): Either[EditorError, Unit] =
    val image = service.selectedImage
    capture(
      if image.nonEmpty then "Edit image" else "Insert image",
      Vector(
        "Image address"                -> image.map(_.src.value).getOrElse("./landscape.svg"),
        "Image description (alt text)" -> image.map(_.alt).getOrElse(""),
        "Title (optional)"             -> image.flatMap(_.title).getOrElse(""),
        "Width in pixels (optional)"   -> image.flatMap(_.width).map(_.value.toString).getOrElse("")
      )
    )((target, values) =>
      for
        url   <- editor.media.parse(values(0))
        width <-
          if values(3).trim.isEmpty then Right(None)
          else
            values(3).trim.toIntOption
              .flatMap(PositivePixels.parse)
              .map(value => Right(Some(value)))
              .getOrElse(
                Left(ToolbarFailure("The width must be between 1 and 100000 pixels."))
              )
        _ <- service.run(target) { tx =>
          val title = Option(values(2).trim).filter(_.nonEmpty)
          target.image match
            case Some(current) =>
              tx.select(NodeSelection(Set(current.id)))
              tx.dispatch(
                ImageCommands.UpdateImage,
                image =>
                  image.copy(
                    source = MediaReference(url),
                    alt = values(1),
                    title = title,
                    width = width
                  )
              )
            case None =>
              if !target.range.isCollapsed && tx.dispatch(
                  ClipboardCommands.DeleteSelection
                ) != CommandResult.Handled
              then tx.reject(ToolbarFailure("The selection could not be replaced."))
              tx.dispatch(
                ImageCommands.InsertImage,
                ImageNode(
                  editor.generator.nextFor(tx.document),
                  MediaReference(url),
                  values(1),
                  title,
                  width
                )
              )
        }
      yield ()
    )

  private def capture(
      title: String,
      fields: Vector[(String, String)],
      choices: Map[String, Vector[(String, String)]] = Map.empty
  )(
      apply: (DialogTarget, Vector[String]) => Either[EditorError, Unit],
      extra: Option[(String, (DialogTarget, Vector[String]) => Either[EditorError, Unit])] = None
  ): Either[EditorError, Unit] =
    if opened then Left(ToolbarFailure("Close the open window first."))
    else
      if selection.scope.focusWithin then selection.importNative()
      service.capture().map { target =>
        var applied = false
        show(
          title,
          fields,
          values => apply(target, values).map(_ => applied = true),
          extra.map((label, action) =>
            label -> ((values: Vector[String]) => action(target, values).map(_ => applied = true))
          ),
          () => {
            val mapped = service.resolve(target).toOption
            service.cancel(target)
            if !disposed then
              selection.scope.focus()
              selection.write(
                if applied then editor.session.selection
                else mapped.orElse(editor.session.selection),
                WriteIntent.Explicit
              )
          },
          choices = choices
        )
      }

  def confirmReset(reset: () => Unit): Unit =
    if !opened && editable() then
      show(
        "Reset example?",
        Vector.empty,
        _ => { reset(); Right(()) },
        None,
        () => (),
        "The original text replaces your changes to this example."
      )

  private def show(
      title: String,
      fields: Vector[(String, String)],
      submit: Vector[String] => Either[EditorError, Unit],
      extra: Option[(String, Vector[String] => Either[EditorError, Unit])],
      after: () => Unit,
      description: String = "",
      choices: Map[String, Vector[(String, String)]] = Map.empty
  ): Unit =
    var done                      = false
    var conf: Viewport.WindowConf = null
    finish = () =>
      if !done then
        done = true
        opened = false
        Viewport.closeWindow(conf)
        after()
    conf = new Viewport.WindowConf(
      body = {
        DslLayer.child(
          new DemoDialogForm(title, fields, submit, extra, () => close(), description, choices)
        ) {}
      },
      widthPx = 460,
      heightPx = if fields.size > 2 then 480 else if fields.isEmpty then 250 else 350,
      onClose = Some(_ => close())
    )
    conf.title = title
    opened = true
    Viewport.addWindow(conf)(using owner)
    conf.leftPx.set(math.max(12, (dom.window.innerWidth - 460) / 2).toDouble)
    conf.topPx.set(math.max(12, (dom.window.innerHeight - conf.heightPx) / 2).toDouble)

  def close(): Unit   = finish()
  def dispose(): Unit =
    disposed = true
    close()
    service.dispose()
