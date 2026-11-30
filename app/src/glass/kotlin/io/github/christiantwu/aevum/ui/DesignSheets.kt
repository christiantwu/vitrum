package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// The full-screen pickers (widgets, wallpapers) in Vitrum: glass sheets over the wallpaper.

@Composable
internal fun PickerSheetBackdrop(frosted: ImageBitmap?, top: Dp) {
    if (frosted != null) {
        // Liquid glass, like the launcher: a sheet that stops just under the status bar.
        val sheetTop = top + 6.dp
        val sheetTopPx = with(LocalDensity.current) { sheetTop.toPx() }
        Box(
            Modifier
                .fillMaxSize()
                .padding(top = sheetTop)
                .frostedGlass(RoundedCornerShape(topStart = 36.dp, topEnd = 36.dp), frosted, top = { sheetTopPx }),
        )
    } else {
        SheetBackdrop(frosted, dim = 0.38f)
    }
}

/** On the glass sheet the list stays inside it and dissolves at its top edge. */
internal fun Modifier.pickerSheetList(frosted: ImageBitmap?, top: Dp): Modifier =
    if (frosted != null) {
        padding(top = top + 6.dp)
            .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
            .fadeTop(24.dp)
    } else {
        this
    }

internal fun pickerListTop(frosted: ImageBitmap?, top: Dp): Dp = if (frosted != null) 24.dp else top + 20.dp

/** A wallpaper collection's name. */
@Composable
internal fun CollectionHeading(collection: String) {
    Text(
        collection,
        color = skin.onSurface.copy(alpha = 0.85f),
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp, start = 4.dp),
    )
}

/** A field or card on a picker sheet: a light plate of glass. [fill] is Material You's. */
internal fun Modifier.sheetPlate(shape: Shape, fill: Color): Modifier = glassPlate(shape)

/**
 * A light plate of glass for things that sit on a glass sheet (cards, fields): faintly filled, with
 * a rim lit from the top-left. Drawn, not refracted, so a scrolling list of them costs nothing.
 */
private fun Modifier.glassPlate(shape: Shape): Modifier =
    clip(shape)
        .background(Color.White.copy(alpha = 0.09f))
        .border(
            1.dp,
            Brush.linearGradient(
                0f to Color.White.copy(alpha = 0.55f),
                0.3f to Color.White.copy(alpha = 0.12f),
                0.7f to Color.White.copy(alpha = 0.04f),
                1f to Color.White.copy(alpha = 0.28f),
            ),
            shape,
        )
