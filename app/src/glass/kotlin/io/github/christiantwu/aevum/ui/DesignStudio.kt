package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.christiantwu.aevum.LocalAevum
import kotlin.math.roundToInt

// The studio in Vitrum: a frosted stage around the small home screen, a sheet of dark glass, and
// the Glass page of Home settings.

private val StageDim = Color(0xFF080A0E)
private val SheetTint = Color(0xFF12161E)

/**
 * How much of [SheetTint] lies in the sheet's glass. The sheet carries text over any wallpaper,
 * so it is darker than the launcher's; the glass adds its own tint on top of this.
 */
private const val SHEET_TINT_ALPHA = 0.50f

/**
 * What is around the small home screen, as far in as [reveal]: the wallpaper frosted, when there
 * is a copy of it ([frost]), and dimmed, so the preview is the sharp thing on the screen.
 */
internal fun DrawScope.drawStudioStage(frost: ImageBitmap?, skin: Skin, reveal: Float) {
    frost?.let { drawFillWindow(it, alpha = reveal) }
    drawRect(StageDim, alpha = 0.54f * reveal)
}

/**
 * The sheet's surface, [height] tall along the bottom edge: glass over the frosted wallpaper, or
 * the quiet plate when there is no copy of the wallpaper to look through. [top] is where its top
 * edge is on screen, read while drawing, and [layerBlock] moves it; the glass needs both to keep
 * the picture behind it in register.
 */
@Composable
internal fun BoxScope.StudioSheetSurface(frosted: ImageBitmap?, height: Dp, top: () -> Float, layerBlock: GraphicsLayerScope.() -> Unit) {
    val shape = RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp)
    val placed = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(height)
    Box(
        if (frosted != null) {
            placed.frostedGlass(shape, frosted, top, layerBlock, extra = { drawRect(SheetTint, alpha = SHEET_TINT_ALPHA) })
        } else {
            placed.panel(shape, color = skin.surface, elevation = 0.dp, refraction = false, layerBlock = layerBlock)
        },
    )
}

/** Vitrum's page of Home settings: its glass. */
internal fun studioDesignTab(): StudioTabSpec = GlassTab

/** The page's name column, wide enough for "Transparency". */
private val LabelWidth = 104.dp

// One page for the life of the app, so the tab bar and the page switcher see the same one each time.
private val GlassTab = StudioTabSpec("Glass", StudioGlyphs.Drop) {
    val prefs = LocalAevum.current.prefs
    StudioRow("Glass icons", LabelWidth) {
        StudioSwitch(prefs.glassIcons, "Glass icons") { prefs.glassIcons = it }
    }
    StudioRow("Transparency", LabelWidth) {
        // Twenty-one values: every glass surface on screen is redone at each one while the thumb
        // moves, and a finer scale would show no difference for it.
        StudioSlider(
            value = prefs.glassClarity,
            range = 0f..1f,
            steps = 19,
            valueText = (prefs.glassClarity * 100f).roundToInt().toString(),
            description = "Transparency",
            valueWidth = 32.dp,
            onChange = { prefs.glassClarity = quantized(it, 0.05f) },
            onFinished = prefs::saveGlassClarity,
        )
    }
    IconThemeRow(LabelWidth)
    // Where search comes from when the home screen is pulled down: out of the camera, or as one
    // panel for anyone who would rather it did not.
    StudioSegmentsRow("Search", LabelWidth, SearchArrivals, if (prefs.searchAsPanel) 1 else 0) {
        prefs.searchAsPanel = it == 1
    }
}

private val SearchArrivals = listOf("Camera", "Panel")
