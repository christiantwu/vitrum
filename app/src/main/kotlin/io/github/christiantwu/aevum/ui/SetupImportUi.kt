package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.share.SetupImport
import io.github.christiantwu.aevum.share.SetupSource
import kotlinx.coroutines.launch

/**
 * The offer to copy the other Aevum app's setup into this one, kept by the home screen: made once
 * on first run, and again whenever it is asked for in Settings.
 */
@Stable
class SetupOffer {
    /** The app to copy from while the sheet is up; null when it is not. */
    var source by mutableStateOf<SetupSource?>(null)
        private set

    /** Asked for in Settings, over a setup already in use, rather than offered on first run. */
    var replacing by mutableStateOf(false)
        private set

    /** A copy is running: nothing closes the sheet until it is done. */
    var busy by mutableStateOf(false)
        internal set

    fun open(from: SetupSource, replacing: Boolean) {
        this.replacing = replacing
        source = from
    }

    fun close() {
        if (!busy) source = null
    }
}

@Composable
fun BoxScope.SetupCopySheet(offer: SetupOffer) {
    val env = LocalAevum.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val source = offer.source
    // The last app offered, so the sheet still has something to show while it slides away.
    val last = remember { arrayOfNulls<SetupSource>(1) }
    if (source != null) last[0] = source
    val progress by animateFloatAsState(
        if (source != null) 1f else 0f,
        spring(dampingRatio = 0.86f, stiffness = 300f),
        label = "setup",
    )
    val composed by remember { derivedStateOf { progress > 0.001f } }
    val shown = last[0]
    if ((!composed && source == null) || shown == null) return

    var failure by remember(shown) { mutableStateOf<String?>(null) }
    // Widgets bound here that the copy would remove, read from the other app as the sheet opens.
    var lost by remember(shown) { mutableIntStateOf(0) }
    LaunchedEffect(shown) { lost = SetupImport.widgetsLost(context, env, shown) }

    Box(
        Modifier
            .fillMaxSize()
            .background(skin.scrim.copy(alpha = skin.scrim.alpha * progress.coerceIn(0f, 1f)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { offer.close() },
    )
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
                tint = Color.Black.copy(alpha = 0.28f),
                layerBlock = {
                    translationY = (1f - progress) * 420.dp.toPx()
                    alpha = progress.coerceIn(0f, 1f)
                },
            )
            .pointerInput(Unit) { detectTapGestures { } }
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Copy your setup from ${shown.label}?", color = skin.onSurface, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(
            "Your home screen and dock, folders, categories, feeds, settings and app usage, and the wallpaper " +
                "if ${shown.label} set it. Widgets can't move between apps: they come as spaces to add again. " +
                "Permissions are asked for again.",
            color = skin.onSurface.copy(alpha = 0.75f),
            fontSize = 14.sp,
        )
        if (offer.replacing || lost > 0) {
            val widgets = when (lost) {
                0 -> ""
                1 -> " One widget here will be removed."
                else -> " $lost widgets here will be removed."
            }
            Text(
                "This replaces what is set up here now.$widgets",
                color = skin.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        failure?.let { Text(it, color = skin.danger, fontSize = 14.sp) }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton(if (offer.busy) "Copying…" else "Copy", selected = true) {
                if (offer.busy) return@PillButton
                offer.busy = true
                failure = null
                scope.launch {
                    val problem = try {
                        SetupImport.copy(context, env, shown)
                    } finally {
                        offer.busy = false
                    }
                    if (problem == null) offer.close() else failure = problem
                }
            }
            PillButton(if (offer.replacing) "Cancel" else "Start fresh") { offer.close() }
        }
    }
}
