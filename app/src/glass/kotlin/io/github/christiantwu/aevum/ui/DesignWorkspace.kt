package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.kyant.backdrop.effects.lens
import io.github.christiantwu.aevum.LocalAevum

// Vitrum's page marks, folder plates and category cards.

/** One page's mark under the home screen: a dot, or a short bar for the left page. */
@Composable
internal fun PageMark(here: Boolean, leftPage: Boolean) {
    Box(
        Modifier
            .padding(horizontal = 4.dp)
            // The left page is marked by a short bar instead of a dot.
            .size(width = if (leftPage) 12.dp else 6.dp, height = 6.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (here) 0.95f else 0.4f)),
    )
}

/**
 * A folder's face at rest: lensed, in the icon's own shape (the lens bends along the nearest
 * rounded square). [grow], when given, is how much larger than that it is drawn, read while
 * drawing: an app is held over it.
 */
@Composable
internal fun Modifier.folderGlyphPlate(grow: (() -> Float)? = null): Modifier {
    val env = LocalAevum.current
    val tint = Color.White.copy(alpha = (0.24f * glassTintScale(env.prefs.glassClarity)).coerceIn(0.06f, 0.72f))
    val lens = remember(env.prefs.iconShape) { env.prefs.iconShape.lensShape() }
    val sized = if (grow == null) {
        this
    } else {
        graphicsLayer {
            val s = grow()
            scaleX = s
            scaleY = s
        }
    }
    return sized.clip(rememberIconMask()).lensedPlate(
        shape = { lens },
        tint = {
            // Asked for here so the lens is drawn again each frame the plate grows or closes: a
            // layer scaling does not redraw what is in it, and the wallpaper in the plate would
            // stretch with it instead of staying where it is on the screen.
            grow?.invoke()
            tint
        },
    )
}

/** What the open plate's tint deepens to, behind its labels. */
private val OpenTint = Color.Black.copy(alpha = 0.22f)

/** The faint white a category card is tinted in glass; nothing in Material You. */
@Composable
private fun categoryCardTint(): Color =
    Color.White.copy(alpha = (0.14f * glassTintScale(LocalAevum.current.prefs.glassClarity)).coerceIn(0.06f, 0.34f))

/** A category card's surface: lensed glass over the blurred wallpaper (the launcher's own). */
@Composable
internal fun Modifier.categoryCardSurface(): Modifier {
    val tint = categoryCardTint()
    return lensedPlate(shape = { CategoryCardShape }, tint = { tint })
}

/** The open category's plate: the card itself, its tint deepening a little as it opens, for the labels. */
@Composable
internal fun Modifier.categoryOpenSurface(progress: () -> Float): Modifier {
    val cardTint = categoryCardTint()
    return lensedPlate(shape = { CategoryCardShape }, tint = { lerp(cardTint, OpenTint, progress().coerceIn(0f, 1f)) })
}
