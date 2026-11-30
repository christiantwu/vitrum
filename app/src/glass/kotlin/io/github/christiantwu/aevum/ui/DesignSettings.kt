package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.LocalAevum

// Vitrum's own settings.

/** Vitrum's own rows in Settings, after Wallpaper: glass icons, and how clear the glass is. */
@Composable
internal fun DesignSettingRows() {
    val env = LocalAevum.current
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SettingLabel(
            "Glass icons",
            if (env.prefs.glassIcons) "Icons catch light on their rim, like glass" else "Icons are drawn plain",
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("On", selected = env.prefs.glassIcons) { env.prefs.glassIcons = true }
            PillButton("Off", selected = !env.prefs.glassIcons) { env.prefs.glassIcons = false }
        }
    }

    // This sheet is glass too, so it shows the result while the slider moves.
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        SettingLabel(
            "Glass transparency",
            when {
                env.prefs.glassClarity < 0.2f -> "Frosted: panels hide what is behind them"
                env.prefs.glassClarity > 0.8f -> "Clear: barely tinted, text may be harder to read"
                else -> "How much the glass tints and blurs what is behind it"
            },
        )
        Slider(
            value = env.prefs.glassClarity,
            onValueChange = { env.prefs.glassClarity = it },
            onValueChangeFinished = { env.prefs.saveGlassClarity() },
            colors = SliderDefaults.colors(
                thumbColor = skin.onSurface,
                activeTrackColor = skin.onSurface.copy(alpha = 0.85f),
                inactiveTrackColor = skin.onSurface.copy(alpha = 0.25f),
            ),
            modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Glass transparency" },
        )
        Row(Modifier.fillMaxWidth()) {
            Text("Frosted", color = skin.onSurface.copy(alpha = 0.65f), fontSize = 12.sp, modifier = Modifier.weight(1f))
            Text("Clear", color = skin.onSurface.copy(alpha = 0.65f), fontSize = 12.sp)
        }
    }
}

/** Said before the wallpaper goes back to the system's: glass loses what it refracts. */
internal fun wallpaperReleaseWarning(): String? = "Glass refracts only a wallpaper Vitrum set; without one its panels turn flat"

internal fun wallpaperMissingHint(): String = "Using the system wallpaper. Choose one here so the glass has something to refract"
