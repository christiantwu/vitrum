package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.SearchAccessPlan
import io.github.christiantwu.aevum.data.finds
import io.github.christiantwu.aevum.data.searchAccessPlan
import io.github.christiantwu.aevum.data.steps
import io.github.christiantwu.aevum.data.title

/**
 * The one-time offer of search's permissions together, kept by the home screen: made once after
 * setup, so search finds people, events and files without being set up first.
 */
@Stable
class SearchAccessOffer {
    /** What the sheet offers while it is up; null when it is not. */
    var plan by mutableStateOf<SearchAccessPlan?>(null)
        private set

    /** Allow was tapped and Android's prompts are up. Not read in composition. */
    internal var walking = false

    fun open(plan: SearchAccessPlan) {
        walking = false
        this.plan = plan
    }

    fun close() {
        walking = false
        plan = null
    }
}

/**
 * Asks for contacts, calendar and all files in one go. Nothing of Android's comes up until Allow
 * is tapped, so "Not now" uses up neither of the two times Android will ask about a permission.
 * After Allow, Android asks about contacts and calendar over the sheet; whatever the answers, the
 * sheet then leaves and Settings opens for all files. What is refused stays on offer under search
 * results and in Home settings.
 */
@Composable
fun BoxScope.SearchAccessSheet(offer: SearchAccessOffer) {
    val env = LocalAevum.current
    val plan = offer.plan
    // The end of the walk: the sheet goes, and Settings opens if all files is still off.
    val finish: () -> Unit = {
        val files = !env.spotlight.permissions().allFiles
        offer.close()
        if (files) env.spotlight.openAllFilesPermissionSettings()
    }
    // Ahead of the return below: Android's answer only reaches a request that is still composed.
    val ask = rememberSearchPermissionRequest(answeredOnly = true) { answered ->
        // Closed meanwhile (Home pressed): the walk is over. Cut short: the sheet stays as it was.
        if (offer.walking) {
            offer.walking = false
            if (answered) finish()
        }
    }
    // The last plan offered, so the sheet still has something to say while it slides away.
    val last = remember { arrayOfNulls<SearchAccessPlan>(1) }
    if (plan != null) last[0] = plan
    val progress by animateFloatAsState(
        if (plan != null) 1f else 0f,
        spring(dampingRatio = 0.86f, stiffness = 300f),
        label = "search access",
    )
    val composed by remember { derivedStateOf { progress > 0.001f } }
    val shown = last[0]
    if ((!composed && plan == null) || shown == null) return
    val maxSheetHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } -
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding() -
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() - 40.dp

    val scrim = skin.scrim
    Box(
        Modifier
            .fillMaxSize()
            // Faded while drawing, so the sheet's rise and fall recompose nothing.
            .drawBehind { drawRect(scrim, alpha = progress.coerceIn(0f, 1f)) }
            // Takes taps without closing: the sheet is shown once, and a tap aimed at an icon as it
            // rises must not be what answers it.
            .then(if (plan != null) Modifier.pointerInput(Unit) { detectTapGestures { } } else Modifier),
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
                // Darker than the other sheets: this one is paragraphs of text, and it rises over
                // two rows of icons and the dock, which showed through between its lines.
                tint = Color.Black.copy(alpha = 0.52f),
                layerBlock = {
                    translationY = (1f - progress) * 420.dp.toPx()
                    alpha = progress.coerceIn(0f, 1f)
                },
            )
            .pointerInput(Unit) { detectTapGestures { } }
            // At a large font size the text can be taller than a small screen, so it scrolls.
            .heightIn(max = maxSheetHeight)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(shown.title(), color = skin.onSurface, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(shown.finds(), color = skin.onSurface.copy(alpha = 0.75f), fontSize = 14.sp)
        Text(shown.steps(), color = skin.onSurface, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            "These can be changed at any time under Search in Home settings.",
            color = skin.onSurface.copy(alpha = 0.6f),
            fontSize = 13.sp,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PillButton("Allow", selected = true) {
                if (offer.plan == null || offer.walking) return@PillButton
                // Looked at afresh: what the sheet named when it opened may have been allowed since.
                val now = searchAccessPlan(env.spotlight.permissions()) { env.prefs.askedFor(it.name) }
                if (now.dialogs.isEmpty()) {
                    finish()
                } else {
                    offer.walking = true
                    ask(now.dialogs)
                }
            }
            PillButton("Not now") { offer.close() }
        }
    }
}
