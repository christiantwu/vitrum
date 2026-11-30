package io.github.christiantwu.aevum.ui

import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.ui.platform.LocalContext
import android.appwidget.AppWidgetHostView
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.sin
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridState
import androidx.compose.foundation.lazy.staggeredgrid.LazyVerticalStaggeredGrid
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridCells
import androidx.compose.foundation.lazy.staggeredgrid.StaggeredGridItemSpan
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.FeedSource
import io.github.christiantwu.aevum.data.FeedState
import io.github.christiantwu.aevum.data.FeedStore
import io.github.christiantwu.aevum.data.LeftPage
import io.github.christiantwu.aevum.data.StackWidget
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import androidx.compose.ui.res.stringResource
import io.github.christiantwu.aevum.R

internal val CardShape = RoundedCornerShape(26.dp)

/**
 * The page to the left of home: a stack of full-width widgets and, in feed mode, the newest
 * articles from the sources the user follows, laid out in each app's own design (DesignFeed.kt).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FeedPage(
    mode: LeftPage,
    listState: LazyStaggeredGridState,
    wide: Boolean,
    frosted: ImageBitmap?,
    editor: HomeEditor,
    sourcesOpen: Boolean,
    onSourcesOpenChange: (Boolean) -> Unit,
    onOpen: (ReaderRequest) -> Unit,
    /** The story being read, whose card the reader is drawn from. */
    reading: () -> String?,
    snapshot: GraphicsLayer?,
    onAddWidget: () -> Unit,
    onStackMenu: (StackWidget, Rect) -> Unit,
    modifier: Modifier = Modifier,
) {
    val env = LocalAevum.current
    val appName = stringResource(R.string.app_name)
    val state by env.feed.state.collectAsStateWithLifecycle()
    val showFeed = mode == LeftPage.Feed

    // Network access can be switched off per app (GrapheneOS). Check whenever the page comes back
    // into view, so allowing it in Settings and returning works straight away. Also refresh the
    // header date across resumes and midnight boundaries.
    val context = LocalContext.current
    var networkAllowed by remember { mutableStateOf(env.feed.networkAllowed()) }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleResumeEffect(Unit) {
        val now = env.feed.networkAllowed()
        if (now && !networkAllowed) env.feed.refresh(force = true)
        networkAllowed = now
        today = LocalDate.now()
        onPauseOrDispose { }
    }
    LaunchedEffect(today) {
        val nextMidnight = today.plusDays(1).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val waitMs = (nextMidnight - System.currentTimeMillis()).coerceAtLeast(1_000L) + 500L
        delay(waitMs)
        today = LocalDate.now()
    }
    val openAppInfo = {
        runCatching {
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
        Unit
    }
    val askForNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        networkAllowed = granted
        // Where the system has no prompt for it, the switch lives in the app's settings page.
        if (granted) env.feed.refresh(force = true) else openAppInfo()
    }
    val allowNetwork = { askForNetwork.launch(Manifest.permission.INTERNET) }

    val titles = remember(state.sources) { state.sources.associate { it.id to it.title } }
    val items = remember(state.items, state.sources) {
        val enabled = state.sources.filter { it.enabled }.mapTo(HashSet()) { it.id }
        state.items.filter { it.sourceId in enabled }
    }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val fullLine = StaggeredGridItemSpan.FullLine
    // The colour each picture gave its card, by picture address. Kept for the life of the page.
    val seeds = remember { mutableStateMapOf<String, Int>() }
    val pull = rememberPullToRefreshState()

    Box(modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { env.feed.refresh(force = true) },
            modifier = Modifier.widthIn(max = 920.dp).fillMaxSize(),
            state = pull,
            // Glass shows a spinner; tonal depth shows refreshing as a wave under the header instead.
            indicator = {
                FeedRefreshSpinner {
                    PullToRefreshDefaults.Indicator(state = pull, isRefreshing = state.refreshing, modifier = Modifier.align(Alignment.TopCenter))
                }
            },
        ) {
            LazyVerticalStaggeredGrid(
                columns = StaggeredGridCells.Fixed(feedColumns(wide)),
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = top + 18.dp, bottom = bottom + 28.dp),
                verticalItemSpacing = 14.dp,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                item(key = "header", span = fullLine) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Header(
                            today = today,
                            showSources = showFeed,
                            onSources = { onSourcesOpenChange(true) },
                            onAddWidget = onAddWidget,
                        )
                        FeedRefreshWave(state.refreshing)
                    }
                }
                if (showFeed && !networkAllowed) {
                    item(key = "network", span = fullLine) {
                        Hint(
                            "$appName can't reach the internet",
                            "Network access is switched off for $appName, so it can't fetch your sources. $appName uses the network only for this page, to fetch the feeds you choose from their publishers.",
                        ) {
                            PillButton("Allow network access", onClick = allowNetwork)
                        }
                    }
                }
                items(state.stack, key = { "widget-${it.id}" }, span = { fullLine }) { widget ->
                    StackWidgetView(widget, editor, Modifier.animateItem()) { bounds -> onStackMenu(widget, bounds) }
                }
                when {
                    !showFeed -> if (state.stack.isEmpty()) {
                        item(key = "hint", span = fullLine) {
                            Hint("Nothing here yet", "Add widgets to build this page. They stack full width and scroll.")
                        }
                    }
                    state.sources.isEmpty() -> item(key = "start", span = fullLine) {
                        Hint("Choose what to read", "Follow a few sources and their newest stories appear here.") {
                            PillButton("Choose sources") { onSourcesOpenChange(true) }
                        }
                    }
                    items.isEmpty() -> item(key = "empty", span = fullLine) {
                        Hint(if (state.refreshing) "Fetching…" else "No stories yet", "Pull down to refresh.")
                    }
                    else -> feedStories(items, titles, wide, seeds, reading, snapshot, onOpen)
                }
            }
        }

        SourcesSheet(sourcesOpen, state, frosted, networkAllowed, allowNetwork) { onSourcesOpenChange(false) }
    }
}

/**
 * The menu for a widget in the stack. It is a glass panel, so it must be drawn by the caller
 * outside the scene that glass refracts: a glass panel inside its own backdrop would be asked to
 * draw itself, without end.
 */
@Composable
fun StackWidgetMenu(widget: StackWidget, anchor: Rect, onEdit: (Int) -> Unit, onDismiss: () -> Unit) {
    val env = LocalAevum.current
    val state by env.feed.state.collectAsStateWithLifecycle()
    val current = state.stack.firstOrNull { it.id == widget.id } ?: widget
    val index = state.stack.indexOfFirst { it.id == widget.id }
    val entries = buildList {
        if (env.widgets.canEdit(current.appWidgetId)) add(MenuEntry("Edit widget") { onEdit(current.appWidgetId) })
        if (current.heightDp < FeedStore.MAX_HEIGHT) add(MenuEntry("Taller") { env.feed.resizeStackWidget(widget.id, 56) })
        if (current.heightDp > FeedStore.MIN_HEIGHT) add(MenuEntry("Shorter") { env.feed.resizeStackWidget(widget.id, -56) })
        if (index > 0) add(MenuEntry("Move up") { env.feed.moveStackWidget(widget.id, -1) })
        if (index in 0 until state.stack.lastIndex) add(MenuEntry("Move down") { env.feed.moveStackWidget(widget.id, 1) })
        add(MenuEntry("Remove", destructive = true) { env.feed.removeStackWidget(widget.id) })
    }
    ItemMenuPopup(anchor, entries, dismissible = true, onDismiss = onDismiss)
}

@Composable
private fun Header(today: LocalDate, showSources: Boolean, onSources: () -> Unit, onAddWidget: () -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().padding(start = 6.dp, end = 2.dp, bottom = 6.dp), verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            Text(
                today.format(DateTimeFormatter.ofPattern("EEEE")),
                // Over the frosted wallpaper in the glass skin; on a plain surface in Material You.
                style = feedHeaderStyle(TextStyle(color = skin.onSurface)),
                fontSize = 34.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(today.format(DateTimeFormatter.ofPattern("MMMM d")), style = feedHeaderStyle(TextStyle.Default), fontSize = 16.sp, color = skin.onSurface.copy(alpha = 0.8f))
        }
        // One quiet button; the page's actions slide out beside it only when asked for.
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visible = open,
                enter = fadeIn() + expandHorizontally(expandFrom = Alignment.End),
                exit = fadeOut() + shrinkHorizontally(shrinkTowards = Alignment.End),
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Add widget") {
                        open = false
                        onAddWidget()
                    }
                    if (showSources) {
                        PillButton("Sources") {
                            open = false
                            onSources()
                        }
                    }
                }
            }
            val turn by animateFloatAsState(if (open) 45f else 0f, spring(dampingRatio = 0.7f, stiffness = 500f), label = "plus")
            val ink = skin.onPill
            Box(
                Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(skin.pill)
                    .clickable { open = !open }
                    .semantics { contentDescription = if (open) "Hide page actions" else "Page actions" },
                contentAlignment = Alignment.Center,
            ) {
                // A plus that turns into a cross.
                Canvas(Modifier.size(16.dp).graphicsLayer { rotationZ = turn }) {
                    val w = 2.dp.toPx()
                    drawLine(ink, Offset(size.width / 2f, 0f), Offset(size.width / 2f, size.height), w, StrokeCap.Round)
                    drawLine(ink, Offset(0f, size.height / 2f), Offset(size.width, size.height / 2f), w, StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun Hint(title: String, body: String, action: (@Composable () -> Unit)? = null) {
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(skin.card).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(title, color = skin.onSurface, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Text(body, color = skin.onSurface.copy(alpha = 0.72f), fontSize = 15.sp)
        if (action != null) {
            Spacer(Modifier.height(4.dp))
            action()
        }
    }
}

/** Refreshing, as a wave that runs along the line. */
@Composable
internal fun WavyProgress(modifier: Modifier = Modifier) {
    val color = skin.accent
    val phase by rememberInfiniteTransition(label = "wave").animateFloat(0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing)), label = "phase")
    Canvas(modifier.fillMaxWidth().height(12.dp)) {
        val wavelength = 22.dp.toPx()
        val amplitude = 3.dp.toPx()
        val mid = size.height / 2f
        val inset = 4.dp.toPx()
        val path = Path()
        var x = inset
        path.moveTo(x, mid + amplitude * sin((x / wavelength - phase) * 2f * PI.toFloat()))
        while (x <= size.width - inset) {
            path.lineTo(x, mid + amplitude * sin((x / wavelength - phase) * 2f * PI.toFloat()))
            x += 2.dp.toPx()
        }
        drawPath(path, color, style = Stroke(4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

/** "now", "12m", "3h", "2d", then a date. */
internal fun ago(time: Long): String {
    val minutes = (System.currentTimeMillis() - time) / 60_000
    return when {
        minutes < 1 -> "now"
        minutes < 60 -> "${minutes}m"
        minutes < 24 * 60 -> "${minutes / 60}h"
        minutes < 7 * 24 * 60 -> "${minutes / (24 * 60)}d"
        else -> Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d"))
    }
}

// ---------------------------------------------------------------------------------------------
// Widget stack
// ---------------------------------------------------------------------------------------------

@Composable
private fun StackWidgetView(widget: StackWidget, editor: HomeEditor, modifier: Modifier = Modifier, onMenu: (Rect) -> Unit) {
    val slop = LocalViewConfiguration.current.touchSlop
    val holder = remember(widget.appWidgetId) { arrayOfNulls<AppWidgetHostView>(1) }
    val position = remember { IconPosition() }
    Box(
        modifier
            .fillMaxWidth()
            .height(widget.heightDp.dp)
            .onPlaced { position.coordinates = it }
            .clip(WidgetShape)
            .widgetTouches(widget.id, editor, holder, slop) { onMenu(position.bounds()) },
    ) {
        HostedWidget(widget.appWidgetId, holder)
    }
}

// ---------------------------------------------------------------------------------------------
// Sources
// ---------------------------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SourcesSheet(
    visible: Boolean,
    state: FeedState,
    frosted: ImageBitmap?,
    networkAllowed: Boolean,
    onAllowNetwork: () -> Unit,
    onDismiss: () -> Unit,
) {
    val env = LocalAevum.current
    val appName = stringResource(R.string.app_name)
    val scope = rememberCoroutineScope()
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 340f), label = "sources")
    val composed by remember { derivedStateOf { shown > 0.001f } }
    if (!composed && !visible) return

    var address by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf<String?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    fun follow(input: String, title: String? = null) {
        if (busy != null || input.isBlank()) return
        busy = title ?: input
        message = null
        scope.launch {
            val problem = env.feed.addSource(input, title)
            busy = null
            message = problem
            if (problem == null && title == null) address = ""
        }
    }
    val followed = remember(state.sources) { state.sources.mapTo(HashSet()) { it.url } }
    val suggestions = FeedStore.suggestions.filter { it.url !in followed }
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = shown.coerceIn(0f, 1f)
                val s = 0.96f + 0.04f * shown
                scaleX = s
                scaleY = s
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
        contentAlignment = Alignment.TopCenter,
    ) {
        SheetBackdrop(frosted, dim = 0.46f)
        LazyColumn(
            modifier = Modifier.widthIn(max = 640.dp).fillMaxSize(),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = top + 20.dp, bottom = bottom + 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "title") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Sources", color = skin.onSurface, fontSize = 28.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    PillButton("Done", onClick = onDismiss)
                }
            }
            if (!networkAllowed) {
                item(key = "network") {
                    Hint("Network access is off", "$appName needs it to find and fetch feeds.") {
                        PillButton("Allow network access", onClick = onAllowNetwork)
                    }
                }
            }
            item(key = "add") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(50)).background(skin.field).padding(start = 18.dp, end = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        BasicTextField(
                            value = address,
                            onValueChange = { address = it },
                            singleLine = true,
                            textStyle = TextStyle(color = skin.onSurface, fontSize = 16.sp),
                            cursorBrush = SolidColor(skin.onSurface),
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrectEnabled = false,
                                keyboardType = KeyboardType.Uri,
                                imeAction = ImeAction.Go,
                            ),
                            keyboardActions = KeyboardActions(onGo = { follow(address) }),
                            modifier = Modifier.weight(1f).padding(vertical = 14.dp),
                            decorationBox = { field ->
                                Box {
                                    if (address.isEmpty()) Text("Site or feed address", color = skin.onSurface.copy(alpha = 0.5f), fontSize = 16.sp)
                                    field()
                                }
                            },
                        )
                        PillButton(if (busy != null) "Adding…" else "Add") { follow(address) }
                    }
                    Text(
                        message ?: busy?.let { "Looking for a feed at $it…" }
                            ?: "Paste a site and $appName finds its feed. RSS and Atom work, including YouTube channel pages and Mastodon profile feeds.",
                        color = if (message != null) skin.danger else skin.onSurface.copy(alpha = 0.6f),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = 6.dp),
                    )
                }
            }
            if (state.sources.isNotEmpty()) {
                item(key = "following") { SheetLabel("Following") }
                items(state.sources, key = { "source-${it.id}" }) { source ->
                    SourceRow(source, onToggle = { env.feed.setEnabled(source.id, it) }, onRemove = { env.feed.removeSource(source.id) })
                }
            }
            if (suggestions.isNotEmpty()) {
                item(key = "suggested") { SheetLabel("Suggestions") }
                item(key = "chips") {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { suggestion ->
                            PillButton("+ ${suggestion.title}") { follow(suggestion.url, suggestion.title) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SheetLabel(text: String) {
    Text(text, color = skin.onSurface.copy(alpha = 0.7f), fontSize = 14.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 10.dp, start = 4.dp))
}

@Composable
private fun SourceRow(source: FeedSource, onToggle: (Boolean) -> Unit, onRemove: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(22.dp)).background(skin.card).padding(start = 18.dp, end = 10.dp, top = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(source.title, color = skin.onSurface, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                source.error ?: FeedStore.hostOf(source.url),
                color = if (source.error != null) skin.danger else skin.onSurface.copy(alpha = 0.55f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Switch(checked = source.enabled, onCheckedChange = onToggle)
        Spacer(Modifier.width(6.dp))
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClick = onRemove),
            contentAlignment = Alignment.Center,
        ) {
            Text("✕", color = skin.onSurface.copy(alpha = 0.7f), fontSize = 16.sp)
        }
    }
}
