package io.github.christiantwu.aevum.ui

import android.app.role.RoleManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.ApplyState
import io.github.christiantwu.aevum.data.CuratedWallpaper
import io.github.christiantwu.aevum.data.DrawerOrder
import io.github.christiantwu.aevum.data.GRID_COLUMN_RANGE
import io.github.christiantwu.aevum.data.GRID_ROW_RANGE
import io.github.christiantwu.aevum.data.ICON_SIZE_RANGE
import io.github.christiantwu.aevum.data.LeftPage
import io.github.christiantwu.aevum.icons.IconTheme
import io.github.christiantwu.aevum.share.SetupImport
import io.github.christiantwu.aevum.share.SetupSource
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

// Home settings: the studio's sheet grown taller, its pages behind a tab bar.

/**
 * Home settings: its title and Done, the tab bar, and the page chosen in it. The title, Done and
 * the tab bar pull the sheet down; the page under them scrolls, and every page is given the same
 * height, so changing page never moves the sheet.
 *
 * [cards] and [pager] are the carousel's, which the Wallpaper page turns to a collection before
 * going back to it.
 */
@Composable
internal fun StudioSettingsPane(
    studio: StudioState,
    cards: StudioCards,
    pager: PagerState,
    bottomPad: Dp,
    onPickPhoto: () -> Unit,
    onCopySetup: (SetupSource) -> Unit,
    onRequestHomeRole: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val current = skin
    val context = LocalContext.current
    val design = studioDesignTab()
    val tabs = remember(design) {
        listOf(
            "Wallpaper" to StudioGlyphs.Wallpaper,
            "Layout" to StudioGlyphs.Layout,
            design.label to design.glyph,
            "More" to StudioGlyphs.More,
        )
    }
    // The other app, when it has a setup worth copying. Looked for here, once a visit, rather than
    // on the More page: there the button would turn up a moment after the page did, and move the
    // one beside it.
    val sibling by produceState<SetupSource?>(null) {
        value = SetupImport.find(context)?.takeIf { !it.fresh }
    }
    Column(
        modifier.fillMaxSize().padding(bottom = 16.dp + bottomPad),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(
            Modifier
                .widthIn(max = 520.dp)
                .fillMaxWidth()
                .studioSheetDrag(studio)
                .padding(top = 7.dp, start = StudioSide, end = StudioSide),
        ) {
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { StudioHandle() }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
                StudioText(
                    "Home settings", 22.sp, 28.sp, current.onSurface,
                    Modifier.weight(1f).semantics { heading() },
                    weight = FontWeight.SemiBold,
                )
                // Its target is the full 44 dp; the word itself lines up with the sheet's edge.
                Box(
                    Modifier
                        .offset(x = 8.dp)
                        .heightIn(min = 44.dp)
                        .widthIn(min = 44.dp)
                        .clip(DoneShape)
                        .clickable(
                            interactionSource = null,
                            indication = ripple(color = current.onSurface),
                            role = Role.Button,
                            onClick = studio::close,
                        )
                        .padding(horizontal = 8.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    StudioText("Done", 16.sp, 20.sp, current.onSurface, weight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(8.dp))
            StudioTabBar(tabs, studio.tab.ordinal) { studio.tab = StudioTab.entries[it] }
            Spacer(Modifier.height(16.dp))
        }
        Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().weight(1f)) {
            AnimatedContent(
                studio.tab,
                Modifier.fillMaxSize(),
                transitionSpec = { fadeIn(tween(160)) togetherWith fadeOut(tween(100)) using null },
                label = "settings page",
            ) { tab ->
                Column(
                    Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = StudioSide),
                    verticalArrangement = Arrangement.spacedBy(StudioRowGap),
                ) {
                    when (tab) {
                        StudioTab.Wallpaper -> WallpaperTab(studio, cards, pager, onPickPhoto)
                        StudioTab.Layout -> LayoutTab(studio)
                        StudioTab.Design -> design.content(this)
                        StudioTab.More -> MoreTab(sibling, onCopySetup, onRequestHomeRole)
                    }
                }
            }
        }
    }
}

private val DoneShape = RoundedCornerShape(22.dp)
private val CollectionShape = RoundedCornerShape(20.dp)
private val CollectionSize = 96.dp

/** Room around the collection tiles for the ring, which sits outside the tile. */
private val RingRoom = 5.dp

// ---------------------------------------------------------------------------------------------
// Wallpaper
// ---------------------------------------------------------------------------------------------

/**
 * The catalog by collection, a tile each, and the two wallpapers that are not in it: a photo of
 * the user's own, and the system's. A tile goes back to the carousel at that collection's first
 * picture; the collection the carousel is on is ringed.
 */
@Composable
private fun WallpaperTab(studio: StudioState, cards: StudioCards, pager: PagerState, onPickPhoto: () -> Unit) {
    val env = LocalAevum.current
    val owned = env.wallpaper.bitmap.collectAsStateWithLifecycle().value != null
    // The catalog keeps each collection together, so its first picture is the first one listed.
    val collections = remember(env.curated) { env.curated.all.distinctBy { it.collection } }
    val onPage by remember(cards, pager) {
        derivedStateOf { (cards.list.getOrNull(pager.currentPage) as? StudioCard.Curated)?.picture?.collection }
    }
    LazyRow(
        Modifier.fillMaxWidth().bleed(StudioSide),
        contentPadding = PaddingValues(horizontal = StudioSide, vertical = RingRoom),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(collections, key = { it.collection }) { first ->
            CollectionTile(first, ringed = first.collection == onPage) {
                // Asked for, not scrolled to: the carousel may not be laid out while this page
                // covers it, and a scroll would wait for it to be. The request is taken up when it
                // comes back, already on the picture, so it does not show the old one first.
                pager.requestScrollToPage(cards.firstOf(first.collection))
                studio.showWallpapers()
            }
        }
    }
    EndRow("Your photos") {
        StudioPill("Choose", onClick = onPickPhoto)
    }
    EndRow("System wallpaper") {
        if (owned) {
            // Letting the wallpaper go deletes this app's copy of it, and in Vitrum flattens every
            // pane of glass, so it takes a second tap within a few seconds.
            var confirming by remember { mutableStateOf(false) }
            val a11y = LocalAccessibilityManager.current
            LaunchedEffect(confirming) {
                if (confirming) {
                    // Someone slower to act, or reaching the button by switch, gets the time they
                    // asked for.
                    delay(a11y?.calculateRecommendedTimeoutMillis(4000L, containsIcons = false, containsText = true, containsControls = true) ?: 4000L)
                    confirming = false
                }
            }
            // Said aloud when it turns into the confirm, or a screen reader would not learn that a
            // second tap is wanted.
            StudioPill(if (confirming) wallpaperReleaseConfirm() else "Use", Modifier.semantics { liveRegion = LiveRegionMode.Polite }, chosen = confirming) {
                // Asked while a picture is being handed to the system, the screen would show that
                // picture anyway, with this app no longer owning it.
                if (env.applier.state is ApplyState.Setting) return@StudioPill
                if (confirming) {
                    // A picture still downloading was chosen before this; left running, it would
                    // land on the screen after the user asked for the system's.
                    env.applier.cancelDownload()
                    env.wallpaper.release()
                }
                confirming = !confirming
            }
        } else {
            // Written where a button's word would be, so it lines up with "Choose" above.
            StudioText("In use", 15.sp, 20.sp, skin.onSurface.copy(alpha = 0.72f), Modifier.padding(horizontal = 16.dp))
        }
    }
}

/** [first] is the collection's first picture: its picture is the tile's, its collection the name. */
@Composable
private fun CollectionTile(first: CuratedWallpaper, ringed: Boolean, onClick: () -> Unit) {
    val current = skin
    val density = LocalDensity.current
    val ring = remember(density) { Stroke(with(density) { 2.dp.toPx() }) }
    Box(
        Modifier
            .size(CollectionSize)
            .drawBehind {
                if (!ringed) return@drawBehind
                val out = 3.dp.toPx() + ring.width / 2f
                drawRoundRect(
                    current.onSurface,
                    topLeft = Offset(-out, -out),
                    size = Size(size.width + 2f * out, size.height + 2f * out),
                    cornerRadius = CornerRadius(20.dp.toPx() + out),
                    style = ring,
                )
            }
            .clip(CollectionShape)
            .background(current.field)
            .clickable(interactionSource = null, indication = ripple(color = Color.White), role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = first.collection
                selected = ringed
            },
        contentAlignment = Alignment.BottomStart,
    ) {
        AsyncImage(
            model = first.thumbnail,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxSize(),
        )
        // The name is on the picture, whatever the theme, so it is white on a darkened foot.
        Box(Modifier.fillMaxWidth().height(56.dp).background(NameShade))
        Text(
            first.collection,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            color = Color.White,
            fontSize = 13.sp,
            lineHeight = 16.sp,
            letterSpacing = 0.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private val NameShade = Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.62f)))

/**
 * Lets a row run out under the page's side margins to the sheet's edges, so a row that scrolls
 * sideways is not cut off short of them. What is in it keeps the margin as its own padding.
 */
private fun Modifier.bleed(side: Dp): Modifier = layout { measurable, constraints ->
    val extra = (side * 2).roundToPx()
    val placeable = measurable.measure(constraints.offset(horizontal = extra))
    layout(placeable.width - extra, placeable.height) { placeable.place(-extra / 2, 0) }
}

/** A setting whose name takes what room its control leaves: the name at the start, the control at the end. */
@Composable
private fun EndRow(label: String, content: @Composable RowScope.() -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
        StudioText(label, 16.sp, 20.sp, skin.onSurface, Modifier.weight(1f))
        Spacer(Modifier.width(12.dp))
        content()
    }
}

// ---------------------------------------------------------------------------------------------
// Layout
// ---------------------------------------------------------------------------------------------

/** The grid, the icons' size and shape, and what is to the left of the first page. */
@Composable
private fun LayoutTab(studio: StudioState) {
    val env = LocalAevum.current
    val prefs = env.prefs
    val layout by env.home.layout.collectAsStateWithLifecycle()
    StudioRow("Grid") {
        StudioStepper("Columns", layout.columns, GRID_COLUMN_RANGE, Modifier.weight(1f)) { c ->
            studio.stepGrid(env.home, c, layout.rows)
        }
        StudioStepper("Rows", layout.rows, GRID_ROW_RANGE, Modifier.weight(1f)) { r ->
            studio.stepGrid(env.home, layout.columns, r)
        }
    }
    StudioRow("Icon size") {
        // Whole steps of 4 dp, eight sizes in all: every icon is drawn again at each size, so few
        // sizes exist, and it is saved only once the thumb is let go.
        StudioSlider(
            value = prefs.iconSize,
            range = ICON_SIZE_RANGE,
            steps = ((ICON_SIZE_RANGE.endInclusive - ICON_SIZE_RANGE.start) / ICON_STEP).roundToInt() - 1,
            valueText = prefs.iconSize.roundToInt().toString(),
            description = "Icon size",
            onChange = { prefs.iconSize = quantized(it, ICON_STEP) },
            onFinished = prefs::saveIconSize,
        )
    }
    StudioRow("Icon shape") {
        StudioShapes(prefs.iconShape) { prefs.iconShape = it }
    }
    StudioRow("Left page") {
        StudioSegments(
            LeftPage.entries.map { it.label },
            prefs.leftPage.ordinal,
            { prefs.leftPage = LeftPage.entries[it] },
            Modifier.weight(1f),
        )
    }
}

private const val ICON_STEP = 4f

// ---------------------------------------------------------------------------------------------
// More
// ---------------------------------------------------------------------------------------------

private val MoreLabel = 88.dp

/**
 * How the app drawer is ordered, what search may look through, and the setup: copying the other
 * app's, and being the home app. [sibling] is the other app, when it has a setup to copy.
 */
@Composable
private fun MoreTab(sibling: SetupSource?, onCopySetup: (SetupSource) -> Unit, onRequestHomeRole: () -> Unit) {
    val env = LocalAevum.current
    val prefs = env.prefs
    val context = LocalContext.current
    val roles = remember(context) { context.getSystemService(RoleManager::class.java) }
    // Read again on return, since the system's own page is where it changes.
    var isHome by remember { mutableStateOf(roles?.isRoleHeld(RoleManager.ROLE_HOME) == true) }
    OnResume { isHome = roles?.isRoleHeld(RoleManager.ROLE_HOME) == true }

    StudioRow("App drawer", MoreLabel) {
        StudioSegments(
            DrawerOrder.entries.map { it.label },
            prefs.drawerOrder.ordinal,
            { index ->
                val order = DrawerOrder.entries[index]
                // The folders are filled in from the apps' own categories the first time.
                if (order == DrawerOrder.Categories) env.categories.seedOnce(env.repo.apps.value)
                prefs.drawerOrder = order
            },
            Modifier.weight(1f),
        )
    }
    SearchRow()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        sibling?.let { source ->
            StudioPill("Copy from ${source.label}", Modifier.weight(1f)) { onCopySetup(source) }
        }
        // Still a button when it already is the home app: it opens the system's choice of one.
        StudioPill(
            if (isHome) "Default home app" else "Set as home app",
            Modifier.weight(1f),
            quiet = isHome,
            onClick = onRequestHomeRole,
        )
    }
}

/**
 * What search may look through, one chip each, lit while it may. The chips run on to a second
 * line, so this row is taller than the rest; its name stays level with the first line.
 */
@Composable
private fun SearchRow() {
    val wider = LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
        Box(Modifier.width(MoreLabel * wider).height(48.dp), contentAlignment = Alignment.CenterStart) {
            StudioText("Search", 16.sp, 20.sp, skin.onSurface)
        }
        Spacer(Modifier.width(12.dp))
        // Six above and below a 36 dp chip put the first line where a row's control would be.
        Box(Modifier.weight(1f).padding(vertical = 6.dp)) {
            SearchSourcesSetting { label, selected, onClick -> StudioChip(label, selected, onClick) }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// The design page's share
// ---------------------------------------------------------------------------------------------

/**
 * What every icon becomes, in both apps: on the page of each app's own look, since a theme is
 * judged against the plates and colours around it there. [labelWidth] is that page's, so the row
 * lines up with the others on it.
 */
@Composable
internal fun IconThemeRow(labelWidth: Dp) {
    val prefs = LocalAevum.current.prefs
    StudioSegmentsRow(
        "Icon theme",
        labelWidth,
        IconTheme.entries.map { it.label },
        prefs.iconTheme.ordinal,
        { prefs.iconTheme = IconTheme.entries[it] },
    )
}
