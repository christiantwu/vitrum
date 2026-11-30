package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.lerp

// The article reader in Vitrum: the card's glass carries on into the sheet.

internal const val READER_SCRIM_ALPHA = 0.38f

/** Over the frosted wallpaper the sheet has no fill of its own; without one, as in Material You. */
internal fun Modifier.readerSheetFill(frosted: ImageBitmap?, from: Color, to: Color, progress: () -> Float): Modifier =
    if (frosted != null) {
        this
    } else {
        drawBehind {
            val e = progress().coerceIn(0f, 1f)
            drawRect(lerp(from, to, e * e * (3f - 2f * e)))
        }
    }

@Composable
internal fun ReaderSheetBackdrop(frosted: ImageBitmap?, progress: () -> Float) {
    if (frosted == null) return
    // The same frosted wallpaper the feed page sits on, so the card's glass carries on.
    Image(frosted, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
    // From the card's tint to a darker one that long reading needs.
    Box(Modifier.fillMaxSize().graphicsLayer { alpha = 0.36f + 0.2f * progress().coerceIn(0f, 1f) }.background(Color.Black))
}

internal fun readerLabelColor(current: Skin): Color = Color.White.copy(alpha = 0.75f)

internal fun readerLinkColor(current: Skin): Color = Color(0xFF9FD0FF)

/** Solid enough to read over the article scrolling beneath it. */
internal fun Modifier.readerPillPlate(shape: Shape, current: Skin): Modifier =
    clip(shape).background(Color(0xF0262A31)).border(1.dp, Color.White.copy(alpha = 0.22f), shape)
