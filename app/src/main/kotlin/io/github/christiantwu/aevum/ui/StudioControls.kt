package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.shadow.Shadow
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.icons.IconShape

// What the studio's sheet is built from: its glyphs, its two bars, and the controls of Home
// settings. Each control is one row high (48 dp) and takes its colours from the skin, so the same
// ones sit on Vitrum's glass and on Aevum's tonal sheet.

/** The room the sheet's content keeps at each side. */
internal val StudioSide = 15.dp

/** How far apart the rows of a page of settings sit. */
internal val StudioRowGap = 12.dp

private val BarShape = RoundedCornerShape(28.dp)
private val RowShape = RoundedCornerShape(24.dp)
private val SegmentShape = RoundedCornerShape(22.dp)
private val ChipShape = RoundedCornerShape(18.dp)
private val TileShape = RoundedCornerShape(14.dp)

/** How the plate behind a choice gets to the next one, and a switch's thumb across: quick, no bounce. */
private val Slide = spring<Float>(dampingRatio = 1f, stiffness = 700f)

// ---------------------------------------------------------------------------------------------
// Glyphs
// ---------------------------------------------------------------------------------------------

/**
 * A small line drawing on a 24-unit box, given as path data and stroked [stroke] units wide with
 * round ends and corners. The sheet needs a dozen of them, which is not worth an icon library:
 * each is one path, read the first time it is drawn and kept.
 */
class StudioGlyph(internal val pathData: String, val stroke: Float = 1.9f) {
    internal val path: Path by lazy(LazyThreadSafetyMode.NONE) { PathParser().parsePathString(pathData).toPath() }
    internal val style = Stroke(stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)
}

/** One rounded tile of the Widgets glyph, from where its top edge leaves the top-left corner. */
private const val TILE =
    "h3.5a1.75 1.75 0 0 1 1.75 1.75v3.5a1.75 1.75 0 0 1-1.75 1.75h-3.5a1.75 1.75 0 0 1-1.75-1.75v-3.5a1.75 1.75 0 0 1 1.75-1.75z"

/** A dot of the Palette and More glyphs, drawn from its right-hand edge. */
private const val DOT = "a1 1 0 1 1-2 0a1 1 0 0 1 2 0z"

object StudioGlyphs {
    val Photos = StudioGlyph(
        "M6.5 4.5h11a3 3 0 0 1 3 3v9a3 3 0 0 1-3 3h-11a3 3 0 0 1-3-3v-9a3 3 0 0 1 3-3z " +
            "M10.75 10a1.75 1.75 0 1 1-3.5 0a1.75 1.75 0 0 1 3.5 0z M4 17l5-4.5 3.5 3 3-2.5 4.5 4",
    )
    val Widgets = StudioGlyph("M5.25 3.5$TILE M5.25 13.5$TILE M15.25 13.5$TILE M17 2.8l4.2 4.2-4.2 4.2-4.2-4.2z")
    val Settings = StudioGlyph(
        "M4 8h8M17 8h3M4 16h3M12 16h8 M17 8a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0z M12 16a2.5 2.5 0 1 1-5 0a2.5 2.5 0 0 1 5 0z",
    )
    val Wallpaper = StudioGlyph(
        "M9 3h6a3 3 0 0 1 3 3v12a3 3 0 0 1-3 3h-6a3 3 0 0 1-3-3v-12a3 3 0 0 1 3-3z M6.5 16l3.5-3.5 2.5 2.5 2-2 3 3",
    )
    val Layout = StudioGlyph(
        "M7 3.5h10a3.5 3.5 0 0 1 3.5 3.5v10a3.5 3.5 0 0 1-3.5 3.5h-10a3.5 3.5 0 0 1-3.5-3.5v-10a3.5 3.5 0 0 1 3.5-3.5z " +
            "M3.5 9.5h17M3.5 14.5h17M9.5 3.5v17M14.5 3.5v17",
    )

    /** Vitrum's page of Home settings. */
    val Drop = StudioGlyph("M12 3.5c3.2 3.6 6 6.6 6 10a6 6 0 0 1-12 0c0-3.4 2.8-6.4 6-10z M9 14a3 3 0 0 0 2.5 2.9")

    /** Aevum's page of Home settings. */
    val Palette = StudioGlyph(
        "M12 3.5a8.5 8.5 0 1 0 0 17c1.2 0 2-.9 2-2 0-.6-.2-1-.5-1.4-.3-.4-.5-.8-.5-1.3 0-1 .8-1.8 1.8-1.8H17a3.5 3.5 0 0 0 3.5-3.5c0-3.9-3.8-7-8.5-7z " +
            "M8.5 11.5$DOT M11.5 7.5$DOT M16 8$DOT",
    )
    val More = StudioGlyph("M6.5 12$DOT M13 12$DOT M19.5 12$DOT", stroke = 2f)
    val Minus = StudioGlyph("M5 12h14", stroke = 2f)
    val Plus = StudioGlyph("M12 5v14M5 12h14", stroke = 2f)
}

/** [glyph] drawn [size] across in [color]. It says nothing to a screen reader: its label does. */
@Composable
fun Glyph(glyph: StudioGlyph, color: Color, size: Dp = 20.dp) {
    Spacer(
        Modifier.size(size).drawBehind {
            scale(this.size.minDimension / 24f, pivot = Offset.Zero) { drawPath(glyph.path, color, style = glyph.style) }
        },
    )
}

// ---------------------------------------------------------------------------------------------
// Text
// ---------------------------------------------------------------------------------------------

/**
 * A line of the sheet's text: one line, cut with an ellipsis when it does not fit, at the size
 * and line height the sheet was drawn with. [tabular] gives every digit the same width, so a
 * number that changes under a finger does not shift what is beside it. Given [smallest], it
 * shrinks toward that size before it is cut.
 */
@Composable
internal fun StudioText(
    text: String,
    size: TextUnit,
    line: TextUnit,
    color: Color,
    modifier: Modifier = Modifier,
    weight: FontWeight = FontWeight.Medium,
    align: TextAlign? = null,
    tabular: Boolean = false,
    smallest: TextUnit? = null,
) {
    val base = LocalTextStyle.current
    Text(
        text,
        modifier = modifier,
        color = color,
        fontSize = size,
        autoSize = smallest?.let { TextAutoSize.StepBased(minFontSize = it, maxFontSize = size) },
        fontWeight = weight,
        // The theme's body text is set a little loose; these rows have no room for it.
        letterSpacing = 0.sp,
        textAlign = align,
        lineHeight = line,
        overflow = TextOverflow.Ellipsis,
        maxLines = 1,
        style = if (tabular) remember(base) { base.copy(fontFeatureSettings = "tnum") } else base,
    )
}

// ---------------------------------------------------------------------------------------------
// The sheet's bars
// ---------------------------------------------------------------------------------------------

/** The grip at the top of the sheet: it can be dragged down. */
@Composable
fun StudioHandle() {
    Box(Modifier.size(width = 36.dp, height = 4.dp).background(skin.onSurface.copy(alpha = 0.5f), RoundedCornerShape(2.dp)))
}

/**
 * The plate behind the chosen one of [count] equal cells that sit [pad] in from the edges and
 * [gap] apart. [at] is which cell, read while drawing, so the plate can slide from one to the
 * next without anything being rebuilt. It runs from the right where the cells do.
 */
private fun Modifier.chosenPlate(count: Int, pad: Dp, gap: Dp, color: Color, at: () -> Float): Modifier = drawBehind {
    if (count <= 0) return@drawBehind
    val inset = pad.toPx()
    val between = gap.toPx()
    val cell = (size.width - 2f * inset - between * (count - 1)) / count
    val along = inset + at() * (cell + between)
    val left = if (layoutDirection == LayoutDirection.Rtl) size.width - along - cell else along
    val height = size.height - 2f * inset
    drawRoundRect(color, Offset(left, inset), Size(cell, height), CornerRadius(height / 2f))
}

/** The pages of Home settings, one of them chosen: a glyph over its name each. */
@Composable
fun StudioTabBar(tabs: List<Pair<String, StudioGlyph>>, selected: Int, onSelect: (Int) -> Unit) {
    val current = skin
    val at by animateFloatAsState(selected.toFloat(), Slide, label = "tab")
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .sheetPlate(BarShape, current.field)
            .chosenPlate(tabs.size, 4.dp, 4.dp, current.chosen) { at }
            // Three for the bar's own inset and one for the rim Vitrum draws inside its edge, which
            // leaves each tab 48 high.
            .padding(4.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        tabs.forEachIndexed { index, (label, glyph) ->
            val on = index == selected
            val ink = if (on) current.onChosen else current.onSurface
            Column(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RowShape)
                    .selectable(
                        selected = on,
                        interactionSource = null,
                        indication = ripple(color = ink),
                        role = Role.Tab,
                        onClick = { onSelect(index) },
                    ),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Glyph(glyph, ink)
                Spacer(Modifier.height(2.dp))
                StudioText(label, 13.sp, 16.sp, ink, weight = if (on) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

/** The wallpaper sheet's buttons, side by side with a hairline between: a glyph beside its name each. */
@Composable
fun StudioActionBar(actions: List<Triple<String, StudioGlyph, () -> Unit>>) {
    val current = skin
    val ink = current.onSurface
    Row(
        Modifier.fillMaxWidth().height(56.dp).sheetPlate(BarShape, current.field).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        actions.forEachIndexed { index, (label, glyph, onClick) ->
            if (index > 0) Box(Modifier.size(width = 1.dp, height = 20.dp).background(ink.copy(alpha = 0.16f)))
            Row(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RowShape)
                    .clickable(interactionSource = null, indication = ripple(color = ink), role = Role.Button, onClick = onClick)
                    .padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Glyph(glyph, ink)
                Spacer(Modifier.width(8.dp))
                StudioText(label, 15.sp, 20.sp, ink)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Home settings
// ---------------------------------------------------------------------------------------------

/**
 * One page of Home settings: its name and glyph in the tab bar, and its rows. A class and not a
 * composable so that each app can hand over its own page whole.
 */
class StudioTabSpec(val label: String, val glyph: StudioGlyph, val content: @Composable ColumnScope.() -> Unit)

/** Between a row's name and its control. */
private val RowLabelGap = 12.dp

/**
 * One setting: its name at the start, its control filling the rest. [labelWidth] is the same for
 * every row of a page, so their controls line up; a control narrower than the rest sits at the end.
 */
@Composable
fun StudioRow(label: String, labelWidth: Dp = 80.dp, content: @Composable RowScope.() -> Unit) {
    // The width was measured for text at its standard size. With larger text every name on the
    // page would be cut short, so the column widens with it.
    val wider = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        StudioText(label, 16.sp, 20.sp, skin.onSurface, Modifier.width(labelWidth * wider))
        Spacer(Modifier.width(RowLabelGap))
        Row(
            Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically,
            content = content,
        )
    }
}

/** The bed's inset around its segments, the gap between them, and each one's room either side of its word. */
private val SegmentInset = 2.dp
private val SegmentGap = 2.dp
private val SegmentPad = 4.dp

/** One choice out of a few, side by side on one bed; the chosen one's plate slides to it. */
@Composable
fun StudioSegments(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val current = skin
    val at by animateFloatAsState(selected.toFloat(), Slide, label = "segment")
    Row(
        modifier
            .height(48.dp)
            .background(current.field, RowShape)
            .chosenPlate(labels.size, SegmentInset, SegmentGap, current.chosen) { at }
            .padding(SegmentInset)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(SegmentGap),
    ) {
        labels.forEachIndexed { index, label ->
            val on = index == selected
            // The words change colour at once while the plate is still on its way: a colour that
            // followed the plate would rebuild every label on every frame of the slide.
            val ink = if (on) current.onChosen else current.onSurface
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(SegmentShape)
                    .selectable(
                        selected = on,
                        interactionSource = null,
                        indication = ripple(color = ink),
                        role = Role.RadioButton,
                        onClick = { onSelect(index) },
                    )
                    .padding(horizontal = SegmentPad),
                contentAlignment = Alignment.Center,
            ) {
                StudioText(label, 15.sp, 20.sp, ink, weight = if (on) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

/**
 * A setting that is a choice of [labels], named [label]: segments beside the name, as in
 * [StudioRow], when every word fits its segment there, and otherwise across the page under the
 * name. Larger text or a narrow phone can leave a third of what is beside the name too small for
 * a long word, and a choice cut short to "Grays…" cannot be read.
 */
@Composable
fun StudioSegmentsRow(label: String, labelWidth: Dp, labels: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val base = LocalTextStyle.current
    // Measured as the chosen word is set, the boldest of the two weights a segment uses.
    val widest = remember(labels, base, measurer) {
        val style = base.copy(fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp)
        labels.maxOfOrNull { measurer.measure(it, style, maxLines = 1, softWrap = false).size.width } ?: 0
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wider = density.fontScale.coerceAtLeast(1f)
        val beside = maxWidth - labelWidth * wider - RowLabelGap
        val count = labels.size.coerceAtLeast(1)
        val room = (beside - SegmentInset * 2 - SegmentGap * (count - 1)) / count - SegmentPad * 2
        if (with(density) { widest.toDp() } <= room) {
            StudioRow(label, labelWidth) { StudioSegments(labels, selected, onSelect, Modifier.weight(1f)) }
        } else {
            Column(Modifier.fillMaxWidth()) {
                StudioText(label, 16.sp, 20.sp, skin.onSurface)
                Spacer(Modifier.height(8.dp))
                StudioSegments(labels, selected, onSelect, Modifier.fillMaxWidth())
            }
        }
    }
}

/** A count with − and + either side. At either end of [range] that button goes faint and stops answering. */
@Composable
fun StudioStepper(label: String, value: Int, range: IntRange, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    val current = skin
    val what = label.lowercase()
    // Minus stays on the left and plus on the right in right-to-left text too: digits read the
    // same way everywhere, and a mirrored stepper would count the wrong way round.
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Row(modifier.height(48.dp).clip(RowShape).background(current.field), verticalAlignment = Alignment.CenterVertically) {
            StepButton(StudioGlyphs.Minus, "Fewer $what", value > range.first, PaddingValues(start = 4.dp)) { onChange(value - 1) }
            Column(
                // Read as one thing, and read again when a step changes it.
                Modifier.weight(1f).clearAndSetSemantics {
                    contentDescription = "$label, $value"
                    liveRegion = LiveRegionMode.Polite
                },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                StudioText(value.toString(), 17.sp, 20.sp, current.onSurface, weight = FontWeight.SemiBold, tabular = true)
                // On a 360 dp phone the caption has about 43 dp, a few short of "Columns" at full
                // size; smaller beats cut.
                StudioText(label, 13.sp, 16.sp, current.onSurface.copy(alpha = 0.72f), weight = FontWeight.Normal, smallest = 10.sp)
            }
            StepButton(StudioGlyphs.Plus, "More $what", value < range.last, PaddingValues(end = 4.dp)) { onChange(value + 1) }
        }
    }
}

/** [inset] nudges the glyph in from the bed's rounded end. */
@Composable
private fun StepButton(glyph: StudioGlyph, description: String, enabled: Boolean, inset: PaddingValues, onClick: () -> Unit) {
    val ink = skin.onSurface
    Box(
        Modifier
            .width(36.dp)
            .fillMaxHeight()
            .clickable(interactionSource = null, indication = ripple(color = ink), enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description }
            .padding(inset),
        contentAlignment = Alignment.Center,
    ) {
        Glyph(glyph, ink.copy(alpha = if (enabled) 1f else 0.35f), 16.dp)
    }
}

private val ThumbShadow = Shadow(radius = 8.dp, color = Color.Black, offset = DpOffset(0.dp, 2.dp), alpha = 0.4f)

/**
 * A slider with its value written beside it. [steps] is how many values lie between the ends of
 * [range]; they are not marked on the track. [onChange] is called as the thumb moves and
 * [onFinished] when it is let go, which is when a setting that is costly to save gets saved.
 * A screen reader hears [description] and [valueText].
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StudioSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    valueText: String,
    description: String,
    valueWidth: Dp = 24.dp,
    onChange: (Float) -> Unit,
    onFinished: () -> Unit,
) {
    val ink = skin.onSurface
    val faint = ink.copy(alpha = 0.24f)
    val wider = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = value,
            onValueChange = onChange,
            modifier = Modifier.weight(1f).semantics {
                contentDescription = description
                stateDescription = valueText
            },
            onValueChangeFinished = onFinished,
            steps = steps,
            valueRange = range,
            thumb = { Box(Modifier.size(24.dp).dropShadow(CircleShape, ThumbShadow).background(ink, CircleShape)) },
            track = { state ->
                Box(
                    Modifier.fillMaxWidth().height(6.dp).drawBehind {
                        // The slider lays the track out half a thumb short at each end, so the
                        // thumb's middle can reach both. Drawn that short, the line would stop
                        // inside the thumb at the ends; it runs on under it to the slider's edges.
                        val over = 12.dp.toPx()
                        val round = CornerRadius(size.height / 2f)
                        val span = state.valueRange.endInclusive - state.valueRange.start
                        val fraction = if (span > 0f) ((state.value - state.valueRange.start) / span).coerceIn(0f, 1f) else 0f
                        drawRoundRect(faint, Offset(-over, 0f), Size(size.width + 2f * over, size.height), round)
                        val filled = over + fraction * size.width
                        val left = if (layoutDirection == LayoutDirection.Rtl) size.width + over - filled else -over
                        drawRoundRect(ink, Offset(left, 0f), Size(filled, size.height), round)
                    },
                )
            },
        )
        Spacer(Modifier.width(12.dp))
        // The slider already says its value; said twice it is only noise.
        StudioText(
            valueText, 16.sp, 20.sp, ink,
            Modifier.width(valueWidth * wider).clearAndSetSemantics { },
            align = TextAlign.End,
            tabular = true,
        )
    }
}

/** On or off. A screen reader hears [description], since the row's name is a separate piece of text. */
@Composable
fun StudioSwitch(checked: Boolean, description: String, onChange: (Boolean) -> Unit) {
    val current = skin
    val off = current.onSurface.copy(alpha = 0.72f)
    val on by animateFloatAsState(if (checked) 1f else 0f, Slide, label = "switch")
    Spacer(
        Modifier
            // No ripple: the thumb crossing over is the answer to the tap.
            .toggleable(value = checked, interactionSource = null, indication = null, role = Role.Switch, onValueChange = onChange)
            .semantics { contentDescription = description }
            .size(width = 52.dp, height = 32.dp)
            .drawBehind {
                val t = on.coerceIn(0f, 1f)
                drawRoundRect(lerp(current.field, current.chosen, t), cornerRadius = CornerRadius(size.height / 2f))
                val along = size.height / 2f + t * (size.width - size.height)
                val x = if (layoutDirection == LayoutDirection.Rtl) size.width - along else along
                drawCircle(lerp(off, current.onChosen, t), 12.dp.toPx(), Offset(x, size.height / 2f))
            },
    )
}

/** Every icon shape as a tile showing it, the one in use chosen. */
@Composable
fun StudioShapes(selected: IconShape, onSelect: (IconShape) -> Unit) {
    val current = skin
    val across = with(LocalDensity.current) { 22.dp.toPx() }
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconShape.entries.forEach { shape ->
            val on = shape == selected
            val ink = if (on) current.onChosen else current.onSurface
            val outline = remember(shape, across) { shape.path(across).asComposePath() }
            Spacer(
                Modifier
                    .weight(1f)
                    .height(48.dp)
                    .clip(TileShape)
                    .background(if (on) current.chosen else current.field)
                    .selectable(
                        selected = on,
                        interactionSource = null,
                        indication = ripple(color = ink),
                        role = Role.RadioButton,
                        onClick = { onSelect(shape) },
                    )
                    .semantics { contentDescription = shape.label }
                    .drawBehind {
                        translate((size.width - across) / 2f, (size.height - across) / 2f) { drawPath(outline, ink) }
                    },
            )
        }
    }
}

/** A small pill that is on or off: one of several that can each be on. */
@Composable
fun StudioChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val current = skin
    val ink = if (selected) current.onChosen else current.onSurface
    Box(
        Modifier
            .height(36.dp)
            .clip(ChipShape)
            .background(if (selected) current.chosen else current.field)
            .toggleable(
                value = selected,
                interactionSource = null,
                indication = ripple(color = ink),
                role = Role.Checkbox,
                onValueChange = { onClick() },
            )
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        StudioText(label, 14.sp, 20.sp, ink)
    }
}

/**
 * A button one row high. [chosen] puts it in the colours of a made choice, for a second tap that
 * confirms the first; [quiet] writes it fainter, for something already done that can still be
 * opened. Not [enabled], it is fainter still and does nothing.
 */
@Composable
fun StudioPill(
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    chosen: Boolean = false,
    quiet: Boolean = false,
    onClick: () -> Unit,
) {
    val current = skin
    val full = if (chosen) current.onChosen else current.onSurface
    val ink = when {
        !enabled -> full.copy(alpha = 0.35f)
        quiet -> full.copy(alpha = 0.72f)
        else -> full
    }
    Box(
        modifier
            .height(48.dp)
            .clip(RowShape)
            .background(if (chosen) current.chosen else current.field)
            .clickable(interactionSource = null, indication = ripple(color = ink), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        StudioText(text, 15.sp, 20.sp, ink)
    }
}
