package io.github.christiantwu.aevum.ui

import android.graphics.Paint
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.HomeLayout
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The home screen drawn small while the studio is open.

/** The preview's corner, in home-screen units, so it shrinks with the picture: about 26 dp on a phone. */
private val FrameCorner = 47.dp

/** How far its shadow falls and how soft it is, in home-screen units. */
private val ShadowFall = 43.dp
private val ShadowBlur = 110.dp

/**
 * A shadow's blur given the way designs write it (twice the spread of the falloff) as Android's
 * shadow radius, which it turns into a spread of 0.577 of itself.
 */
private const val BLUR_TO_RADIUS = 0.5f / 0.57735f

private val CellFill = Color(0xFF12161E)

/**
 * Draws everything inside it, the home screen, small: scaled about the window's middle and moved
 * up into the room above the studio's sheet, on the wallpaper's own copy, inside a rounded frame
 * with a ring and a shadow, on a stage that dims or frosts the rest of the window.
 *
 * Only drawing changes. Every icon, cell, the dock and each widget keep their full-size place in
 * the layout, so nothing that works in window pixels (dragging, the widget picker's spans, glass
 * that registers against the wallpaper by position) sees the studio at all, and each piece of
 * glass renders as it always does before it is drawn small: a true miniature. Touches still land
 * on that full-size layout, which is why the studio covers the whole window while it is up.
 *
 * It is a layer of its own, so a frame of the studio's movement re-records this drawing alone;
 * what it holds keeps its own layers and is drawn again as it is.
 *
 * [sharp] and [frost] are the wallpaper's copies, when Aevum set it. While the Layout page of
 * Home settings is open, the cells of the pages in view are outlined, laid out as [editor] lays
 * them out for [layout]'s grid.
 */
@Composable
fun Modifier.studioPreview(
    studio: StudioState,
    sharp: () -> ImageBitmap?,
    frost: () -> ImageBitmap?,
    skin: Skin,
    editor: HomeEditor,
    layout: () -> HomeLayout,
): Modifier {
    val prefs = LocalAevum.current.prefs
    val density = LocalDensity.current
    // The frame changes shape every frame; one path and one paint are reshaped for each, so a
    // frame of the animation allocates nothing.
    val outline = remember { android.graphics.Path() }
    val hole = remember(outline) { outline.asComposePath() }
    val shadow = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.BLACK } }
    val ring = remember(density) { Stroke(with(density) { 1.dp.toPx() }) }
    val cellLine = remember(density) { Stroke(with(density) { 2.dp.toPx() }) }
    return graphicsLayer().drawWithContent {
        val shown = studio.shown
        if (shown <= 0f) {
            drawContent()
            return@drawWithContent
        }
        val scale = studio.scale
        val shift = studio.shiftY
        // With no room above the sheet the home screen stays full size under it: no stage, no frame.
        val small = scale < 0.999f
        val width = size.width * scale
        val height = size.height * scale
        val left = (size.width - width) / 2f
        val top = (size.height - height) / 2f + shift
        // Square while it is still nearly full size, so the window's own corners are not cut into;
        // square for good when there is no room to draw it small, or a candidate picture under the
        // sheet would show the old wallpaper in each corner.
        val corner = if (small) FrameCorner.toPx() * scale * min(1f, shown / 0.3f) else 0f
        outline.rewind()
        outline.addRoundRect(left, top, left + width, top + height, corner, corner, android.graphics.Path.Direction.CW)

        if (small) {
            clipPath(hole, ClipOp.Difference) {
                drawStudioStage(frost(), skin, shown)
                shadow.setShadowLayer(
                    ShadowBlur.toPx() * scale * BLUR_TO_RADIUS,
                    0f,
                    ShadowFall.toPx() * scale,
                    Color.Black.copy(alpha = 0.5f * shown).toArgb(),
                )
                // Drawn a little inside the frame, so no edge of the shape casting it shows past
                // the frame's own soft edge; only its shadow falls outside.
                val inset = 2f
                drawContext.canvas.nativeCanvas.drawRoundRect(
                    left + inset, top + inset, left + width - inset, top + height - inset, corner, corner, shadow,
                )
            }
        }
        clipPath(hole) {
            withTransform({
                translate(top = shift)
                scale(scale, scale, pivot = center)
            }) {
                sharp()?.let { drawFillWindow(it) }
                // The picture on the carousel shows as the wallpaper would; Home settings is
                // about the home screen itself, so it gives way as the sheet grows.
                drawStudioCandidate(studio, 1f - studio.grow)
                this@drawWithContent.drawContent()
                val grow = studio.grow
                if (grow > 0f && studio.tab == StudioTab.Layout) {
                    val grid = layout()
                    drawCells(editor, grid.columns, grid.rows, prefs.iconSize.dp.toPx(), grow, cellLine)
                }
            }
        }
        if (small) {
            val half = ring.width / 2f
            drawRoundRect(
                Color.White.copy(alpha = 0.38f * min(1f, shown * 4f)),
                topLeft = Offset(left - half, top - half),
                size = Size(width + ring.width, height + ring.width),
                cornerRadius = CornerRadius(corner + half),
                style = ring,
            )
        }
    }
}

/**
 * The carousel's picture over the preview's wallpaper, at [alpha]: the one before it underneath
 * while it fades in, or, going back to the wallpaper itself, the last one fading out.
 */
internal fun DrawScope.drawStudioCandidate(studio: StudioState, alpha: Float) {
    if (alpha <= 0f) return
    val fade = studio.candidateFade
    val from = studio.candidateFrom
    val to = studio.candidate
    if (to != null) {
        if (fade < 1f) from?.let { drawFillWindow(it, alpha) }
        drawFillWindow(to, alpha * fade)
    } else if (fade < 1f) {
        from?.let { drawFillWindow(it, alpha * (1f - fade)) }
    }
}

/**
 * Every cell of the pages in view, outlined, so a change to the grid shows what it does to the
 * room on a page. Placed as [HomeEditor.cellRect] places them, from the same grid and spacing; it
 * is worked out here rather than asked of it, which would make a rectangle per cell per frame.
 */
private fun DrawScope.drawCells(editor: HomeEditor, columns: Int, rows: Int, iconPx: Float, grow: Float, line: Stroke) {
    val grid = editor.grid
    if (grid.isEmpty || columns <= 0 || rows <= 0) return
    val pages = max(1, editor.pagesPerScreen)
    val pageWidth = grid.width / pages
    val inset = pageSideInset(pageWidth, columns, iconPx)
    val cellWidth = pageCellWidth(pageWidth, columns, iconPx)
    val cellHeight = grid.height / rows
    val gap = 4.dp.toPx()
    val radius = CornerRadius(22.dp.toPx())
    val fill = CellFill.copy(alpha = 0.22f * grow)
    val edge = Color.White.copy(alpha = 0.34f * grow)
    val cell = Size((cellWidth - 2f * gap).coerceAtLeast(0f), (cellHeight - 2f * gap).coerceAtLeast(0f))
    for (page in 0 until pages) {
        val pageLeft = grid.left + page * pageWidth + inset
        for (row in 0 until rows) {
            for (col in 0 until columns) {
                val at = Offset(pageLeft + col * cellWidth + gap, grid.top + row * cellHeight + gap)
                drawRoundRect(fill, at, cell, radius)
                drawRoundRect(edge, at, cell, radius, style = line)
            }
        }
    }
}

/**
 * Draws [image] over the whole of what is being drawn the way a wallpaper covers the window:
 * scaled until it fills both ways, centred, the overhang cut off. Everything that shows the
 * wallpaper's copy places it like this, so a picture drawn here lines up with the real one.
 */
internal fun DrawScope.drawFillWindow(image: ImageBitmap, alpha: Float = 1f) {
    val scale = max(size.width / image.width, size.height / image.height)
    val width = image.width * scale
    val height = image.height * scale
    drawImage(
        image,
        dstOffset = IntOffset(((size.width - width) / 2f).roundToInt(), ((size.height - height) / 2f).roundToInt()),
        dstSize = IntSize(width.roundToInt(), height.roundToInt()),
        alpha = alpha,
    )
}
