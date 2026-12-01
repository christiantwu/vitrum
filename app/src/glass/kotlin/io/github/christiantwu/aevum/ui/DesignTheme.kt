package io.github.christiantwu.aevum.ui

import androidx.compose.material3.ColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import io.github.christiantwu.aevum.data.Prefs
import io.github.christiantwu.aevum.icons.IconStyle
import io.github.christiantwu.aevum.icons.IconTheme

// Vitrum's skin: always light-on-dark, the accent taken from the wallpaper.

/** Glass is always light-on-dark. */
@Composable
internal fun skinIsDark(): Boolean = true

@Composable
internal fun rememberSkin(scheme: ColorScheme, dark: Boolean, prefs: Prefs): Skin {
    val glassIcons = prefs.glassIcons
    val iconTheme = prefs.iconTheme
    val context = LocalContext.current
    // Shared code relies on this skin being dark, and on iconAccent and iconQuiet being the same
    // style (the category folders draw iconQuiet). Change either and give those places a hook.
    return remember(scheme, dark, glassIcons, iconTheme) {
        // Wallpaper icons take AOSP's own pair for themed icons in the dark, read with the scheme,
        // which is rebuilt whenever the palette can have changed. The plate is opaque under the
        // rim. Outside Wallpaper the style holds no colour, so a new palette re-renders nothing.
        val wallpaper = iconTheme == IconTheme.Wallpaper
        val plate = if (wallpaper) context.getColor(android.R.color.system_accent2_800) else 0
        val icons = IconStyle(
            theme = iconTheme,
            plateTop = plate,
            plateBottom = plate,
            glyph = if (wallpaper) context.getColor(android.R.color.system_accent1_200) else 0,
            glassRim = glassIcons,
        )
        Skin(
            dark = true,
            surface = Color(0xFF14171C),
            sheet = Color(0xFF14171C),
            card = Color.Black.copy(alpha = 0.36f),
            raised = Color.White.copy(alpha = 0.14f),
            field = Color.White.copy(alpha = 0.12f),
            pill = Color.White.copy(alpha = 0.16f),
            onPill = Color.White,
            pillSelected = Color.White.copy(alpha = 0.42f),
            onPillSelected = Color.White,
            chosen = Color.White.copy(alpha = 0.92f),
            onChosen = Color(0xFF14161B),
            onSurface = Color.White,
            accent = scheme.primary,
            onAccent = scheme.onPrimary,
            accentBlock = Color.Black.copy(alpha = 0.36f),
            onAccentBlock = Color.White,
            danger = Color(0xFFFF8A8A),
            dangerFill = Color(0xFFE5484D).copy(alpha = 0.55f),
            onDangerFill = Color.White,
            folder = Color.White.copy(alpha = 0.30f),
            outline = Color.White.copy(alpha = 0.9f),
            scrim = Color.Black.copy(alpha = 0.35f),
            highlight = Color.Transparent,
            shadow = Color.Black,
            shadowAlpha = 0f,
            glowAlpha = 0f,
            homeDim = 0f,
            iconAccent = icons,
            iconQuiet = icons,
        )
    }
}
