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

  // A place between the named ones stays where it is.
  private def focusesWith(there: PictureFocus): Vector[(String, PictureFocus)] =
    if focuses.exists(_._2 == there) then focuses
    else focuses :+ (s"${there.x} % / ${there.y} %" -> there)

  private def focusField(key: String, there: PictureFocus): FormField =
    val named = focuses.map(_._1).toSet
    FormField.Choice(
      key,
      text(key),
      focusesWith(there).map((name, _) =>
        FormOption(name, if named(name) then text(s"band-focus-$name") else name)
      ),
      focusesWith(there).find(_._2 == there).fold("center")(_._1)
    )

  private val areas = Vector("whole", "end", "start", "above").map(area => area -> area)

  private val fades: Vector[(String, Option[PictureEdge])] = Vector(
    "none"   -> None,
    "start"  -> Some(PictureEdge.Start),
    "end"    -> Some(PictureEdge.End),
    "top"    -> Some(PictureEdge.Top),
    "bottom" -> Some(PictureEdge.Bottom)
  )

  // The styles of the design's bands, and the one the band names even when the design has it no more.
  private def stylesWith(there: Option[StyledBand]): Vector[(String, String)] =
    val known = BandStyles.in(theme()).map(style => style.id -> style.name)
    known ++ there.map(_.style).filterNot(id => known.exists(_._1 == id)).map(id => id -> id)

  private val angles = Vector(180, 90, 0, 270, 135, 45).map(angle => angle.toString -> angle)

  private val contents = Vector("site", "full", "own").map(kind => kind -> kind)

  /** What the band at the caret says; `change` gets the properties it says then. */
  def band(setup: FormatSet, change: FormatSet => Either[EditorError, Unit]): DialogForm =
    val behind   = setup.get(BandBackground)
    val gradient = behind.flatMap(_.gradient)
    val picture  = behind.flatMap(_.picture)
    val width    = setup.get(BandWidth)
    val padding  = setup.get(BandPadding).getOrElse(BandPadding())
    val styled   = setup.get(StyledBand)
    val styles   = stylesWith(styled)
    val style    = Option.when(styles.nonEmpty)(
      FormField.Choice(
        "band-style",
        text("band-style"),
        FormOption("none", text("band-style-none")) +: styles.map(FormOption(_, _)),
        styled.fold("none")(_.style)
      )
    )
    form(
      "band-title",
      Vector(
        FormSection(
          text("band-title"),
          style.toVector ++ Vector(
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
            focusField("band-focus", picture.fold(PictureFocus.Center)(_.focus)),
            choice(
              "band-area",
              areas,
              picture.fold("whole")(_.area match
                case PictureArea.Whole                        => "whole"
                case PictureArea.Beside(PictureSide.Start, _) => "start"
                case PictureArea.Beside(PictureSide.End, _)   => "end"
                case PictureArea.Above(_)                     => "above")
            ),
            field(
              "band-area-size",
              picture.fold("")(_.area match
                case PictureArea.Whole            => ""
                case PictureArea.Beside(_, share) => s"$share %"
                case PictureArea.Above(height)    => show(height)),
              "50 %",
              "60 %",
              "300 px"
            ),
            choice("band-fade", fades, picture.flatMap(_.fades.headOption).map(_.edge)),
            field(
              "band-fade-reach",
              picture.flatMap(_.fades.headOption).fold("")(fade => s"${fade.reach} %"),
              "20 %",
              "40 %",
              "60 %"
            ),
            field(
              "band-dimmed",
              picture.map(_.dimmed).filter(_ > 0).fold("")(value => s"$value %"),
              "20 %",
              "40 %",
              "60 %"
            ),
            FormField.Text(
              "band-description",
              text("band-description"),
              picture.fold("")(_.description),
              columns = 32
            )
          )
        )
      )
    )(values => bandOf(values, behind, styles).flatMap(change))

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
      there: Option[BandBackground],
      styles: Vector[(String, String)]
  ): Either[EditorError, FormatSet] =
    val gradient = there.flatMap(_.gradient)
    val glows    = there.fold(Vector.empty)(_.glows)
    val fill     = colourOf(values, "band-fill")
    val into     = colourOf(values, "band-fill-to")
    for
      own    <- length(values, "band-own-width")
      least  <- leastOf(values)
      top    <- length(values, "band-space-top")
      bottom <- length(values, "band-space-bottom")
      start  <- length(values, "band-space-start")
      end    <- length(values, "band-space-end")
      dimmed <- percent(values, "band-dimmed")
      behind <- pictureOf(values, there.flatMap(_.picture), dimmed.getOrElse(0))
      anchor <- anchorOf(values)
      _ <- Either.cond(into.isEmpty || fill.nonEmpty, (), ToolbarFailure(text("band-needs-fill")))
    yield
      val angle  = chosen(values, "band-angle", anglesWith(gradient)).getOrElse(180)
      val runs   = fill.zip(into).map(BandGradient(_, _, angle))
      val spaces = Vector(top, bottom, start, end).map(_.getOrElse(Length.zero))
      FormatSet.from(
        Vector(
          chosen(values, "band-style", styles.map((id, _) => id -> id)).map(StyledBand(_)),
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
          Option.when(fill.nonEmpty || behind.nonEmpty || glows.nonEmpty)(
            BandBackground(fill, runs, behind, glows)
          )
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
    val focus =
      chosen(values, "band-focus", focusesWith(there.fold(PictureFocus.Center)(_.focus)))
        .getOrElse(PictureFocus.Center)
    values.getOrElse("band-picture", "").trim match
      case ""    => Right(None)
      case typed =>
        for
          // The same picture keeps what the application knows of it.
          source <- there.map(_.source).filter(_.src.value == typed) match
            case Some(known) => Right(known)
            case None        =>
              media
                .parse(typed)
                .left
                .map(_ => ToolbarFailure(text("web-not-an-address", typed)))
                .map(MediaReference(_, None))
          area  <- areaOf(values)
          fades <- fadesOf(values, there.fold(Vector.empty)(_.fades))
        yield Some(
          BandPicture(
            source,
            focus,
            dimmed,
            area,
            fades,
            values.getOrElse("band-description", "").trim
          )
        )

  private def areaOf(values: Map[String, String]): Either[EditorError, PictureArea] =
    def beside(side: PictureSide) =
      percent(values, "band-area-size").flatMap { typed =>
        val share = typed.getOrElse(WebForms.HalfABand)
        Either.cond(
          share >= 10 && share <= 90,
          PictureArea.Beside(side, share),
          ToolbarFailure(text("band-area-wrong"))
        )
      }
    values.getOrElse("band-area", "whole") match
      case "start" => beside(PictureSide.Start)
      case "end"   => beside(PictureSide.End)
      case "above" =>
        length(values, "band-area-size").map(typed =>
          PictureArea.Above(typed.filter(_.toEmu > 0).getOrElse(WebForms.HeightAbove))
        )
      case _ => Right(PictureArea.Whole)

  // The dialog has one edge; a picture that fades at several keeps the others as long as this one stays.
  private def fadesOf(
      values: Map[String, String],
      there: Vector[PictureFade]
  ): Either[EditorError, Vector[PictureFade]] =
    percent(values, "band-fade-reach").map { typed =>
      chosen(values, "band-fade", fades).flatten.fold(Vector.empty) { edge =>
        val reach = typed.filter(_ > 0).getOrElse(WebForms.Reach)
        there match
          case first +: others if first.edge == edge => first.copy(reach = reach) +: others
          case _                                     => Vector(PictureFade(edge, reach))
      }
    }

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
            field("grid-columns", WebForms.sharesOf(widths, at.grid.columns)),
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

  private val weights: Vector[(String, Option[Int])] =
    ("none" -> None) +: Vector(300, 400, 500, 600, 700).map(weight =>
      weight.toString -> Some(weight)
    )

  private val ornaments: Vector[(String, Option[OrnamentPlace])] = Vector(
    "none"   -> None,
    "above"  -> Some(OrnamentPlace.Above),
    "below"  -> Some(OrnamentPlace.Below),
    "before" -> Some(OrnamentPlace.Before)
  )

  // A sheet behind a picture or a card, by the corner it shows at.
  private val sheets: Vector[(String, Option[(Int, Int)])] = Vector(
    "none"        -> None,
    "end-below"   -> Some((1, 1)),
    "start-below" -> Some((-1, 1)),
    "end-above"   -> Some((1, -1)),
    "start-above" -> Some((-1, -1))
  )

  private def cornerOf(sheet: BackSheet): (Int, Int) =
    (if sheet.right.toEmu < 0 then -1 else 1, if sheet.down.toEmu < 0 then -1 else 1)

  private def backdropOf(
      values: Map[String, String],
      there: Option[Backdrop]
  ): Option[Backdrop] =
    chosen(values, "looks-sheet", sheets).flatten.map { (right, down) =>
      val first = there.map(_.sheets.head)
      val color = colourOf(values, "looks-sheet-color")
        .orElse(first.map(_.color))
        .getOrElse(WebForms.Grey)
      def far(length: Option[Length], to: Int) =
        Length.emu(math.abs(length.getOrElse(WebForms.SheetShift).toEmu) * to)
      Backdrop(
        BackSheet(
          color,
          far(first.map(_.right), right),
          far(first.map(_.down), down),
          first.flatMap(_.ground)
        ) +: there.fold(Vector.empty)(_.sheets.tail)
      )
    }

  private def ornamentOf(
      values: Map[String, String],
      there: Option[Ornament]
  ): Option[Ornament] =
    chosen(values, "looks-ornament", ornaments).flatten.map { place =>
      val color = colourOf(values, "looks-ornament-color").orElse(there.map(_.color))
      there
        .getOrElse(WebForms.ShortLine)
        .copy(place = place, color = color.getOrElse(WebForms.Grey))
    }

  // The proportion of a picture, `16 : 9`; none for a picture that is shown whole.
  private def cutOf(
      values: Map[String, String],
      there: Option[PictureCut]
  ): Either[EditorError, Option[PictureCut]] =
    val focus = chosen(
      values,
      "looks-cut-focus",
      focusesWith(there.fold(PictureFocus.Center)(_.focus))
    ).getOrElse(PictureFocus.Center)
    values.getOrElse("looks-cut", "").trim match
      case ""    => Right(None)
      case typed =>
        typed.split("[^0-9]+").toVector.filter(_.nonEmpty).map(_.toIntOption) match
          case Vector(Some(width), Some(height))
              if Vector(width, height).forall(part => part >= 1 && part <= 100) =>
            Right(Some(PictureCut(width, height, focus)))
          case _ => Left(ToolbarFailure(text("looks-cut-wrong")))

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
    val pictures = nodes.nonEmpty && nodes.forall(_.isInstanceOf[ImageNode])
    val sheet    = first.get(Backdrop).map(_.sheets.head)
    val ornament = first.get(Ornament)
    val cut      = first.get(PictureCut)
    val weight   = first.get(TextWeight).map(_.weight)
    val shape    = form(
      "looks-title",
      Vector(
        FormSection(
          text("web-looks"),
          boxFields(first) ++ Vector(
            choice("looks-sheet", sheets, sheet.map(cornerOf)),
            colour("looks-sheet-color", sheet.map(_.color), none = "looks-colour-usual"),
            field("looks-width", first.get(MaxWidth).fold("")(most => show(most.width)))
          )
        )
      ) ++ Option.when(pictures)(
        FormSection(
          text("looks-picture"),
          Vector(
            field(
              "looks-cut",
              cut.fold("")(shape => s"${shape.width} : ${shape.height}"),
              "1 : 1",
              "4 : 3",
              "3 : 2",
              "16 : 9",
              "4 : 5"
            ),
            focusField("looks-cut-focus", cut.fold(PictureFocus.Center)(_.focus))
          )
        )
      ) ++ Option.when(!pictures)(
        FormSection(
          text("looks-words"),
          Vector(
            choice(
              "looks-weight",
              weightsWith(weight),
              weight,
              named = weights.exists(_._2 == weight)
            ),
            choice("looks-ornament", ornaments, ornament.map(_.place)),
            colour("looks-ornament-color", ornament.map(_.color), none = "looks-colour-usual")
          )
        )
      ) ++ Option.when(!pictures)(
        FormSection(
          text("looks-links"),
          Vector(
            FormField.Check("looks-button", text("looks-button"), button.isDefined.toString),
            colour("looks-button-fill", button.flatMap(_.fill), none = "looks-button-outline"),
            colour("looks-button-text", button.map(_.text), none = "looks-button-plain"),
            FormField.Check(
              "looks-button-whole",
              text("looks-button-whole"),
              button.exists(_.whole).toString
            ),
            FormField.Check(
              "looks-plain",
              text("looks-plain"),
              first.contains(PlainLinks.propertyId).toString
            )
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
          shown <- cutOf(values, cut)
          steps = Vector[(Boolean, FormatSet => FormatSet)](
            changes(values, before, WebForms.Box*)                      -> box,
            changes(values, before, "looks-sheet", "looks-sheet-color") -> (format =>
              backdropOf(values, format.get(Backdrop))
                .foldLeft(format - Backdrop.propertyId)(_ + _)
            ),
            changes(values, before, "looks-cut", "looks-cut-focus") -> (format =>
              shown.foldLeft(format - PictureCut.propertyId)(_ + _)
            ),
            changes(values, before, "looks-weight") -> (format =>
              chosen(values, "looks-weight", weightsWith(weight)).flatten
                .map(TextWeight(_))
                .foldLeft(format - TextWeight.propertyId)(_ + _)
            ),
            changes(values, before, "looks-ornament", "looks-ornament-color") -> (format =>
              ornamentOf(values, format.get(Ornament))
                .foldLeft(format - Ornament.propertyId)(_ + _)
            ),
            changes(values, before, "looks-plain") -> (format =>
              Option
                .when(values.get("looks-plain").contains("true"))(PlainLinks())
                .foldLeft(format - PlainLinks.propertyId)(_ + _)
            ),
            changes(values, before, "looks-width") -> (format =>
              width
                .filter(_.toEmu > 0)
                .map(MaxWidth(_))
                .foldLeft(format - MaxWidth.propertyId)(_ + _)
            ),
            changes(values, before, WebForms.Button*) -> (format =>
              buttonOf(values, button).foldLeft(format - ButtonLinks.propertyId)(_ + _)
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
      // What the dialog does not ask for stays as it is.
      there
        .getOrElse(ButtonLinks(fill, word))
        .copy(
          fill = fill,
          text = word,
          whole = values.get("looks-button-whole").contains("true")
        )
    }

  private def weightsWith(there: Option[Int]): Vector[(String, Option[Int])] =
    if weights.exists(_._2 == there) then weights
    else weights ++ there.map(weight => weight.toString -> Some(weight))

private[webactions] object WebForms:

  /** The pixels of one share of a grid's columns: a table has widths, not shares. */
  val Share: Int = 100

  /** The widths of a grid's columns as the smallest whole numbers of the same proportion. */
  def sharesOf(widths: Option[Vector[Length]], columns: Int): String =
    val parts = widths.fold(Vector.fill(columns)(1))(
      _.map(width => math.max(math.round(width.toEmu.toDouble / Length.PerPixel).toInt, 1))
    )
    val common = parts.map(BigInt(_)).reduceOption(_.gcd(_)).getOrElse(BigInt(1)).toInt
    parts.map(_ / common).mkString(" : ")

  val Box: Vector[String] = Vector("looks-corners", "looks-shadow")

  val Button: Vector[String] =
    Vector("looks-button", "looks-button-fill", "looks-button-text", "looks-button-whole")

  // What the dialogs begin with where a field is left empty.
  val HalfABand: Int      = 50
  val HeightAbove: Length = Length.pixels(320)
  val Reach: Int          = 40
  val SheetShift: Length  = Length.pixels(16)
  val Grey: Color.Rgb     = Color.rgb(0x808080)

  val ShortLine: Ornament = Ornament(
    OrnamentShape.Line,
    Grey,
    OrnamentPlace.Below,
    width = Length.pixels(48),
    height = Length.pixels(2),
    gap = Length.pixels(12)
  )

  // Whether white reads better on a colour than black, by its brightness as a screen shows it.
  def isDark(colour: Color.Rgb): Boolean =
    def part(shift: Int, share: Int) = ((colour.value >> shift) & 0xff) * share
    part(16, 299) + part(8, 587) + part(0, 114) < 128000
