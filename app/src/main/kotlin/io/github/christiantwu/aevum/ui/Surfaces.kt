package io.github.christiantwu.aevum.ui

import androidx.compose.runtime.Stable
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.icons.IconStyle
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.QuickActionHit
import io.github.christiantwu.aevum.data.SpotlightResults
import io.github.christiantwu.aevum.data.UsageStore
import android.content.pm.ShortcutInfo
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------------------------
// Search
// ---------------------------------------------------------------------------------------------

@Composable
fun SearchSurface(
    state: RevealState,
    apps: List<AppEntry>,
    query: String,
    onQueryChange: (String) -> Unit,
    focus: FocusRequester,
    wide: Boolean,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
    onAppInfo: (AppEntry, Rect) -> Unit,
    hasWidgets: (AppEntry) -> Boolean,
    onWidgets: (AppEntry) -> Unit,
    onShortcut: (ShortcutInfo, Rect) -> Unit,
    onClose: () -> Unit,
) {
    val env = LocalAevum.current
    val usageVersion = env.usage.version
    val perRow = if (wide) 6 else 4
    val suggestions = remember(apps, usageVersion, perRow) { env.usage.rank(apps).take(perRow * 2) }
    val results = remember(apps, query, usageVersion) {
        if (query.isBlank()) emptyList() else searchApps(apps, query, env.usage).take(6)
    }
    var spotlight by remember { mutableStateOf(SpotlightResults()) }
    var permVersion by remember { mutableIntStateOf(0) }
    // Read again as a search begins: something allowed elsewhere since (the sheet after setup,
    // Settings) would otherwise still be offered by a chip for a frame.
    val permissions = remember(permVersion, query.isBlank()) { env.spotlight.permissions() }
    LaunchedEffect(query, apps, permVersion) {
        if (query.isBlank()) {
            spotlight = SpotlightResults()
            return@LaunchedEffect
        }
        delay(75)
        spotlight = env.spotlight.search(query, apps)
    }
    var firstResultBounds by remember { mutableStateOf(Rect.Zero) }
    // Written while laid out, read only when Go is pressed: kept out of state.
    val firstShortcutBounds = remember { arrayOf(Rect.Zero) }
    val runPrimary: () -> Unit = {
        val topApp = results.firstOrNull()
        when {
            topApp != null -> onLaunch(topApp, firstResultBounds)
            spotlight.calculator != null -> env.spotlight.copyToClipboard("Calculation", spotlight.calculator!!.copyValue)
            spotlight.contacts.isNotEmpty() -> {
                env.spotlight.openContact(spotlight.contacts.first())
                onClose()
            }
            spotlight.files.isNotEmpty() -> {
                env.spotlight.openFile(spotlight.files.first())
                onClose()
            }
            spotlight.shortcuts.isNotEmpty() -> {
                onShortcut(spotlight.shortcuts.first().shortcut, firstShortcutBounds[0])
                onClose()
            }
            spotlight.calendar.isNotEmpty() -> {
                env.spotlight.openCalendarEvent(spotlight.calendar.first())
                onClose()
            }
            spotlight.settings.isNotEmpty() -> {
                env.spotlight.openSetting(spotlight.settings.first())
                onClose()
            }
            else -> spotlight.quickActions.firstOrNull()?.let { act ->
                when (act) {
                    is QuickActionHit.OpenUrl -> env.spotlight.openUrl(act.url)
                    is QuickActionHit.CallOrText -> env.spotlight.dial(act.number)
                    is QuickActionHit.WebSearch -> env.spotlight.searchWeb(act.query)
                }
                onClose()
            }
        }
    }

    SearchPanel(
        state = state,
        query = query,
        onQueryChange = onQueryChange,
        focus = focus,
        results = results,
        suggestions = suggestions,
        spotlight = spotlight,
        permissions = permissions,
        onRefreshPermissions = { permVersion++ },
        perRow = perRow,
        onLaunch = onLaunch,
        onLongPress = onLongPress,
        onAppInfo = onAppInfo,
        hasWidgets = hasWidgets,
        onWidgets = onWidgets,
        onShortcut = onShortcut,
        onClose = onClose,
        onGo = runPrimary,
        onFirstShortcutBounds = { firstShortcutBounds[0] = it },
        onFirstResultBounds = { firstResultBounds = it },
    )
}

/** Prefix matches first, then word starts, then anything containing the query; ties go to habit. */
internal fun searchApps(apps: List<AppEntry>, query: String, usage: UsageStore): List<AppEntry> {
    val q = query.trim().lowercase()
    val now = System.currentTimeMillis()
    return apps
        .mapNotNull { app ->
            val label = app.label.lowercase()
            val tier = when {
                label.startsWith(q) -> 0
                label.split(' ', '-', '.').any { it.startsWith(q) } -> 1
                label.contains(q) -> 2
                else -> return@mapNotNull null
            }
            Triple(app, tier, usage.score(app.key, now))
        }
        .sortedWith(compareBy<Triple<AppEntry, Int, Float>> { it.second }.thenByDescending { it.third })
        .map { it.first }
}

// ---------------------------------------------------------------------------------------------
// App drawer
// ---------------------------------------------------------------------------------------------

/**
 * The home screen as it was when the launcher began to rise, lightly blurred, and how far it has
 * faded in (it arrives a frame or two after the pull starts). One holder for the screen's life:
 * a new picture only redraws the sheets, it never recomposes the launcher.
 */
@Stable
class HomeBehind {
    var image by mutableStateOf<ImageBitmap?>(null)
    val shown = Animatable(0f)

    /** What a picture shows: the page, and the layout, skin and visit it was taken in. */
    data class Key(val page: Int, val state: Any)

    private var readyKey: Key? = null
    private var readyImage: ImageBitmap? = null
    private var readyAt = 0L

    /** A picture taken ahead of time, while the home screen was at rest. */
    fun ready(key: Key, picture: ImageBitmap) {
        readyKey = key
        readyImage = picture
        readyAt = android.os.SystemClock.uptimeMillis()
    }

    /** The picture taken ahead of time, if it shows the home screen as it is now and is recent. */
    fun readyFor(key: Key): ImageBitmap? =
        readyImage?.takeIf { readyKey == key && android.os.SystemClock.uptimeMillis() - readyAt < READY_FOR_MS }

    private companion object {
        /** A clock or calendar widget moves on; past this, take a new picture. */
        const val READY_FOR_MS = 60_000L
    }
}

@Composable
fun AppDrawer(
    state: RevealState,
    apps: List<AppEntry>,
    wide: Boolean,
    dragDistance: Float,
    frosted: ImageBitmap?,
    columns: Int,
    behind: HomeBehind?,
    /** The user's categories when the launcher is arranged by them; null for A to Z. */
    categories: Categories?,
    /** The category open over the launcher, if any; read while drawing, so opening one rebuilds nothing. */
    openCategoryKey: () -> String?,
    onOpenCategory: (OpenCategoryFolder) -> Unit,
    onCategoryMenu: (AppCategory, Rect) -> Unit,
    onLaunch: (AppEntry, Rect) -> Unit,
    onLongPress: (AppEntry, Rect, IconStyle) -> Unit,
) {
    var drawerQuery by remember { mutableStateOf("") }
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    LaunchedEffect(state) {
        snapshotFlow { state.progress < 0.85f && !state.settled }.distinctUntilChanged().collect { closing ->
            if (closing) {
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
    }
    LaunchedEffect(state) {
        snapshotFlow { state.settled && state.progress <= 0.01f }.distinctUntilChanged().collect { closed ->
            if (closed && drawerQuery.isNotEmpty()) {
                drawerQuery = ""
                focusManager.clearFocus()
                keyboard?.hide()
            }
        }
    }
    // The sheet and its list are one continuous gesture: scroll to the top, keep pulling, and the
    // same drag starts closing the drawer.
    val connection = remember(state, dragDistance) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || state.settled || state.progress >= 1f) return Offset.Zero
                state.dragBy(-available.y / dragDistance)
                return Offset(0f, available.y)
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput || available.y <= 0f) return Offset.Zero
                state.dragBy(-available.y / dragDistance)
                return Offset(0f, available.y)
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (state.settled) return Velocity.Zero
                state.settle(-available.y / dragDistance)
                return available
            }
        }
    }
    DrawerPanel(
        state = state,
        apps = apps,
        wide = wide,
        frosted = frosted,
        query = drawerQuery,
        onQueryChange = { drawerQuery = it },
        columns = columns,
        connection = connection,
        behind = behind,
        categories = categories,
        openCategoryKey = openCategoryKey,
        onOpenCategory = onOpenCategory,
        onCategoryMenu = onCategoryMenu,
        onLaunch = onLaunch,
        onLongPress = onLongPress,
    )
}

/** A small rounded button on the smaller sheets and the left page; [selected] lights it. */
@Composable
fun PillButton(text: String, selected: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) skin.pillSelected else skin.pill)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Text(text, color = if (selected) skin.onPillSelected else skin.onPill, fontSize = 14.sp)
    }
}
