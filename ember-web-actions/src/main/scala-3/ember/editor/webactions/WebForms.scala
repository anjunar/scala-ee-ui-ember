package ember.editor.webactions

import ember.editor.actions.ActionText
import ember.editor.core.*
import ember.editor.format.*
import ember.editor.image.{ImageNode, MediaReference, MediaUrlPolicy}
import ember.editor.richtext.HeadingNode
import ember.editor.table.{CellContext, TableCellNode}
import ember.editor.toolbar.*
import ember.editor.web.*

/** The dialogs of bands, grids and looks. The band's shows what there is and answers with the whole
  * of it, so that an emptied field takes away what it said; the others change what was changed in
  * them, since what they show may be one of several.
  */
private[webactions] final class WebForms(
    text: ActionText,
    media: MediaUrlPolicy,
    theme: () => ThemeNode
):

  private val fields = new WebFields(text, theme)
  import fields.*

  private def form(title: String, sections: Vector[FormSection])(
      submit: Map[String, String] => Either[EditorError, Unit]
  ): DialogForm =
    DialogForm(text(title), sections, submit, apply = text("ok"), cancel = text("cancel"))

  private def changes(
      values: Map[String, String],
      before: Map[String, String],
      keys: String*
  ): Boolean =
    keys.exists(key => values.get(key).exists(_.trim != before.getOrElse(key, "").trim))

  // ---------------------------------------------------------------------------------------
  // A band
  // ---------------------------------------------------------------------------------------

  private val roles: Vector[(String, Option[BandPart])] = Vector(
    "none"       -> None,
    "header"     -> Some(BandPart.Header),
    "navigation" -> Some(BandPart.Navigation),
    "main"       -> Some(BandPart.Main),
    "footer"     -> Some(BandPart.Footer)
  )

  private val places =
    Vector("top" -> BandAlign.Top, "center" -> BandAlign.Center, "bottom" -> BandAlign.Bottom)

  private val edges: Vector[(String, Option[BandEdge])] =
    Vector("none" -> None, "top" -> Some(BandEdge.Top), "bottom" -> Some(BandEdge.Bottom))

  private val focuses = Vector(
    "center" -> PictureFocus.Center,
    "top"    -> PictureFocus.Top,
    "bottom" -> PictureFocus.Bottom,
    "start"  -> PictureFocus.Start,
    "end"    -> PictureFocus.End
  )

  private val angles = Vector(180, 90, 0, 270, 135, 45).map(angle => angle.toString -> angle)

  private val contents = Vector("site", "full", "own").map(kind => kind -> kind)

  /** What the band at the caret says; `change` gets the properties it says then. */
  def band(setup: FormatSet, change: FormatSet => Either[EditorError, Unit]): DialogForm =
    val behind   = setup.get(BandBackground)
    val gradient = behind.flatMap(_.gradient)
    val picture  = behind.flatMap(_.picture)
    val width    = setup.get(BandWidth)
    val padding  = setup.get(BandPadding).getOrElse(BandPadding())
    form(
      "band-title",
      Vector(
        FormSection(
          text("band-title"),
          Vector(
            choice("band-role", roles, setup.get(BandRole).map(_.part)),
            FormField
              .Text("band-anchor", text("band-anchor"), setup.get(BandAnchor).fold("")(_.name)),
            choice(
              "band-content",
              contents,
              width.fold("site")(_.content.fold("full")(_ => "own"))
            ),
            field("band-own-width", width.flatMap(_.content).fold("")(show)),
            field(
              "band-height",
              setup.get(BandHeight).map(_.least).fold("") {
                case BandMeasure.Fixed(length)   => show(length)
                case BandMeasure.Window(percent) => s"$percent %"
              },
              "300 px",
              "50 %",
              "100 %"
            ),
            choice("band-align", places, setup.get(BandAlignment).fold(BandAlign.Top)(_.align)),
            choice("band-sticky", edges, setup.get(BandSticky).map(_.edge))
          )
        ),
        FormSection(
          text("band-space"),
          Vector(
            field("band-space-top", shown(padding.top)),
            field("band-space-bottom", shown(padding.bottom)),
            field("band-space-start", shown(padding.start)),
            field("band-space-end", shown(padding.end))
          )
        ),
        FormSection(
          text("band-behind"),
          Vector(
            colour("band-fill", gradient.map(_.from).orElse(behind.flatMap(_.fill))),
            colour("band-fill-to", gradient.map(_.to)),
            angleField(gradient),
            FormField.Text(
              "band-picture",
              text("band-picture"),
              picture.fold("")(_.source.src.value),
              columns = 32
            ),
            choice("band-focus", focuses, picture.fold(PictureFocus.Center)(_.focus)),
            field(
              "band-dimmed",
              picture.map(_.dimmed).filter(_ > 0).fold("")(value => s"$value %"),
              "20 %",
              "40 %",
              "60 %"
            )
          )
        )
      )
    )(values => bandOf(values, picture, gradient).flatMap(change))

  // An angle a page has and the list has not stays there.
  private def anglesWith(gradient: Option[BandGradient]): Vector[(String, Int)] =
    (angles ++ gradient.map(_.angle).map(angle => angle.toString -> angle)).distinct

  private def angleField(gradient: Option[BandGradient]): FormField =
    val named = angles.map(_._1).toSet
    FormField.Choice(
      "band-angle",
      text("band-angle"),
      anglesWith(gradient).map((key, _) =>
        FormOption(key, if named(key) then text(s"band-angle-$key") else s"$key°")
      ),
      gradient.fold(180)(_.angle).toString
    )

  private def bandOf(
      values: Map[String, String],
      picture: Option[BandPicture],
      gradient: Option[BandGradient]
  ): Either[EditorError, FormatSet] =
    val fill = colourOf(values, "band-fill")
    val into = colourOf(values, "band-fill-to")
    for
      own    <- length(values, "band-own-width")
      least  <- leastOf(values)
      top    <- length(values, "band-space-top")
      bottom <- length(values, "band-space-bottom")
      start  <- length(values, "band-space-start")
      end    <- length(values, "band-space-end")
      dimmed <- percent(values, "band-dimmed")
      behind <- pictureOf(values, picture, dimmed.getOrElse(0))
      anchor <- anchorOf(values)
      _ <- Either.cond(into.isEmpty || fill.nonEmpty, (), ToolbarFailure(text("band-needs-fill")))
    yield
      val angle  = chosen(values, "band-angle", anglesWith(gradient)).getOrElse(180)
      val runs   = fill.zip(into).map(BandGradient(_, _, angle))
      val spaces = Vector(top, bottom, start, end).map(_.getOrElse(Length.zero))
      FormatSet.from(
        Vector(
          chosen(values, "band-role", roles).flatten.map(BandRole(_)),
          anchor,
          values.get("band-content").collect {
            case "full" => BandWidth.full
            case "own"  => own.fold(BandWidth.full)(BandWidth.limited)
          },
          least.map(BandHeight(_)),
          chosen(values, "band-align", places).filter(_ != BandAlign.Top).map(BandAlignment(_)),
          chosen(values, "band-sticky", edges).flatten.map(BandSticky(_)),
          Option.when(spaces.exists(_.toEmu != 0))(
            BandPadding(spaces(0), spaces(1), spaces(2), spaces(3))
          ),
          Option.when(fill.nonEmpty || behind.nonEmpty)(BandBackground(fill, runs, behind))
        ).flatten
      )

  // As it stands in a link, too: `#prices`.
  private def anchorOf(values: Map[String, String]): Either[EditorError, Option[BandAnchor]] =
    values.getOrElse("band-anchor", "").trim.stripPrefix("#") match
      case ""                               => Right(None)
      case name if BandAnchor.accepts(name) => Right(Some(BandAnchor(name)))
      case typed => Left(ToolbarFailure(text("band-not-an-anchor", typed)))

  private def leastOf(values: Map[String, String]): Either[EditorError, Option[BandMeasure]] =
    if values.getOrElse("band-height", "").trim.endsWith("%") then
      percent(values, "band-height").map(_.filter(_ > 0).map(BandMeasure.Window(_)))
    else length(values, "band-height").map(_.filter(_.toEmu > 0).map(BandMeasure.Fixed(_)))

  private def pictureOf(
      values: Map[String, String],
      there: Option[BandPicture],
      dimmed: Int
  ): Either[EditorError, Option[BandPicture]] =
    val focus = chosen(values, "band-focus", focuses).getOrElse(PictureFocus.Center)
    values.getOrElse("band-picture", "").trim match
      case "" => Right(None)
      // The same picture keeps what the application knows of it.
      case typed if there.exists(_.source.src.value == typed) =>
        Right(there.map(_.copy(focus = focus, dimmed = dimmed)))
      case typed =>
        media
          .parse(typed)
          .left
          .map(_ => ToolbarFailure(text("web-not-an-address", typed)))
          .map(url => Some(BandPicture(MediaReference(url, None), focus, dimmed)))

  // ---------------------------------------------------------------------------------------
  // A grid
  // ---------------------------------------------------------------------------------------

  /** The table at the caret as a grid, and the selected cells' looks; `change` gets their new
    * nodes.
    */
  def grid(
      at: CellContext,
      cells: Vector[TableCellNode],
      change: Vector[FormattedNode] => Either[EditorError, Unit]
  ): DialogForm =
    val table  = at.grid.table
    val layout = table.format.get(GridLayout)
    val widths = table.format.get(ColumnWidths).map(_.widths).filter(_.length == at.grid.columns)
    val first  = cells.headOption.fold(FormatSet.empty)(_.format)
    val fill   = first.get(CellShading).map(_.fill).collect { case rgb: Color.Rgb => rgb }
    val shape  = form(
      "grid-title",
      Vector(
        FormSection(
          text("grid"),
          Vector(
            FormField.Check("grid-on", text("grid-on"), layout.isDefined.toString),
            field("grid-columns", sharesOf(widths, at.grid.columns)),
            field("grid-column-gap", show(layout.fold(GridLayout.DefaultGap)(_.columnGap))),
            field("grid-row-gap", show(layout.fold(GridLayout.DefaultGap)(_.rowGap)))
          )
        ),
        FormSection(
          text("grid-cell"),
          Vector(
            colour("cell-fill", fill),
            field(
              "cell-space",
              first.get(CellMargins).fold("")(margins => shown(margins.space.top))
            )
          ) ++ boxFields(first)
        )
      )
    )(_ => Right(()))
    val before = shape.initial

    def laidOut(
        values: Map[String, String],
        shares: Vector[Int],
        column: Length,
        row: Length
    ): FormatSet =
      val plain = table.format - GridLayout.propertyId
      val laid  =
        if values.get("grid-on").contains("true") then plain + GridLayout(column, row) else plain
      if changes(values, before, "grid-columns") then
        laid + ColumnWidths(shares.map(share => Length.pixels(share * WebForms.Share)))
      else laid

    shape.copy(submit =
      values =>
        for
          shares <- sharesIn(values, at.grid.columns)
          column <- length(values, "grid-column-gap")
          row    <- length(values, "grid-row-gap")
          space  <- length(values, "cell-space")
          box    <- boxOf(values)
          format = laidOut(
            values,
            shares,
            column.getOrElse(Length.zero),
            row.getOrElse(Length.zero)
          )
          steps = Vector[(Boolean, FormatSet => FormatSet)](
            changes(values, before, "cell-fill") -> (cell =>
              colourOf(values, "cell-fill")
                .map(CellShading(_))
                .foldLeft(cell - CellShading.propertyId)(_ + _)
            ),
            changes(values, before, "cell-space") -> (cell =>
              space
                .filter(_.toEmu > 0)
                .map(all => CellMargins(CellSpace(all, all, all, all)))
                .foldLeft(cell - CellMargins.propertyId)(_ + _)
            ),
            changes(values, before, WebForms.Box*) -> box
          )
          done <- change(
            table.copy(format = format) +: cells.map(cell =>
              cell.copy(format = after(steps, cell.format))
            )
          )
        yield done
    )

  private def after(
      steps: Vector[(Boolean, FormatSet => FormatSet)],
      format: FormatSet
  ): FormatSet =
    steps.collect { case (true, step) => step }.foldLeft(format)((now, step) => step(now))

  // The widths as the smallest whole numbers of the same proportion.
  private def sharesOf(widths: Option[Vector[Length]], columns: Int): String =
    val parts = widths.fold(Vector.fill(columns)(1))(
      _.map(width => math.max(math.round(width.toEmu.toDouble / Length.PerPixel).toInt, 1))
    )
    val common = parts.map(BigInt(_)).reduceOption(_.gcd(_)).getOrElse(BigInt(1)).toInt
    parts.map(_ / common).mkString(" : ")

  private def sharesIn(
      values: Map[String, String],
      columns: Int
  ): Either[EditorError, Vector[Int]] =
    val parts = values
      .getOrElse("grid-columns", "")
      .split("[^0-9]+")
      .toVector
      .filter(_.nonEmpty)
      .map(_.toIntOption)
    val found = parts.flatten.filter(share => share > 0 && share <= 10000)
    Either.cond(
      found.length == columns && parts.length == columns,
      found,
      ToolbarFailure(text("grid-shares-wrong", columns.toString))
    )

  // ---------------------------------------------------------------------------------------
  // Corners, shadow, width, buttons, headings that close
  // ---------------------------------------------------------------------------------------

  private val shadows: Vector[(String, ShadowDepth)] =
    Vector("low" -> ShadowDepth.Low, "medium" -> ShadowDepth.Medium, "high" -> ShadowDepth.High)

  private def boxFields(format: FormatSet): Vector[FormField] = Vector(
    field(
      "looks-corners",
      format.get(Corners).fold("")(corners => shown(corners.radius)),
      "4 px",
      "8 px",
      "16 px"
    ),
    FormField.Choice(
      "looks-shadow",
      text("looks-shadow"),
      FormOption("none", text("web-none")) +: shadows.map((key, _) =>
        FormOption(key, text(s"looks-shadow-$key"))
      ),
      format.get(Shadow).flatMap(shadow => shadows.find(_._2 == shadow.depth)).fold("none")(_._1)
    )
  )

  private def boxOf(values: Map[String, String]): Either[EditorError, FormatSet => FormatSet] =
    length(values, "looks-corners").map { corners => format =>
      Vector(
        corners.filter(_.toEmu > 0).map(Corners(_)),
        chosen(values, "looks-shadow", shadows).map(Shadow(_))
      ).flatten.foldLeft(format - Corners.propertyId - Shadow.propertyId)(_ + _)
    }

  private val folds: Vector[(String, Option[Collapsible])] =
    Vector("no" -> None, "closed" -> Some(Collapsible()), "open" -> Some(Collapsible(open = true)))

  /** The looks of the selected paragraphs or the selected picture; `change` gets their new nodes.
    */
  def looks(
      nodes: Vector[FormattedNode],
      change: Vector[FormattedNode] => Either[EditorError, Unit]
  ): DialogForm =
    val first    = nodes.headOption.fold(FormatSet.empty)(_.format)
    val button   = first.get(ButtonLinks)
    val headings = nodes.collect { case heading: HeadingNode => heading }
    val shape    = form(
      "looks-title",
      Vector(
        FormSection(
          text("web-looks"),
          boxFields(first) :+ field(
            "looks-width",
            first.get(MaxWidth).fold("")(most => show(most.width))
          )
        )
      ) ++ Option.when(!nodes.forall(_.isInstanceOf[ImageNode]))(
        FormSection(
          text("looks-links"),
          Vector(
            FormField.Check("looks-button", text("looks-button"), button.isDefined.toString),
            colour("looks-button-fill", button.flatMap(_.fill), none = "looks-button-outline"),
            colour("looks-button-text", button.map(_.text), none = "looks-button-plain")
          )
        )
      ) ++ headings.headOption.map(heading =>
        FormSection(
          text("looks-heading"),
          Vector(choice("looks-fold", folds, heading.format.get(Collapsible)))
        )
      )
    )(_ => Right(()))
    val before = shape.initial

    shape.copy(submit =
      values =>
        for
          width <- length(values, "looks-width")
          box   <- boxOf(values)
          steps = Vector[(Boolean, FormatSet => FormatSet)](
            changes(values, before, WebForms.Box*) -> box,
            changes(values, before, "looks-width") -> (format =>
              width
                .filter(_.toEmu > 0)
                .map(MaxWidth(_))
                .foldLeft(format - MaxWidth.propertyId)(_ + _)
            ),
            changes(values, before, "looks-button", "looks-button-fill", "looks-button-text") -> (
              format => buttonOf(values, button).foldLeft(format - ButtonLinks.propertyId)(_ + _)
            )
          )
          fold = Vector[(Boolean, FormatSet => FormatSet)](
            changes(values, before, "looks-fold") -> (format =>
              chosen(values, "looks-fold", folds).flatten.foldLeft(format - Collapsible.propertyId)(
                _ + _
              )
            )
          )
          done <- change(
            nodes.map {
              case heading: HeadingNode => heading.withFormat(after(steps ++ fold, heading.format))
              case node                 => node.withFormat(after(steps, node.format))
            }
          )
        yield done
    )

  private def buttonOf(
      values: Map[String, String],
      there: Option[ButtonLinks]
  ): Option[ButtonLinks] =
    Option.when(values.get("looks-button").contains("true")) {
      val fill = colourOf(values, "looks-button-fill")
      val word = colourOf(values, "looks-button-text").getOrElse(
        if fill.exists(WebForms.isDark) then Color.rgb(0xffffff) else Color.rgb(0x000000)
      )
      ButtonLinks(fill, word, there.fold(ButtonLinks.DefaultCorners)(_.corners))
    }

private[webactions] object WebForms:

  /** The pixels of one share of a grid's columns: a table has widths, not shares. */
  val Share: Int = 100

  val Box: Vector[String] = Vector("looks-corners", "looks-shadow")

  // Whether white reads better on a colour than black, by its brightness as a screen shows it.
  def isDark(colour: Color.Rgb): Boolean =
    def part(shift: Int, share: Int) = ((colour.value >> shift) & 0xff) * share
    part(16, 299) + part(8, 587) + part(0, 114) < 128000
