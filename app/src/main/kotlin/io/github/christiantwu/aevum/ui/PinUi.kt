package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.icons.IconCache

/** The size the icon is shown at in [PinPrompt]; its picture is rendered for this. */
internal val PIN_PROMPT_ICON = 56.dp

/**
 * Asks before something another app wants on the home screen is put there: a website from a
 * browser's "Add to Home screen", or any other shortcut. Shown over that app, not over the home
 * screen, so there is no wallpaper for glass to look through: the window behind is dimmed and
 * blurred instead, and the panel is the plate each design keeps for that.
 *
 * [name] is what it will be called, [source] the app asking, and [icon] its picture as the home
 * screen will draw it, null until it is ready. A tap outside the panel is [onCancel].
 */
@Composable
fun PinPrompt(name: String, source: String?, icon: ImageBitmap?, onAdd: () -> Unit, onCancel: () -> Unit) {
    // Rises once, when asked. Read only while drawing, so the rise recomposes nothing.
    val rise = remember { Animatable(0f) }
    LaunchedEffect(Unit) { rise.animateTo(1f, spring(dampingRatio = 0.86f, stiffness = 300f)) }
    Box(Modifier.fillMaxSize().pointerInput(Unit) { detectTapGestures { onCancel() } }) {
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(12.dp)
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .panel(
                    RoundedCornerShape(32.dp),
                    blur = 18.dp,
                    tint = Color.Black.copy(alpha = 0.52f),
                    layerBlock = {
                        translationY = (1f - rise.value) * 240.dp.toPx()
                        alpha = rise.value.coerceIn(0f, 1f)
                    },
                )
                // A tap on the panel itself is not one outside it.
                .pointerInput(Unit) { detectTapGestures { } }
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Add to home screen?", color = skin.onSurface, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(PIN_PROMPT_ICON), contentAlignment = Alignment.Center) {
                    // The bitmap is larger than the icon so its shadow has room; let it spill past the box.
                    icon?.let { Image(it, contentDescription = null, modifier = Modifier.requiredSize(PIN_PROMPT_ICON * IconCache.BLEED)) }
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        name,
                        color = skin.onSurface,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (source != null) {
                        Text("From $source", color = skin.onSurface.copy(alpha = 0.7f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Text(
                "It goes in the first free place on the home screen, and can be moved, put in a folder or removed like an app.",
                color = skin.onSurface.copy(alpha = 0.7f),
                fontSize = 13.sp,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Add", selected = true, onClick = onAdd)
                PillButton("Cancel", onClick = onCancel)
            }
        }
    }
}
