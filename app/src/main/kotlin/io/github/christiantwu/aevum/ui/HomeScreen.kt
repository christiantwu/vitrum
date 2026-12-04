package io.github.christiantwu.aevum.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.MutatePriority
import androidx.compose.foundation.gestures.stopScroll
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import io.github.christiantwu.aevum.data.Frost
import androidx.compose.animation.core.tween
import io.github.christiantwu.aevum.data.WidgetItem
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.runtime.key
import android.content.pm.ShortcutInfo
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.ui.platform.LocalContext
import androidx.core.graphics.drawable.toBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationState
import androidx.compose.animation.core.animateDecay
import androidx.compose.animation.splineBasedDecay
import androidx.compose.animation.core.spring
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemGestures
import androidx.compose.foundation.lazy.staggeredgrid.rememberLazyStaggeredGridState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.delay
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.AppCategory
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.ApplyState
import io.github.christiantwu.aevum.data.DrawerOrder
import io.github.christiantwu.aevum.data.DropTarget
import io.github.christiantwu.aevum.data.FolderItem
import io.github.christiantwu.aevum.data.LeftPage
import io.github.christiantwu.aevum.data.ProfileKind
import io.github.christiantwu.aevum.data.StackWidget
import io.github.christiantwu.aevum.data.WidgetProvider
import io.github.christiantwu.aevum.data.searchAccessPlan
import io.github.christiantwu.aevum.icons.IconStyle
import io.github.christiantwu.aevum.icons.IconTheme
import io.github.christiantwu.aevum.system.ImeDragController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import io.github.christiantwu.aevum.share.SetupImport
import kotlinx.coroutines.withTimeoutOrNull

private class OpenFolder(val id: Long, val origin: Rect, val page: Int = 0)

/** One of an app's shortcuts in its long-press menu; [themed] when its icon was dressed as the app's is. */
private data class MenuShortcut(val sc: ShortcutInfo, val icon: ImageBitmap?, val themed: Boolean)

@Composable
fun HomeScreen(
    homePresses: Int,
    homeArrivals: Int,
    onLaunch: (AppEntry, Rect, String) -> Unit,
    onAppInfo: (AppEntry, Rect) -> Unit,
    onUninstall: (AppEntry) -> Unit,
    onAddWidget: (WidgetProvider, Int, Int, Int) -> Unit,
    onAddStackWidget: (WidgetProvider) -> Unit,
    onOpenLink: (String) -> Unit,
    onWindowBlur: (Int) -> Unit,
    onLightSurface: (Boolean) -> Unit,
    onShortcut: (ShortcutInfo, Rect) -> Unit,
    onEditWidget: (Int) -> Unit,
    onRequestHomeRole: () -> Unit,
) {
    val env = LocalAevum.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val haptics = LocalHapticFeedback.current

    val search = remember { RevealState(scope) }
    val drawer = remember { RevealState(scope) }
    // The offer to copy the other Aevum app's setup: made once, on first run, then from Settings.
    val setup = remember { SetupOffer() }
    // The offer of search's permissions together, made once after setup, and whether the copy
    // offer has been made or passed over: this one waits for that, so the two never meet.
    val access = remember { SearchAccessOffer() }
    var setupOfferSettled by remember { mutableStateOf(false) }
    val context = LocalContext.current
    LaunchedEffect(Unit) {
        if (env.home.firstRun && !env.prefs.setupOfferDone) {
            withTimeoutOrNull(2_000) { SetupImport.find(context) }?.takeIf { !it.fresh }?.let { found ->
                env.prefs.setupOfferDone = true
                setup.open(found, replacing = false)
            }
        }
        setupOfferSettled = true
    }
    // What a long press on empty home screen opens: the home screen drawn small over a sheet of
    // wallpapers, which grows into Home settings.
    val studio = remember { StudioState(scope) }
    // A photo comes back to the studio, risen again if Android put it away for the picker, so
    // the photo being set is seen to be set; success closes it like any other wallpaper.
    val wallpaperPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            env.applier.applyPhoto { env.wallpaper.set(uri) }
            studio.open()
        }
    }
    // GrapheneOS can switch an app's network off, and the picture waiting for it is then fetched
    // once it is back on. Where the system has no prompt for it, the switch lives in the app's
    // settings page.
    val askForNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val waiting = (env.applier.state as? ApplyState.NeedsNetwork)?.picture
        if (granted) {
            waiting?.let(env.applier::apply)
        } else {
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }
    // A wallpaper set from the studio puts it away. Android may restart the home screen once a
    // new wallpaper has changed the system's colours, and a sheet left open would vanish mid-use.
    // Only a studio that is up: one already shut would count as on screen for a frame and stop a
    // drawer or search pull under the finger, and one already falling would lose its speed.
    LaunchedEffect(Unit) {
        snapshotFlow { env.applier.applied }.drop(1).collect { if (studio.reveal.isOpen) studio.close() }
    }
    var query by remember { mutableStateOf("") }

    val apps by env.repo.apps.collectAsStateWithLifecycle()
    // Websites and other shortcuts pinned from another app: on the home screen as apps are, and
    // nowhere else, so the launcher, search and categories go on listing apps alone.
    val pinned by env.repo.pinned.collectAsStateWithLifecycle()
    val homeApps = remember(apps, pinned) { apps + pinned.entries }
    val appsByKey = remember(homeApps) { homeApps.associateBy { it.key } }
    val layout by env.home.layout.collectAsStateWithLifecycle()
    val wallpaper by env.wallpaper.bitmap.collectAsStateWithLifecycle()
    val categories by env.categories.state.collectAsStateWithLifecycle()
    val byCategory = env.prefs.drawerOrder == DrawerOrder.Categories
    // A category heading's options, and the sheet that files an app or renames a category.
    var categoryMenu by remember { mutableStateOf<Pair<AppCategory, Rect>?>(null) }
    var categoryTask by remember { mutableStateOf<CategoryTask?>(null) }

    // One layout, adapted: a wide window (tablet, unfolded foldable) shows two pages side by side.
    val container = LocalWindowInfo.current.containerSize
    val wide = with(density) { container.width.toDp() } >= 600.dp
    val pagesPerScreen = if (wide) 2 else 1
    val searchDistance = with(density) { 220.dp.toPx() }
    val drawerDistance = container.height * 0.5f
    val searchDistanceNow = rememberUpdatedState(searchDistance)
    val drawerDistanceNow = rememberUpdatedState(drawerDistance)

    val editor = remember { HomeEditor(env.home, scope) }
    // A screen past the last one appears while an icon is in the air, so there is always somewhere
    // new to put it. A whole screen: with two pages side by side and an odd number of pages, one
    // more page would only fill the last screen's empty half.
    val screenCount = ((layout.pageCount + pagesPerScreen - 1) / pagesPerScreen).coerceAtLeast(1) +
        if (editor.dragging) 1 else 0

    // The optional page to the left of home sits in front of the home screens in the pager.
    val leftPage = env.prefs.leftPage
    val feedPages = if (leftPage == LeftPage.Off) 0 else 1
    val pager = rememberPagerState(initialPage = feedPages) { screenCount + feedPages }
    val feedList = rememberLazyStaggeredGridState()
    val onFeed = feedPages == 1 && pager.currentPage == 0
    val onFeedNow = rememberUpdatedState(onFeed)
    val feedPagesNow = rememberUpdatedState(feedPages)
    // 1 with the left page fully on screen, 0 on the home pages; drives everything that hands over.
    val feedReveal = remember {
        { if (feedPagesNow.value == 0) 0f else (1f - (pager.currentPage + pager.currentPageOffsetFraction)).coerceIn(0f, 1f) }
    }
    // Turning the page on or off shifts every index by one; stay on the page being looked at.
    var knownFeedPages by remember { mutableIntStateOf(feedPages) }
    LaunchedEffect(feedPages) {
        if (feedPages != knownFeedPages) {
            pager.scrollToPage((pager.currentPage + feedPages - knownFeedPages).coerceAtLeast(0))
            knownFeedPages = feedPages
        }
    }
    LaunchedEffect(onFeed, leftPage) {
        if (onFeed && leftPage == LeftPage.Feed) env.feed.refresh(force = false)
    }

    // The widget picker: closed, open on everything, or open on one app's widgets.
    var pickerOpen by remember { mutableStateOf(false) }
    var pickerPackage by remember { mutableStateOf<String?>(null) }
    var pickerForStack by remember { mutableStateOf(false) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var stackMenu by remember { mutableStateOf<Pair<StackWidget, Rect>?>(null) }
    // Which apps offer widgets, so their icon menus can say so.
    val widgetPackages by produceState(emptySet<String>(), apps) {
        value = withContext(Dispatchers.Default) { env.widgets.providers().map { it.packageName }.toSet() }
    }

    var openFolder by remember { mutableStateOf<OpenFolder?>(null) }
    val folderReveal = remember { Animatable(0f) }
    fun closeFolder(instantly: Boolean = false) {
        scope.launch {
            if (instantly) folderReveal.snapTo(0f) else folderReveal.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f))
            openFolder = null
        }
    }

    var openCategory by remember { mutableStateOf<OpenCategoryFolder?>(null) }
    val categoryReveal = remember { Animatable(0f) }
    fun closeCategory(instantly: Boolean = false) {
        scope.launch {
            if (instantly) categoryReveal.snapTo(0f) else categoryReveal.animateTo(0f, spring(dampingRatio = 1f, stiffness = 520f))
            openCategory = null
        }
    }

    val touchSlop = LocalViewConfiguration.current.touchSlop
    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    SideEffect {
        search.useSearchMotion()
        editor.container = Size(container.width.toFloat(), container.height.toFloat())
        editor.pagesPerScreen = pagesPerScreen
        editor.rtl = rtl
        editor.shows = { it in appsByKey }
        env.home.pagesPerScreen = pagesPerScreen
        // The editor counts home screens only; the left page is not somewhere icons can go.
        editor.currentScreen = { pager.currentPage - feedPagesNow.value }
        editor.touchSlop = touchSlop
        with(density) {
            editor.edgeWidth = 28.dp.toPx()
            editor.labelLift = 11.dp.toPx()
            editor.iconSize = env.prefs.iconSize.dp.toPx()
            editor.removeZoneBottom = (statusBar + 76.dp).toPx()
        }
        editor.screenCount = { pager.pageCount - feedPagesNow.value }
        editor.showScreen = { pager.animateScrollToPage(it + feedPagesNow.value) }
        editor.onDragStarted = {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            if (openCategory != null) closeCategory(instantly = true)
            if (drawer.progress > 0f) drawer.close()
            if (search.progress > 0f) search.close()
            if (openFolder != null) closeFolder()
        }
    }

    val actions = remember {
        HomeActions(
            launch = onLaunch,
            openFolder = { id, origin, page ->
                openFolder = OpenFolder(id, origin, page)
                scope.launch { folderReveal.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 360f)) }
            },
        )
    }
    // Apps from the drawer or search can be picked up and dropped onto the home screen. Private
    // Space apps get their menu but stay where they are: the home screen is visible while locked.
    val pickUp: (AppEntry, Rect, IconStyle) -> Unit = remember {
        { entry, bounds, style ->
            editor.begin(
                DragSource.New(entry.key),
                DragVisual.App(entry, style),
                bounds,
                draggable = entry.profile != ProfileKind.Private,
            )
        }
    }

    val iconShape = env.prefs.iconShape
    val iconPx = with(density) { env.prefs.iconSize.dp.roundToPx() }
    val iconStyles = listOf(LocalSkin.current.iconAccent, LocalSkin.current.iconQuiet).distinct()
    // Every style an icon is drawn in. A mini left out would be thrown away by each prewarm.
    val liveStyles = (iconStyles + iconStyles.map { it.mini() }).distinct()
    // The minis on small folders' faces, at the size those faces draw them. Category clusters
    // draw theirs at a size set by the card, so they render as their cards appear.
    val faceStyle = LocalSkin.current.iconAccent.mini()
    val facePx = with(density) { (env.prefs.iconSize.dp * FOLDER_MINI).roundToPx() }
    val faceKeys = remember(layout) {
        (layout.desktop.map { it.item } + layout.dock)
            .filterIsInstance<FolderItem>()
            .filter { !it.large }
            .flatMapTo(HashSet()) { folder -> folder.apps.take(4).map { it.appKey } }
    }
    // A picture of the home screen taken while icons are still being drawn may show the theme
    // before, or none: none is taken meanwhile, and one taken before a prewarm finished is not used.
    var iconsWarming by remember { mutableStateOf(true) }
    var iconsWarmed by remember { mutableIntStateOf(0) }
    LaunchedEffect(homeApps, iconShape, iconPx, iconStyles, faceKeys, facePx) {
        // Not reset when cancelled: the prewarm that replaces this one sets it again at once.
        iconsWarming = true
        // In the studio a slider passes through several sizes in a second; only the one it stops
        // on is worth rendering every app for. The icons on screen draw their own meanwhile.
        if (studio.active) delay(350)
        env.icons.prewarm(homeApps, iconShape, iconPx, iconStyles)
        env.icons.prewarm(homeApps.filter { it.key in faceKeys }, iconShape, facePx, listOf(faceStyle))
        // Only once the new icons are ready: until then the old ones stand in for them.
        env.icons.retain(iconShape, liveStyles)
        iconsWarmed++
        iconsWarming = false
    }

    val homeGlass = rememberHomeGlass(wallpaper, search, studio)
    // The feed story being read, the picture of its card the reader grows from, and a way to close it.
    var reading by remember { mutableStateOf<ReaderRequest?>(null) }
    var readerClose by remember { mutableIntStateOf(0) }
    val readerSnapshot = rememberGraphicsLayer()
    // A picture of the home screen for the rising launcher's sheet to show the dock and icons
    // through itself: blurred once, no live blur per frame. It is taken ahead of time, half a
    // second after the home screen comes to rest, because reading the screen back makes the
    // render thread wait for the GPU, which cost the launcher's first frames when it was taken
    // as the pull began. A picture of another page, layout or theme, or one over a minute old (a
    // clock widget moves on), is not used; then one is taken on the spot, as before.
    val activity = LocalActivity.current
    val homeBehind = remember { HomeBehind() }
    val lifecycleForSnapshot = LocalLifecycleOwner.current
    var resumes by remember { mutableIntStateOf(0) }
    var resumed by remember { mutableStateOf(false) }
    DisposableEffect(lifecycleForSnapshot) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    resumes++
                    resumed = true
                }
                Lifecycle.Event.ON_PAUSE -> resumed = false
                else -> Unit
            }
        }
        lifecycleForSnapshot.lifecycle.addObserver(observer)
        onDispose { lifecycleForSnapshot.lifecycle.removeObserver(observer) }
    }
    // Everything the picture shows: the page, and the layout, apps, look and visit it was taken in.
    val homeNow = rememberUpdatedState(
        listOf(layout, appsByKey, LocalSkin.current, env.prefs.iconSize, env.prefs.iconShape, wallpaper, resumes),
    )
    // The look is asked for here, when a key is made, and not with the rest: read while composing,
    // a transparency slider would rebuild the whole home screen at every step it passes. So are the
    // finished prewarms, which would rebuild it each time one ends. The skin changes the moment the
    // icon theme or palette does, the icons only as they finish rendering, so the picture also
    // waits for the prewarm after it.
    fun behindKey(): HomeBehind.Key =
        HomeBehind.Key(pager.currentPage, listOf(homeNow.value, homeLookKey(env.prefs), iconsWarmed))
    LaunchedEffect(Unit) {
        snapshotFlow { drawer.progress > 0f }.distinctUntilChanged().collectLatest { rising ->
            if (!rising) {
                homeBehind.shown.snapTo(0f)
                homeBehind.image = null
                return@collectLatest
            }
            val window = activity?.window ?: return@collectLatest
            homeBehind.image = homeBehind.readyFor(behindKey()) ?: captureSoftened(window) ?: return@collectLatest
            homeBehind.shown.animateTo(1f, tween(140))
        }
    }
    val skin = LocalSkin.current
    // The blurred wallpaper, under the glass app's sheets and left page; Material You never shows it.
    val frost = rememberFrostedWallpaper()

    // Search owns the keyboard: it rises and falls with the reveal instead of animating on its own.
    val view = LocalView.current
    val ime = remember(view) { ImeDragController(view) }
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(search, ime) {
        // Whether this release has been dealt with: the keyboard is shown as soon as the finger
        // lifts toward open, not when the spring finally comes to rest a second later.
        var releaseHandled = false
        // How much of the keyboard is up since the finger let go; null while a finger has it.
        var held: Float? = null
        snapshotFlow { search.progress to search.settled }.collect { (progress, settled) ->
            if (!settled) {
                if (search.isDragging) releaseHandled = false
                // Ask for the keyboard while the finger has it; after release it is too late to follow.
                if (progress > 0.005f && !ime.isControlling && !releaseHandled) {
                    runCatching { focus.requestFocus() }
                    ime.begin()
                }
                // Under the finger the keyboard follows the reveal. Once let go it only goes on
                // toward where search is heading: the reveal bounces past rest and back, and the
                // keyboard must not come up, drop back a little and come up again with it.
                held = if (search.isDragging) null else settlingKeyboard(held, progress, opening = search.isOpen)
                ime.update(held ?: progress)
                if (!search.isDragging && !releaseHandled) {
                    releaseHandled = true
                    // Under control the keyboard rides the spring and is finished at rest;
                    // without it, show or hide it now.
                    if (!ime.isControlling) ime.finish(shown = search.isOpen)
                }
            } else {
                releaseHandled = false
                held = null
                ime.update(progress)
                if (progress > 0.5f) {
                    runCatching { focus.requestFocus() }
                    ime.finish(shown = true)
                } else {
                    ime.finish(shown = false)
                    focusManager.clearFocus()
                    query = ""
                }
            }
        }
    }
    // Safety net: open and at rest, but the keyboard is not up (the field had not connected to
    // the keyboard yet when it was asked for): ask once more.
    LaunchedEffect(search, ime) {
        snapshotFlow { search.settled && search.progress > 0.5f }.distinctUntilChanged().collectLatest { open ->
            if (!open) return@collectLatest
            kotlinx.coroutines.delay(300)
            if (!ime.isImeVisible) {
                runCatching { focus.requestFocus() }
                ime.ensureShown()
            }
        }
    }

    WindowBlurEffect(hasWallpaper = wallpaper != null, drawer = drawer, onWindowBlur = onWindowBlur)

    // A light Material surface over the whole screen needs dark status-bar icons to stay readable.
    LaunchedEffect(skin, pickerOpen) {
        snapshotFlow {
            // The launcher's sheet and the studio's stop short of the status bar, so only these
            // reach under it; above the studio's sheet is the dimmed home screen.
            !skin.dark && (pickerOpen || search.progress > 0.5f || feedReveal() > 0.5f)
        }.collect { onLightSurface(it) }
    }

    LaunchedEffect(homePresses) {
        if (homePresses == 0) return@LaunchedEffect
        when {
            setup.source != null -> setup.close()
            access.plan != null -> access.close()
            reading != null -> readerClose++
            categoryTask != null -> categoryTask = null
            categoryMenu != null -> categoryMenu = null
            editor.menu != null -> editor.menu = null
            stackMenu != null -> stackMenu = null
            editor.resizing != null -> editor.resizing = null
            pickerOpen -> pickerOpen = false
            sourcesOpen -> sourcesOpen = false
            openFolder != null -> closeFolder()
            openCategory != null -> closeCategory()
            studio.active -> studio.close()
            search.progress > 0f -> search.close()
            drawer.progress > 0f -> drawer.close()
            else -> pager.animateScrollToPage(feedPages)
        }
    }
    // Home from another app leaves the feed page if the user was there, but keeps the current
    // home page so return-to-icon animations never collide with a page jump.
    LaunchedEffect(homeArrivals) {
        if (homeArrivals == 0) return@LaunchedEffect
        reading?.let { env.feed.markRead(it.item) }
        reading = null
        sourcesOpen = false
        studio.snapClosed()
        if (onFeed) pager.scrollToPage(feedPages)
    }
    // Reset overlays synchronously when leaving the home screen so returning via swipe-home
    // never flashes a stale drawer, search sheet, or open folder for a frame. The search access
    // sheet stays, as the copy offer does: it is shown once, and leaving is not an answer to it.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                search.snapClosed()
                drawer.snapClosed()
                studio.snapClosed()
                pickerOpen = false
                sourcesOpen = false
                stackMenu = null
                categoryMenu = null
                categoryTask = null
                editor.cancel()
                editor.resizing = null
                if (openFolder != null) {
                    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        folderReveal.snapTo(0f)
                        openFolder = null
                    }
                }
                if (openCategory != null) {
                    scope.launch(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) {
                        categoryReveal.snapTo(0f)
                        openCategory = null
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val backEnabled by remember(
        categoryTask, categoryMenu, editor.menu, stackMenu, editor.resizing,
        pickerOpen, sourcesOpen, openFolder, openCategory, studio.active, onFeed, setup.source, access.plan,
    ) {
        derivedStateOf {
            setup.source != null || access.plan != null || categoryTask != null || categoryMenu != null || editor.menu != null ||
                stackMenu != null || editor.resizing != null || pickerOpen || sourcesOpen ||
                openFolder != null || openCategory != null || studio.active || search.isOpen || drawer.isOpen || onFeed
        }
    }
    BackHandler(enabled = backEnabled) {
        when {
            setup.source != null -> setup.close()
            access.plan != null -> access.close()
            categoryTask != null -> categoryTask = null
            categoryMenu != null -> categoryMenu = null
            editor.menu != null -> editor.menu = null
            stackMenu != null -> stackMenu = null
            editor.resizing != null -> editor.resizing = null
            pickerOpen -> pickerOpen = false
            sourcesOpen -> sourcesOpen = false
            openFolder != null -> closeFolder()
            openCategory != null -> closeCategory()
            // Already on its way down, it is only let finish: going back to the wallpapers now
            // would shrink the sheet while it falls.
            studio.active -> if (studio.reveal.isOpen) studio.back()
            search.isOpen -> search.close()
            drawer.isOpen -> drawer.close()
            else -> scope.launch { pager.animateScrollToPage(feedPages) }
        }
    }

    val searchVisible by remember { derivedStateOf { search.progress > 0.02f } }
    // Whether no sheet, menu, folder or drag has the screen, asked of the states themselves: a
    // watcher outside composition gets the answer as of now, where the mirror below only hears
    // of a change at the next frame.
    fun surfacesFree() = setup.source == null && access.plan == null && !pickerOpen && !sourcesOpen &&
        !studio.active && editor.session == null && editor.menu == null && editor.resizing == null &&
        openFolder == null && openCategory == null && categoryMenu == null && categoryTask == null && stackMenu == null &&
        reading == null
    val surfacesEnabled = surfacesFree() && !onFeed
    val surfacesEnabledNow = rememberUpdatedState(surfacesEnabled)
    // Whether a finger is on the screen, and how fast and when the last one left it sideways: kept
    // by a touch watcher on the root below, read by the pager's backstop. Not read in composition.
    val fingerDown = remember { mutableStateOf(false) }
    val releaseVelocityX = remember { floatArrayOf(0f) }
    val releaseUptime = remember { longArrayOf(0L) }
    // Backstop: the home pages must never be left resting part-turned. The pager's link with a
    // folder's own pager no longer strands it (see rememberHomePagerLink), but anything that moves
    // it raw or cuts a page turn short could. So once no finger is down, nothing is moving it and
    // no icon is in the air, a part-turned page is finished, toward where the last swipe was
    // heading. A fling or a page turn of Aevum's own always ends on a page, so it is never touched.
    LaunchedEffect(pager) {
        fun stranded() = !fingerDown.value && !pager.isScrollInProgress && editor.session == null &&
            editor.resizing == null && abs(pager.currentPageOffsetFraction) > 0.001f
        while (true) {
            snapshotFlow { stranded() }.first { it }
            val seenAt = SystemClock.uptimeMillis()
            // A fling or settle about to begin after a finger lifts gets time to start.
            delay(100)
            if (!stranded()) continue
            // The last swipe's direction counts only if it just ended; anything else that left
            // the pages part-turned settles them on the nearer page.
            val recent = seenAt - releaseUptime[0] <= 400
            val page = pager.restingPage(if (recent) releaseVelocityX[0] else 0f)
            Log.w("AevumPager", "pages left part-turned at ${pager.currentPage + pager.currentPageOffsetFraction}; settling on $page")
            // In a job of its own: a touch that interrupts the settle ends that job, not this watch.
            launch { pager.animateScrollToPage(page) }.join()
        }
    }
    // The drawer's picture of the home screen, taken ahead of time: only while Aevum is in front
    // and nothing is open, moving or half-turned, so no menu, sheet or folder is ever in it, and
    // not while icons are still being drawn.
    // Taken a moment after the screen comes to rest, again two seconds later (icons and widgets
    // fill in after a start), then every 45 s while it stays at rest, so it is never too old.
    LaunchedEffect(Unit) {
        snapshotFlow {
            val atRest = resumed && surfacesEnabledNow.value && !pager.isScrollInProgress &&
                pager.currentPageOffsetFraction == 0f && drawer.progress == 0f && search.progress == 0f &&
                editor.session == null && editor.menu == null && !onFeedNow.value && !iconsWarming
            if (atRest) behindKey() else null
        }.distinctUntilChanged().collectLatest { key ->
            if (key == null) return@collectLatest
            delay(250)
            var wait = 2_000L
            while (true) {
                val window = activity?.window ?: return@collectLatest
                captureSoftened(window)?.let { homeBehind.ready(key, it) }
                delay(wait)
                wait = 45_000L
            }
        }
    }
    // Search's permissions, asked for together once: after setup on a new install, at the first
    // start after the update on an old one. It waits for the copy offer to be over and the home
    // screen to have rested a moment, so it never rises under a finger or over another sheet.
    LaunchedEffect(Unit) {
        if (env.prefs.searchAccessOffered) return@LaunchedEffect
        // The first run's starting screen waits on the same thing, so the sheet rises over icons.
        env.repo.apps.first { it.isNotEmpty() }
        // Asked of the states themselves, not surfacesEnabledNow: that hears of a folder or the copy
        // offer opening only at the next frame, and a tap lifting just as the wait ends would put
        // this sheet over what it opened.
        fun atRest() = setupOfferSettled && resumed && surfacesFree() && !onFeedNow.value &&
            !fingerDown.value && search.progress == 0f && drawer.progress == 0f && !pager.isScrollInProgress
        while (true) {
            snapshotFlow { atRest() }.first { it }
            // Long enough for the copy sheet to have slid away, so the two scrims never stack.
            delay(700)
            if (atRest()) break
        }
        // Saved before the sheet opens, as the copy offer is: the app going away with it up must
        // not bring it back.
        env.prefs.searchAccessOffered = true
        // The chips were put away: the user has said not to suggest these.
        if (env.prefs.searchSourcesHintHidden) return@LaunchedEffect
        val plan = searchAccessPlan(env.spotlight.permissions()) { env.prefs.askedFor(it.name) }
        if (!plan.isEmpty) access.open(plan)
    }
    val navBottomPx = with(density) {
        maxOf(
            WindowInsets.navigationBars.getBottom(density),
            WindowInsets.systemGestures.getBottom(density),
            36.dp.roundToPx(),
        ).toFloat()
    }
    val statusTopPx = WindowInsets.statusBars.getTop(density).toFloat()
    val containerHeightNow = rememberUpdatedState(container.height.toFloat())
    val navBottomNow = rememberUpdatedState(navBottomPx)
    val statusTopNow = rememberUpdatedState(statusTopPx)
    // A swipe that starts on a widget is swallowed by the widget's own view, so the pager and the
    // search and drawer gestures never hear about it. Those swipes are recognised here instead.
    // Checked lazily inside pointerInput so reading progress never recomposes HomeScreen.
    val widgetSwipesAllowed = rememberUpdatedState(surfacesEnabled || onFeed)
    // Glass records the scene to look through only while an overlay that refracts it is open,
    // avoiding double-drawing Workspace on every frame of drawer opens and page swipes.
    val sceneOverlayOpen by remember(
        openFolder, editor.menu, editor.dragging, categoryMenu, stackMenu, categoryTask, setup.source, access.plan,
    ) {
        derivedStateOf {
            // Not search: its glass looks through the wallpaper (the icons have faded), not the
            // scene. Nor the studio: nothing on its sheet looks through to the home screen.
            openFolder != null || editor.menu != null || editor.dragging || categoryMenu != null ||
                stackMenu != null || categoryTask != null || setup.source != null || access.plan != null
        }
    }

    CompositionLocalProvider(
        *homeGlassLocals(homeGlass),
        LocalIconSize provides env.prefs.iconSize.dp,
    ) {
        Box(
            Modifier
                .fillMaxSize()
                // An icon in the air is steered from here, ahead of every child, so the drag
                // carries on even when the thing it was picked up from has gone.
                // Watches every touch, whatever takes it, for the pager's backstop: whether a finger
                // is down and how fast the last one left sideways. Keyed on nothing, so it never
                // restarts mid-touch and misses a lift; it only looks, never consumes.
                .pointerInput(Unit) {
                    val swipe = VelocityTracker()
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val down = event.changes.firstOrNull { it.pressed }
                            val primary = down ?: event.changes.firstOrNull() ?: continue
                            if (event.changes.size == 1 && primary.changedToDownIgnoreConsumed()) swipe.resetTracking()
                            swipe.addPosition(primary.uptimeMillis, primary.position)
                            if (down == null && fingerDown.value) {
                                releaseVelocityX[0] = swipe.calculateVelocity().x
                                releaseUptime[0] = primary.uptimeMillis
                            }
                            fingerDown.value = down != null
                        }
                    }
                }
                // Keyed on the editor only (the distances are read as they are now): a key that
                // changed mid-swipe, as the screen's height does on a fold, would restart this and
                // drop the swipe's settle.
                .pointerInput(editor) {
                    val velocity = VelocityTracker()
                    var start = Offset.Zero
                    var last = Offset.Zero
                    var axis = 0 // 0 undecided, 1 vertical (search or drawer), 2 horizontal (pages)
                    var surface: RevealState? = null
                    awaitPointerEventScope {
                        while (true) {
                            val event = awaitPointerEvent(PointerEventPass.Initial)
                            val down = event.changes.firstOrNull { it.pressed }
                            val primary = down ?: event.changes.firstOrNull() ?: continue
                            editor.lastPointer = primary.position
                            if (event.changes.size == 1 && primary.changedToDownIgnoreConsumed()) {
                                // A fresh touch. An icon still landing in a folder is not waited
                                // for: the folder is finished at once, so this touch can open or lift it.
                                editor.settleMerge()
                                // If it is on a widget, the widget says so right after this.
                                editor.widgetTouch = null
                                start = primary.position
                                last = start
                                axis = 0
                                surface = null
                                velocity.resetTracking()
                            }
                            if (editor.session != null && !editor.landing) {
                                if (down != null) editor.onMove(down.position) else editor.onRelease()
                                event.changes.forEach { it.consume() }
                                continue
                            }
                            val touch = editor.widgetTouch ?: continue
                            if ((!widgetSwipesAllowed.value || search.progress != 0f || drawer.progress != 0f) && axis == 0) continue
                            velocity.addPosition(primary.uptimeMillis, primary.position)
                            if (down != null) {
                                val total = down.position - start
                                if (axis == 0) {
                                    if (abs(total.y) > viewConfiguration.touchSlop && abs(total.y) > abs(total.x) && !touch.scrollsVertically) {
                                        axis = 1
                                        surface = if (total.y > 0) search else drawer
                                        last = down.position
                                    } else if (abs(total.x) > viewConfiguration.touchSlop && abs(total.x) > abs(total.y) && !touch.scrollsHorizontally) {
                                        axis = 2
                                        last = down.position
                                        // A settle still running from the swipe before would pull
                                        // against the finger toward a page it chose when it began.
                                        if (pager.isScrollInProgress) scope.launch { pager.stopScroll(MutatePriority.UserInput) }
                                    }
                                }
                                if (axis == 1 && onFeedNow.value) {
                                    // On the left page a vertical swipe scrolls the page.
                                    feedList.dispatchRawDelta(last.y - down.position.y)
                                } else if (axis == 1) {
                                    val dy = down.position.y - last.y
                                    if (surface === search) search.dragBy(dy / searchDistanceNow.value) else drawer.dragBy(-dy / drawerDistanceNow.value)
                                } else if (axis == 2) {
                                    pager.dispatchRawDelta(last.x - down.position.x)
                                }
                                if (axis != 0) {
                                    last = down.position
                                    event.changes.forEach { it.consume() }
                                }
                            } else {
                                val v = velocity.calculateVelocity()
                                if (axis == 1 && onFeedNow.value) {
                                    // Carry the scroll on with the finger's speed, as a list would.
                                    val decay = splineBasedDecay<Float>(this@pointerInput)
                                    scope.launch {
                                        var travelled = 0f
                                        feedList.scroll {
                                            AnimationState(0f, -v.y).animateDecay(decay) {
                                                scrollBy(value - travelled)
                                                travelled = value
                                            }
                                        }
                                    }
                                } else if (axis == 1) {
                                    if (surface === search) search.settle(v.y / searchDistanceNow.value) else drawer.settle(-v.y / drawerDistanceNow.value)
                                } else if (axis == 2) {
                                    val page = pager.restingPage(v.x)
                                    scope.launch { pager.animateScrollToPage(page) }
                                }
                                if (axis != 0) event.changes.forEach { it.consume() }
                                axis = 0
                                editor.widgetTouch = null
                            }
                        }
                    }
                }
                // Vertical drags for pull-down search and pull-up drawer. Ignores touches starting
                // in the bottom gesture-nav bar or top status bar, and cleanly reverts instead of
                // flinging open if Android's system gesture navigation cancels the pointer stream.
                .pointerInput(searchDistance, drawerDistance) {
                    val velocity = VelocityTracker()
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        if (!surfacesEnabledNow.value) return@awaitEachGesture
                        val openSurface = when {
                            search.progress > 0.01f -> search
                            drawer.progress > 0.01f -> drawer
                            else -> null
                        }
                        if (openSurface == null) {
                            if (down.position.y > containerHeightNow.value - navBottomNow.value) return@awaitEachGesture
                            if (down.position.y < statusTopNow.value) return@awaitEachGesture
                        }
                        var target: RevealState? = openSurface
                        val startedOpen = openSurface != null
                        var dragging = false
                        var lastY = down.position.y
                        var cancelled = false
                        velocity.resetTracking()
                        velocity.addPosition(down.uptimeMillis, down.position)
                        while (true) {
                            val event = awaitPointerEvent()
                            val change = event.changes.firstOrNull { it.id == down.id }
                            if (change == null) {
                                cancelled = true
                                break
                            }
                            if (change.isConsumed) {
                                cancelled = true
                                break
                            }
                            if (!change.pressed) {
                                if (!change.changedToUp()) cancelled = true
                                break
                            }
                            if (!surfacesEnabledNow.value) {
                                cancelled = true
                                break
                            }
                            velocity.addPosition(change.uptimeMillis, change.position)
                            val total = change.position - down.position
                            if (!dragging) {
                                if (abs(total.x) > viewConfiguration.touchSlop && abs(total.x) > abs(total.y)) {
                                    // Horizontal swipe belongs to the pager.
                                    return@awaitEachGesture
                                }
                                if (abs(total.y) > viewConfiguration.touchSlop && abs(total.y) > abs(total.x)) {
                                    dragging = true
                                    if (target == null) target = if (total.y > 0f) search else drawer
                                    lastY = change.position.y
                                }
                            }
                            if (dragging) {
                                val dy = change.position.y - lastY
                                lastY = change.position.y
                                if (target === search) search.dragBy(dy / searchDistance)
                                else target?.dragBy(-dy / drawerDistance)
                                change.consume()
                            }
                        }
                        if (dragging && target != null) {
                            if (cancelled) {
                                if (startedOpen) target.open() else target.close()
                            } else {
                                val vy = velocity.calculateVelocity().y
                                if (target === search) search.settle(vy / searchDistance)
                                else target.settle(-vy / drawerDistance)
                            }
                        }
                    }
                },
        ) {
            // The home screen itself, which the studio draws small: it all shrinks together, the
            // dock and the dimming with the pages, and what comes after (the launcher, search,
            // every sheet) stays full size over it.
            Box(Modifier.fillMaxSize().studioPreview(studio, { wallpaper }, { frost }, skin, editor, { layout })) {
                // The scene: everything glass can see through to, on top of the wallpaper. In a
                // layer of its own, so a frame of the studio draws it small as it is, instead of
                // recording it again and giving the dock's glass a new picture to refract.
                Box(Modifier.fillMaxSize().graphicsLayer()) {
                    HomeScene(homeGlass, sceneOverlayOpen) {
                        FeedRevealBackdrop(frost, feedReveal)
                        Workspace(
                            layout = layout,
                            apps = appsByKey,
                            pager = pager,
                            pagesPerScreen = pagesPerScreen,
                            feedPages = feedPages,
                            feedReveal = feedReveal,
                            feed = {
                                FeedPage(
                                    mode = leftPage,
                                    listState = feedList,
                                    wide = wide,
                                    frosted = frost,
                                    editor = editor,
                                    sourcesOpen = sourcesOpen,
                                    onSourcesOpenChange = { sourcesOpen = it },
                                    onOpen = { request -> if (reading == null) reading = request },
                                    reading = { reading?.item?.key },
                                    snapshot = readerSnapshot,
                                    onAddWidget = {
                                        pickerPackage = null
                                        pickerForStack = true
                                        pickerOpen = true
                                    },
                                    onStackMenu = { widget, bounds -> stackMenu = widget to bounds },
                                )
                            },
                            editor = editor,
                            openFolderId = openFolder?.id,
                            actions = actions,
                            onLongPressEmpty = {
                                // Not while search or the launcher is part-way out: the press is
                                // the end of a pull, not a request.
                                if (search.progress == 0f && drawer.progress == 0f) {
                                    haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    // From the left page, to the first home page: that is what
                                    // the studio shows small and what its settings change.
                                    if (onFeedNow.value) scope.launch { pager.animateScrollToPage(feedPagesNow.value) }
                                    studio.open()
                                }
                            },
                            modifier = Modifier.graphicsLayer {
                                val d = drawer.progress.coerceIn(0f, 1f)
                                val s = search.progress.coerceIn(0f, 1f)
                                // Material You also sinks the page back a little under search.
                                val scale = homeScaleUnderSearch(s)
                                scaleX = scale
                                scaleY = scale
                                // Icons and widgets fade as search is pulled down, as the dock does
                                // and as they do under the rising launcher. A layer property:
                                // nothing re-records.
                                alpha = ((1f - d) * (1f - 1.6f * s).coerceIn(0f, 1f)).coerceIn(0f, 1f)
                            },
                        )
                    }
                }

                // Dim the home screen under search and the rising drawer.
                Box(
                    Modifier
                        .fillMaxSize()
                        .drawBehind {
                            val s = search.progress.coerceIn(0f, 1f)
                            val d = drawer.progress.coerceIn(0f, 1f)
                            val dim = homeDimAlpha(s, d, skin)
                            if (dim > 0f) drawRect(Color.Black, alpha = dim)
                        },
                )
                if (searchVisible) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { search.close() },
                    )
                }

                // Under the launcher: the sheet slides over it while it stays put and fades out.
                Dock(
                    layout = layout,
                    apps = appsByKey,
                    editor = editor,
                    openFolderId = openFolder?.id,
                    actions = actions,
                    pagesPerScreen = pagesPerScreen,
                    modifier = Modifier.align(Alignment.BottomCenter),
                    layerBlock = {
                        val d = drawer.progress.coerceIn(0f, 1f)
                        val other = max(search.progress, feedReveal()).coerceIn(0f, 1f)
                        val fade = (1f - 1.6f * other).coerceIn(0f, 1f) * (1f - d)
                        alpha = fade
                        // Off screen once gone, so it cannot take touches meant for what is over it.
                        translationY = if (fade <= 0.001f || feedReveal() >= 1f) size.height * 3f else other * 36.dp.toPx()
                    },
                )
            }

            AppDrawer(
                state = drawer,
                apps = apps,
                wide = wide,
                dragDistance = drawerDistance,
                frosted = frost,
                // The launcher follows the home grid's columns; a wide screen gets three more.
                columns = if (wide) layout.columns + 3 else layout.columns,
                behind = homeBehind,
                categories = if (byCategory) categories else null,
                openCategoryKey = { openCategory?.key },
                onOpenCategory = { req ->
                    openCategory = req
                    scope.launch { categoryReveal.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 360f)) }
                },
                onCategoryMenu = { category, anchor -> categoryMenu = category to anchor },
                onLaunch = { entry, bounds -> onLaunch(entry, bounds, "drawer") },
                onLongPress = pickUp,
            )

            SearchSurface(
                state = search,
                apps = apps,
                query = query,
                onQueryChange = { query = it },
                focus = focus,
                wide = wide,
                onLaunch = { entry, bounds -> onLaunch(entry, bounds, "search") },
                onLongPress = pickUp,
                onAppInfo = onAppInfo,
                hasWidgets = { it.component.packageName in widgetPackages },
                onWidgets = { entry ->
                    search.close()
                    pickerPackage = entry.component.packageName
                    pickerForStack = false
                    pickerOpen = true
                },
                onShortcut = onShortcut,
                onClose = { search.close() },
            )

            openFolder?.let { open ->
                val folder = layout.item(open.id) as? FolderItem
                if (folder == null) {
                    // Its last apps were dragged out, or it was removed.
                    LaunchedEffect(open) { closeFolder(instantly = true) }
                } else {
                    FolderPanel(
                        folder = folder,
                        apps = appsByKey,
                        origin = open.origin,
                        page = open.page,
                        progress = { folderReveal.value },
                        editor = editor,
                        onLaunch = { entry, bounds -> onLaunch(entry, bounds, "folder") },
                        onRename = { title -> env.home.update { it.withRenamed(folder.id, title) } },
                        onDismiss = { closeFolder() },
                    )
                }
            }

            openCategory?.let { open ->
                val profileApps = remember(apps, open.profile) { apps.filter { it.profile == open.profile } }
                val liveGroup = remember(profileApps, categories, open.categoryId) {
                    categories.group(profileApps) { it.key }.firstOrNull { it.first?.id == open.categoryId }
                }
                if (liveGroup == null || liveGroup.second.isEmpty()) {
                    LaunchedEffect(open) { closeCategory(instantly = true) }
                } else {
                    val (liveCat, catApps) = liveGroup
                    CategoryFolderOverlay(
                        title = liveCat?.name ?: "Other",
                        category = liveCat,
                        apps = catApps,
                        origin = open.origin,
                        wide = wide,
                        progress = { categoryReveal.value },
                        onLaunch = { entry, bounds -> onLaunch(entry, bounds, "drawer") },
                        onLongPress = pickUp,
                        onMenu = { cat, anchor -> categoryMenu = cat to anchor },
                        onDismiss = { closeCategory() },
                    )
                }
            }

            ResizeFrame(editor, layout) { id, bounds ->
                val before = env.home.layout.value
                env.home.update { it.withWidgetBounds(id, bounds) }
                env.home.layout.value !== before
            }
            RemoveTarget(editor)
            DragOverlay(editor, appsByKey)

            editor.menu?.let { menu ->
                val app = menu.visual as? DragVisual.App
                val entry = app?.entry
                // The app's own quick actions come first, with its icons, as on a Pixel.
                val densityDpi = LocalContext.current.resources.displayMetrics.densityDpi
                // With an icon theme, dressed as the app's own icon is, so the menu is not the one
                // thing left in colour; as its mini, since at this size light and shadow only blur.
                val shortcutStyle = app?.style?.mini()?.takeIf { it.theme != IconTheme.Off }
                val shortcutPx = with(density) { MENU_ICON.roundToPx() }
                // Looked up off the main thread (it asks the system, and loads icons); the menu
                // opens as soon as they are in, a few milliseconds later.
                var loaded by remember(menu) { mutableStateOf<List<MenuShortcut>?>(if (entry == null) emptyList() else null) }
                LaunchedEffect(menu) {
                    if (entry == null) return@LaunchedEffect
                    loaded = withContext(Dispatchers.IO) {
                        env.repo.shortcuts(entry).map { sc ->
                            val d = env.repo.shortcutIcon(sc, densityDpi)
                            // A conversation's icon is the person's photo: themed, a face turns into a
                            // blot of colour or a grey snapshot, so it keeps its own colours as other photos do.
                            val style = shortcutStyle?.takeUnless { d == null || isPerson(sc, d) }
                            val icon = d?.let {
                                if (style != null) {
                                    env.icons.renderDrawable(it, sc.`package`, iconShape, shortcutPx, style)
                                } else {
                                    runCatching { env.icons.drawLocked(sc.`package`) { it.toBitmap(72, 72) }.asImageBitmap() }.getOrNull()
                                }
                            }
                            MenuShortcut(sc, icon, themed = style != null)
                        }
                    }
                }
                val shortcuts = loaded.orEmpty()
                val entries = buildList {
                    shortcuts.forEach { (sc, icon, themed) ->
                        // The long label when it fits ("Start stopwatch", not just "Start"), as Pixels do.
                        val label = sc.longLabel?.toString()?.takeIf { it.isNotBlank() && it.length <= 24 } ?: (sc.shortLabel ?: sc.longLabel ?: "").toString()
                        add(MenuEntry(label, icon = icon, iconBleeds = themed) { onShortcut(sc, menu.anchor) })
                    }
                    val source = menu.source
                    // A pinned shortcut is not an app: its details and "Uninstall" would be those
                    // of the browser it came from. It can only be removed from the home screen.
                    if (entry != null && entry.pinned == null) {
                        val first = size
                        // From the launcher or search, while it is arranged by category. Never for
                        // Private Space: nothing Aevum keeps should say what is in it.
                        if (byCategory && source is DragSource.New && entry.profile != ProfileKind.Private) {
                            val filed = categories.of(entry.key) != null
                            add(MenuEntry(if (filed) "Change category" else "Add to category", divider = first > 0) {
                                categoryTask = CategoryTask.Assign(entry)
                            })
                        }
                        if (entry.component.packageName in widgetPackages) {
                            add(MenuEntry("Widgets", divider = first > 0 && size == first) {
                                pickerPackage = entry.component.packageName
                                pickerForStack = false
                                pickerOpen = true
                            })
                        }
                        add(MenuEntry("App info", divider = first > 0 && size == first) { onAppInfo(entry, menu.anchor) })
                        add(MenuEntry("Uninstall") { onUninstall(entry) })
                    }
                    val folderVisual = menu.visual as? DragVisual.Folder
                    val folder = folderVisual?.folder
                    if (folder != null && source is DragSource.Existing && layout.placement(folder.id) != null) {
                        val large = (layout.item(folder.id) as? FolderItem)?.large == true
                        add(MenuEntry("Open folder") { actions.openFolder(folder.id, menu.anchor, folderVisual.page) })
                        add(MenuEntry(if (large) "Shrink" else "Enlarge") { env.home.update { it.withFolderSize(folder.id, !large) } })
                    }
                    if (menu.visual is DragVisual.Widget && source is DragSource.Existing) {
                        val widget = layout.item(source.id) as? WidgetItem
                        if (widget != null && env.widgets.canEdit(widget.appWidgetId)) {
                            add(MenuEntry("Edit widget") { onEditWidget(widget.appWidgetId) })
                        }
                        add(MenuEntry("Resize") { editor.resizing = source.id })
                    }
                    if (source is DragSource.Existing) {
                        add(MenuEntry("Remove from home", destructive = true) {
                            env.home.update { it.withMoved(source.id, DropTarget.Remove) }
                        })
                    }
                }
                if (loaded != null) {
                    ItemMenuPopup(menu.anchor, entries, dismissible = editor.session == null, onDismiss = { editor.menu = null })
                }
            }

            categoryMenu?.let { (category, anchor) ->
                val index = categories.list.indexOfFirst { it.id == category.id }
                ItemMenuPopup(
                    anchor = anchor,
                    entries = buildList {
                        add(MenuEntry("Rename") { categoryTask = CategoryTask.Rename(category) })
                        if (index > 0) add(MenuEntry("Move up") { env.categories.update { it.withMoved(category.id, -1) } })
                        if (index in 0 until categories.list.lastIndex) {
                            add(MenuEntry("Move down") { env.categories.update { it.withMoved(category.id, 1) } })
                        }
                        add(MenuEntry("Delete category", destructive = true) { env.categories.update { it.withRemoved(category.id) } })
                    },
                    dismissible = true,
                    onDismiss = { categoryMenu = null },
                )
            }
            CategorySheet(categoryTask, onDismiss = { categoryTask = null })

            stackMenu?.let { (widget, anchor) -> StackWidgetMenu(widget, anchor, onEdit = onEditWidget) { stackMenu = null } }

            reading?.let { request ->
                key(request) {
                    ArticleReader(
                        request = request,
                        snapshot = readerSnapshot,
                        frosted = frost,
                        closeSignal = readerClose,
                        onOpenOriginal = onOpenLink,
                        onClosed = {
                            env.feed.markRead(request.item)
                            reading = null
                        },
                    )
                }
            }

            // Under the sheets it leads on to, so the one it opens takes touches at once while
            // the studio is still on its way down.
            Studio(
                studio = studio,
                frosted = frost,
                // The studio stays up behind the photo picker; if Android stops Aevum for it, the
                // studio is put away as everything is.
                onPickPhoto = { wallpaperPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onOpenWidgets = {
                    studio.close()
                    pickerPackage = null
                    pickerForStack = false
                    pickerOpen = true
                },
                onAllowNetwork = {
                    // Switched back on since the picture was turned down (from the system's
                    // settings, say): no need to ask.
                    val waiting = (env.applier.state as? ApplyState.NeedsNetwork)?.picture
                    if (waiting != null && env.feed.networkAllowed()) {
                        env.applier.apply(waiting)
                    } else {
                        askForNetwork.launch(Manifest.permission.INTERNET)
                    }
                },
                onCopySetup = { source ->
                    studio.close()
                    setup.open(source, replacing = true)
                },
                onRequestHomeRole = onRequestHomeRole,
            )

            WidgetPicker(
                visible = pickerOpen,
                onlyPackage = pickerPackage,
                frosted = frost,
                editor = editor,
                onPick = { provider, spanX, spanY ->
                    pickerOpen = false
                    if (pickerForStack) onAddStackWidget(provider) else onAddWidget(provider, spanX, spanY, editor.firstVisiblePage)
                },
                onDismiss = { pickerOpen = false },
            )

            // Always composed, shown or not: Android's answer to its request has to find it here.
            SearchAccessSheet(access)
            SetupCopySheet(setup)
        }
    }
}

/**
 * The window as it is on screen, at a quarter size and lightly blurred: soft enough for glass,
 * icons still recognisable. The copy is scaled on the GPU, so only a small picture is read back.
 */
private suspend fun captureSoftened(window: android.view.Window): ImageBitmap? {
    val view = window.decorView
    if (view.width <= 0 || view.height <= 0) return null
    // Not on screen (stopped, or its surface gone): there is nothing to copy, and asking throws.
    if (!view.isAttachedToWindow || view.windowVisibility != android.view.View.VISIBLE) return null
    val full = android.graphics.Bitmap.createBitmap(view.width / 4, view.height / 4, android.graphics.Bitmap.Config.ARGB_8888)
    val copied = suspendCancellableCoroutine { done ->
        try {
            android.view.PixelCopy.request(
                window,
                full,
                { result -> if (done.isActive) done.resume(result == android.view.PixelCopy.SUCCESS) },
                android.os.Handler(android.os.Looper.getMainLooper()),
            )
        } catch (e: IllegalArgumentException) {
            // The window's surface went away between the check above and the request.
            if (done.isActive) done.resume(false)
        }
    }
    if (!copied) {
        full.recycle()
        return null
    }
    return withContext(Dispatchers.Default) {
        val soft = Frost.blur(full, halvings = 0, radius = 3).also { full.recycle() }
        // Moved to the GPU here, off the main thread, so its first frame on screen uploads nothing.
        val gpu = runCatching { soft.copy(android.graphics.Bitmap.Config.HARDWARE, false) }.getOrNull()
        if (gpu != null) {
            soft.recycle()
            gpu.asImageBitmap()
        } else {
            soft.asImageBitmap()
        }
    }
}

/**
 * Whether [sc] stands for a person rather than one of its app's actions: a conversation a
 * messaging app published, whose icon is that person's photo or letter tile. Not every app files
 * its conversations as such, but a photo handed over as an adaptive bitmap arrives with no
 * background layer, where an action's adaptive artwork keeps one and so stays themed.
 */
private fun isPerson(sc: ShortcutInfo, icon: Drawable): Boolean =
    ShortcutInfo.SHORTCUT_CATEGORY_CONVERSATION in sc.categories.orEmpty() ||
        (icon is AdaptiveIconDrawable && icon.background == null && icon.monochrome == null && icon.foreground is BitmapDrawable)
