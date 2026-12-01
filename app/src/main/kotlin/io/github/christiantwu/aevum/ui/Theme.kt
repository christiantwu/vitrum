package io.github.christiantwu.aevum.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import io.github.christiantwu.aevum.data.Prefs
import io.github.christiantwu.aevum.icons.IconStyle

/**
 * Everything a surface needs to know to draw itself. Each app has one skin, made by its own
 * rememberSkin (its design's ui/DesignTheme.kt), and the two share nothing but this shape:
 *
 * - **Aevum**, Material You in a "tonal depth" treatment: colour roles taken from the wallpaper by
 *   the system, light or dark to match it, and surfaces that sit at different heights. Raised
 *   things catch light on their top edge and cast a soft shadow; wells are pressed in; the most
 *   important raised things glow faintly in the accent colour.
 * - **Vitrum**, liquid glass: always light-on-dark, panels that blur and refract what is
 *   behind them.
 *
 * Composables ask the skin for a role ("a card", "text on a surface") and never name a colour.
 */
@Immutable
class Skin(
    val dark: Boolean,
    /** Full-screen surfaces: the backdrop of the left page, pickers. */
    val surface: Color,
    /** A sheet lifted over the home screen: search, the app launcher, the dock shelf. */
    val sheet: Color,
    /** Cards, menus and panels, on a surface or straight over the wallpaper. */
    val card: Color,
    /** The topmost layer: a card on a card, the selected segment of a switch. */
    val raised: Color,
    /** Text fields and rows inside a card or on a surface; in tonal depth, a pressed-in well. */
    val field: Color,
    val pill: Color,
    val onPill: Color,
    val pillSelected: Color,
    val onPillSelected: Color,
    /** The selected segment, tab or tile in a control, and what is written on it. */
    val chosen: Color,
    val onChosen: Color,
    /** Text and glyphs on any of the above. Fade it with alpha for secondary text. */
    val onSurface: Color,
    val accent: Color,
    val onAccent: Color,
    /** A filled block in the theme colour (a feed card with no picture), and text on it. */
    val accentBlock: Color,
    val onAccentBlock: Color,
    /** Destructive text. */
    val danger: Color,
    /** The "remove" target when an icon is over it. */
    val dangerFill: Color,
    val onDangerFill: Color,
    val folder: Color,
    /** Strokes that mark something: the drop target, the resize frame. */
    val outline: Color,
    /** Dims what is behind a modal panel. */
    val scrim: Color,
    /** The light a raised surface catches along its top edge. */
    val highlight: Color,
    val shadow: Color,
    val shadowAlpha: Float,
    /** How strongly the accent glows under raised shelves and around focused wells. */
    val glowAlpha: Float,
    /** How far the home screen dims behind a sheet. */
    val homeDim: Float,
    /** Icons that should draw the eye: the home screen, the dock, suggestions. */
    val iconAccent: IconStyle,
    /** Icons in long lists, a step quieter. */
    val iconQuiet: IconStyle,
)

val LocalSkin = staticCompositionLocalOf<Skin> { error("no skin") }

val skin: Skin
    @Composable @ReadOnlyComposable get() = LocalSkin.current

@Composable
fun AevumTheme(prefs: Prefs, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    // Each app's design decides: Material You follows the system, glass is always light-on-dark.
    val dark = skinIsDark()
    val scheme = remember(context, configuration, dark) {
        runCatching { if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context) }
            .getOrElse { if (dark) darkColorScheme() else lightColorScheme() }
    }
    val current = rememberSkin(scheme, dark, prefs)
    MaterialTheme(colorScheme = scheme) {
        CompositionLocalProvider(LocalSkin provides current, content = content)
    }
}

/**
 * Fades content out over its top [height], so a scrolling list dissolves at an edge instead of
 * being cut. Needs an offscreen layer underneath it (CompositingStrategy.Offscreen) to blend into.
 */
fun Modifier.fadeTop(height: Dp): Modifier = drawWithContent {
    drawContent()
    drawRect(
        Brush.verticalGradient(0f to Color.Transparent, 1f to Color.Black, startY = 0f, endY = height.toPx()),
        blendMode = BlendMode.DstIn,
    )
}
