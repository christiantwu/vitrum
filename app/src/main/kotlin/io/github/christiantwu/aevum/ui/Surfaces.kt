package io.github.christiantwu.aevum.ui

import androidx.compose.runtime.Stable
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import io.github.christiantwu.aevum.data.GRID_COLUMN_RANGE
import io.github.christiantwu.aevum.data.GRID_ROW_RANGE
import io.github.christiantwu.aevum.data.ICON_SIZE_RANGE
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.unit.Dp
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.view.View
import androidx.compose.ui.layout.layout
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalWindowInfo
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.DrawerOrder
import io.github.christiantwu.aevum.data.LeftPage
import io.github.christiantwu.aevum.data.QuickActionHit
import io.github.christiantwu.aevum.data.SpotlightResults
import io.github.christiantwu.aevum.data.UsageStore
import android.content.pm.ShortcutInfo
import androidx.compose.runtime.mutableIntStateOf
import kotlinx.coroutines.delay
import io.github.christiantwu.aevum.icons.IconShape
import kotlin.math.roundToInt
import androidx.compose.ui.res.stringResource
import io.github.christiantwu.aevum.R
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.produceState
import io.github.christiantwu.aevum.share.SetupImport
import io.github.christiantwu.aevum.share.SetupSource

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
    onLongPress: (AppEntry, Rect) -> Unit,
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
    val permissions = remember(permVersion) { env.spotlight.permissions() }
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
    onLongPress: (AppEntry, Rect) -> Unit,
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

// ---------------------------------------------------------------------------------------------
// Settings (spike controls: the three things worth judging by eye)
// ---------------------------------------------------------------------------------------------

@Composable
fun BoxScope.SettingsSheet(
    visible: Boolean,
    onDismiss: () -> Unit,
    onOpenWidgets: () -> Unit,
    onRequestHomeRole: () -> Unit,
    onOpenWallpapers: () -> Unit,
    onCopySetup: (SetupSource) -> Unit,
) {
    val env = LocalAevum.current
    val appName = stringResource(R.string.app_name)
    val context = LocalContext.current
    val wallpaper by env.wallpaper.bitmap.collectAsStateWithLifecycle()
    val progress by animateFloatAsState(
        if (visible) 1f else 0f,
        spring(dampingRatio = 0.86f, stiffness = 300f),
        label = "settings",
    )
    val composed by remember { derivedStateOf { progress > 0.001f } }
    if (!composed && !visible) return
    val maxSheetHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() } -
        WindowInsets.statusBars.asPaddingValues().calculateTopPadding() -
        WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() - 40.dp
    val layout by env.home.layout.collectAsStateWithLifecycle()
    // The other Aevum app, when it has a setup to copy: looked for each time the sheet opens.
    val sibling by produceState<SetupSource?>(null, visible) {
        value = if (visible) SetupImport.find(context)?.takeIf { !it.fresh } else null
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(skin.scrim.copy(alpha = skin.scrim.alpha * progress.coerceIn(0f, 1f)))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onDismiss() },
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
            // Taller than a phone screen now, so it scrolls; it never reaches the status bar.
            .heightIn(max = maxSheetHeight)
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Text(appName, color = skin.onSurface, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)

        PillButton("Add widgets", onClick = onOpenWidgets)

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingLabel(
                "Left page",
                when (env.prefs.leftPage) {
                    LeftPage.Off -> "Nothing to the left of the first page"
                    LeftPage.Widgets -> "A scrolling stack of widgets"
                    LeftPage.Feed -> "Widgets, then stories from sources you choose"
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LeftPage.entries.forEach { mode ->
                    PillButton(mode.label, selected = env.prefs.leftPage == mode) { env.prefs.leftPage = mode }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingLabel("Search", "Apps are always searched. Choose what else search may look through")
            SearchSourcesSetting { label, selected, onClick -> PillButton(label, selected = selected, onClick = onClick) }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingLabel(
                "App drawer",
                when (env.prefs.drawerOrder) {
                    DrawerOrder.Alphabetical -> "Every app, A to Z"
                    DrawerOrder.Categories ->
                        "Grouped into folders. Tap a folder to expand, long-press a folder to rename, move or delete it, or long-press an app to file it."
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DrawerOrder.entries.forEach { order ->
                    PillButton(order.label, selected = env.prefs.drawerOrder == order) {
                        if (order == DrawerOrder.Categories) env.categories.seedOnce(env.repo.apps.value)
                        env.prefs.drawerOrder = order
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Letting the wallpaper go takes a second tap.
            var confirmRelease by remember { mutableStateOf(false) }
            LaunchedEffect(confirmRelease) {
                if (confirmRelease) {
                    delay(4000)
                    confirmRelease = false
                }
            }
            val warning = wallpaperReleaseWarning()
            SettingLabel(
                "Wallpaper",
                when {
                    wallpaper == null -> wallpaperMissingHint()
                    confirmRelease && warning != null -> warning
                    else -> "Set and owned by $appName"
                },
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PillButton("Choose wallpaper", onClick = onOpenWallpapers)
                if (wallpaper != null) {
                    PillButton(if (confirmRelease) "Tap again to confirm" else "Use system wallpaper", selected = confirmRelease) {
                        if (confirmRelease) env.wallpaper.release()
                        confirmRelease = !confirmRelease
                    }
                }
            }
        }

        DesignSettingRows()

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            SettingLabel(
                "Home grid",
                "${layout.columns} × ${layout.rows}. Icons that no longer fit move to the next free space, never off the home screen.",
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Stepper("Columns", layout.columns, GRID_COLUMN_RANGE, Modifier.weight(1f)) { c -> env.home.update { it.resized(c, it.rows) } }
                Stepper("Rows", layout.rows, GRID_ROW_RANGE, Modifier.weight(1f)) { r -> env.home.update { it.resized(it.columns, r) } }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            SettingLabel("Icon size", "${env.prefs.iconSize.roundToInt()} dp. Smaller icons leave more space between them.")
            Slider(
                value = env.prefs.iconSize,
                onValueChange = { env.prefs.iconSize = it },
                onValueChangeFinished = { env.prefs.saveIconSize() },
                valueRange = ICON_SIZE_RANGE,
                // Whole steps of 4 dp: every icon is redrawn at each size, so only a few sizes exist.
                steps = ((ICON_SIZE_RANGE.endInclusive - ICON_SIZE_RANGE.start) / 4f).roundToInt() - 1,
                colors = SliderDefaults.colors(
                    thumbColor = skin.onSurface,
                    activeTrackColor = skin.onSurface.copy(alpha = 0.85f),
                    inactiveTrackColor = skin.onSurface.copy(alpha = 0.25f),
                    activeTickColor = skin.onSurface.copy(alpha = 0.4f),
                    inactiveTickColor = skin.onSurface.copy(alpha = 0.4f),
                ),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = "Icon size" },
            )
            Row(Modifier.fillMaxWidth()) {
                Text("Smaller", color = skin.onSurface.copy(alpha = 0.65f), fontSize = 12.sp, modifier = Modifier.weight(1f))
                Text("Larger", color = skin.onSurface.copy(alpha = 0.65f), fontSize = 12.sp)
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingLabel("Icon shape", env.prefs.iconShape.label)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val ink = skin.onSurface
                IconShape.entries.forEach { shape ->
                    val selected = shape == env.prefs.iconShape
                    Canvas(
                        Modifier
                            .size(46.dp)
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                                env.prefs.iconShape = shape
                            },
                    ) {
                        drawPath(
                            shape.path(size.minDimension).asComposePath(),
                            ink.copy(alpha = if (selected) 0.95f else 0.3f),
                        )
                    }
                }
            }
        }

        sibling?.let { source ->
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingLabel("Setup", "Copy the home screen, folders, categories, feeds and settings from ${source.label}")
                PillButton("Copy from ${source.label}") { onCopySetup(source) }
            }
        }

        PillButton("Set $appName as the home app", onClick = onRequestHomeRole)
    }
}

/** A count with − and + either side, for the grid size. */
@Composable
private fun Stepper(label: String, value: Int, range: IntRange, modifier: Modifier = Modifier, onChange: (Int) -> Unit) {
    Row(
        modifier.height(52.dp).clip(RoundedCornerShape(50)).background(skin.field).padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton("−", "Fewer $label".lowercase().replaceFirstChar { it.uppercase() }, value > range.first) { onChange(value - 1) }
        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value.toString(), color = skin.onSurface, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            Text(label, color = skin.onSurface.copy(alpha = 0.65f), fontSize = 11.sp)
        }
        StepButton("+", "More $label".lowercase().replaceFirstChar { it.uppercase() }, value < range.last) { onChange(value + 1) }
    }
}

@Composable
private fun StepButton(symbol: String, description: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (enabled) skin.pill else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = skin.onPill.copy(alpha = if (enabled) 1f else 0.35f), fontSize = 20.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SettingLabel(title: String, subtitle: String) {
    Column {
        Text(title, color = skin.onSurface, fontSize = 16.sp)
        Text(subtitle, color = skin.onSurface.copy(alpha = 0.6f), fontSize = 13.sp)
    }
}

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
