package io.github.christiantwu.aevum.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PageSize
import androidx.compose.foundation.pager.PagerDefaults
import androidx.compose.foundation.pager.PagerSnapDistance
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.R
import io.github.christiantwu.aevum.data.ApplyState
import io.github.christiantwu.aevum.data.CuratedWallpaper
import io.github.christiantwu.aevum.data.WallpaperApplier
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs

// The first thing the studio's sheet shows: the wallpapers, and the way on to photos, widgets and
// Home settings.

private val CardSize = 150.dp
private val PictureShape = RoundedCornerShape(24.dp)
private val PillShape = RoundedCornerShape(18.dp)
private val CaptionShape = RoundedCornerShape(12.dp)

/** How small and how faint a card is drawn one page or more from the middle. */
private const val NEIGHBOUR_SCALE = 0.84f
private const val NEIGHBOUR_ALPHA = 0.78f

/** The caption's two lines, the only text on the wallpaper sheet not inside a bar of fixed height. */
private val TitleLine = 24.sp
private val SubLine = 18.sp

/** The wallpaper sheet's height above the bottom inset, with text at its standard size. */
private val PaneHeight = 314.dp

/**
 * How tall the wallpaper sheet stands above a [bottomPad] of inset. Larger text makes the caption
 * taller, and the sheet grows by just that, rather than pushing its buttons off its bottom edge.
 */
internal fun Density.wallpaperPaneHeight(bottomPad: Dp): Dp {
    val caption = TitleLine.toDp() + SubLine.toDp()
    return PaneHeight + (caption - (TitleLine.value + SubLine.value).dp).coerceAtLeast(0.dp) + bottomPad
}

/**
 * How long the carousel stays on a page before the preview shows its picture: long enough that a
 * fling does not decode every picture it passes, short enough not to be noticed after a swipe.
 */
private const val CANDIDATE_DELAY_MS = 60L

/**
 * The wallpaper sheet: the carousel of pictures with the name of the one in the middle and the
 * page dots under it, then its three buttons. A vertical drag anywhere on it pulls the sheet
 * down; sideways drags turn the carousel. [canScroll] is for a window too short for the sheet's
 * full height, where it scrolls instead; the pull is then the scroll's, and Back or a tap above
 * closes it.
 *
 * [cards] and [pager] belong to the studio, not to this sheet, which is let go while Home settings
 * is open: coming back, the carousel is where it was left.
 */
@Composable
internal fun StudioWallpaperPane(
    studio: StudioState,
    cards: StudioCards,
    pager: PagerState,
    bottomPad: Dp,
    onPickPhoto: () -> Unit,
    onOpenWidgets: () -> Unit,
    onAllowNetwork: () -> Unit,
    modifier: Modifier = Modifier,
    canScroll: Boolean = false,
) {
    Column(
        modifier
            .fillMaxWidth()
            .studioSheetDrag(studio)
            .then(if (canScroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
            .padding(top = 7.dp, bottom = bottomPad),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            StudioHandle()
            Spacer(Modifier.height(10.dp))
            // A new list comes with a new pager; the carousel is built again for the pair, so
            // nothing in it is left holding the old count.
            key(cards) { Carousel(cards, pager, onAllowNetwork) }
            Spacer(Modifier.height(6.dp))
            Column(
                Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(horizontal = StudioSide),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Caption(cards, pager)
                Spacer(Modifier.height(8.dp))
                Dots(cards.list.size, pager)
            }
            Spacer(Modifier.height(12.dp))
        }
        Column(Modifier.widthIn(max = 520.dp).padding(horizontal = StudioSide)) {
            StudioActionBar(
                listOf(
                    Triple("Photos", StudioGlyphs.Photos, onPickPhoto),
                    Triple("Widgets", StudioGlyphs.Widgets, onOpenWidgets),
                    Triple("Settings", StudioGlyphs.Settings, studio::openSettings),
                ),
            )
        }
    }
}

/**
 * Keeps the rest of the studio in step with the carousel's page, whether a swipe or Home settings
 * turned it: the preview shows the picture on it, a download of another picture is given up, and
 * a failure (which was about the page before) is forgotten. Called by the studio, which stays while
 * this sheet comes and goes, so returning from Home settings does not count as turning the page.
 */
@Composable
internal fun FollowCarousel(studio: StudioState, cards: StudioCards, pager: PagerState) {
    val env = LocalAevum.current
    LaunchedEffect(studio, cards, pager) {
        // The page the carousel opens on was not turned to. A download left running from the last
        // visit opens the carousel on its own card, and carries on until the user turns away
        // from it; a failure that arrives as the studio opens is kept for it to show.
        var opening = true
        snapshotFlow { pager.currentPage }.collectLatest { page ->
            val picture = (cards.list.getOrNull(page) as? StudioCard.Curated)?.picture
            if (!opening) {
                val now = env.applier.state
                if (now is ApplyState.Downloading && now.picture != picture) env.applier.cancelDownload()
                env.applier.clearFailure()
            }
            opening = false
            delay(CANDIDATE_DELAY_MS)
            // The wallpaper itself is already under the preview, so its own card shows nothing more.
            val image = if (picture == null || page == cards.current) null else env.curated.preview(picture)
            // Turned while the sheet was on its way down: the home screen is going back to its own
            // wallpaper, and a picture faded in now would land on it.
            if (studio.reveal.isOpen) studio.showCandidate(image)
        }
    }
}

/**
 * The cards, one page each, snapping to the middle. How far each card is from the middle is read
 * from the pager while drawing, so a swipe moves, scales and fades them without rebuilding any.
 * In right-to-left text the pager runs the other way by itself.
 */
@Composable
private fun Carousel(cards: StudioCards, pager: PagerState, onAllowNetwork: () -> Unit) {
    // Room above and below the cards for the ring around the middle one.
    BoxWithConstraints(Modifier.fillMaxWidth().height(CardSize + 12.dp)) {
        val side = ((maxWidth - CardSize) / 2).coerceAtLeast(0.dp)
        HorizontalPager(
            state = pager,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = side),
            pageSize = PageSize.Fixed(CardSize),
            pageSpacing = 4.dp,
            // The cards are narrow, so one page per fling would make fifty a chore; a hard fling
            // runs on a few.
            flingBehavior = PagerDefaults.flingBehavior(pager, pagerSnapDistance = PagerSnapDistance.atMost(8)),
            // The list gets a card shorter the moment a picture from it becomes the wallpaper (the
            // card for "your wallpaper" goes), and for a frame the pager still counts the old
            // list: a page past the end has no card, where asking for one took the launcher down.
            key = { cards.list.getOrNull(it)?.key ?: it },
            verticalAlignment = Alignment.CenterVertically,
        ) { page ->
            cards.list.getOrNull(page)?.let { card ->
                PictureCard(card, page, isCurrent = page == cards.current, pager, onAllowNetwork)
            }
        }
    }
}

private val StudioCard.key: String get() = if (this is StudioCard.Curated) picture.id else "current"

/** How many pages [page] is from the middle, up to one. For draw and layer blocks only. */
private fun PagerState.distance(page: Int): Float = abs(getOffsetDistanceInPages(page)).coerceIn(0f, 1f)

/**
 * One card. A tap on a card beside the middle brings it to the middle; a tap on the middle one
 * does what its button says. [isCurrent] is whether it is the wallpaper on the screen now.
 */
@Composable
private fun PictureCard(card: StudioCard, page: Int, isCurrent: Boolean, pager: PagerState, onAllowNetwork: () -> Unit) {
    val env = LocalAevum.current
    val current = skin
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val ring = remember(density) { Stroke(with(density) { 2.dp.toPx() }) }
    // Changes when the page under the middle does, not as the carousel moves.
    val centred by remember(pager, page) { derivedStateOf { pager.currentPage == page } }
    val picture = (card as? StudioCard.Curated)?.picture
    // The wallpaper already on the screen, in the middle, has nothing for a tap to do, and a
    // screen reader should not offer it as a button.
    val acts = !centred || (picture != null && applyLabel(env.applier.state, card, isCurrent) != null)
    val name = when {
        picture != null -> "${picture.title}, ${picture.collection}"
        card is StudioCard.Current && card.owned -> "Your wallpaper"
        else -> "System wallpaper"
    }
    Box(
        Modifier
            .size(CardSize)
            .graphicsLayer {
                val away = pager.distance(page)
                val shrink = lerp(1f, NEIGHBOUR_SCALE, away)
                scaleX = shrink
                scaleY = shrink
                alpha = lerp(1f, NEIGHBOUR_ALPHA, away)
            }
            // The ring sits 3 dp outside the card and fades as the card leaves the middle.
            .drawBehind {
                val strength = 1f - 1.5f * pager.distance(page)
                if (strength <= 0f) return@drawBehind
                val out = 3.dp.toPx() + ring.width / 2f
                drawRoundRect(
                    current.onSurface,
                    topLeft = Offset(-out, -out),
                    size = Size(size.width + 2f * out, size.height + 2f * out),
                    cornerRadius = CornerRadius(24.dp.toPx() + out),
                    style = ring,
                    alpha = strength,
                )
            }
            .clip(PictureShape)
            .background(current.field)
            .then(
                if (acts) {
                    Modifier.clickable(interactionSource = null, indication = ripple(color = current.onSurface), role = Role.Button) {
                        when {
                            pager.currentPage != page -> scope.launch { pager.animateScrollToPage(page) }
                            picture != null -> env.applier.choose(picture, onAllowNetwork)
                        }
                    }
                } else {
                    Modifier
                },
            )
            .semantics {
                contentDescription = if (isCurrent) "$name, current wallpaper" else name
                selected = isCurrent
            },
    ) {
        when {
            picture != null -> AsyncImage(
                model = picture.thumbnail,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
            card is StudioCard.Current && card.owned -> OwnWallpaper()
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Glyph(StudioGlyphs.Wallpaper, current.onSurface.copy(alpha = 0.72f), 32.dp)
            }
        }
        if (centred) Pill(card, isCurrent, page, pager, onAllowNetwork, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp))
    }
}

/** The wallpaper this app set from a photo: there is no file to show for it, only its copy. */
@Composable
private fun OwnWallpaper() {
    val bitmap by LocalAevum.current.wallpaper.bitmap.collectAsStateWithLifecycle()
    bitmap?.let { Image(it, contentDescription = null, modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
}

/**
 * Fetches and sets [picture], or, if it was turned down for want of the network, asks for that
 * instead. Choosing a picture already on its way, or anything while one is being set, does nothing.
 */
private fun WallpaperApplier.choose(picture: CuratedWallpaper, onAllowNetwork: () -> Unit) {
    val now = state
    if (now is ApplyState.NeedsNetwork && now.picture == picture) onAllowNetwork() else apply(picture)
}

/**
 * The button on the middle card, saying what a tap does or how far it has got; none on the
 * wallpaper already on the screen. It fades out as the card leaves the middle, and the next
 * card's fades in. While downloading, a darker band fills it from the start.
 */
@Composable
private fun Pill(card: StudioCard, isCurrent: Boolean, page: Int, pager: PagerState, onAllowNetwork: () -> Unit, modifier: Modifier) {
    val applier = LocalAevum.current.applier
    val state = applier.state
    val label = applyLabel(state, card, isCurrent) ?: return
    val picture = (card as? StudioCard.Curated)?.picture ?: return
    val current = skin
    val working = state is ApplyState.Setting || (state is ApplyState.Downloading && state.picture == picture)
    Box(
        modifier
            .graphicsLayer { alpha = (1f - 3f * pager.distance(page)).coerceIn(0f, 1f) }
            .height(36.dp)
            .clip(PillShape)
            .background(current.chosen)
            .drawBehind {
                val downloading = applier.state as? ApplyState.Downloading ?: return@drawBehind
                if (downloading.picture != picture) return@drawBehind
                val width = size.width * (downloading.fraction ?: return@drawBehind).coerceIn(0f, 1f)
                val left = if (layoutDirection == LayoutDirection.Rtl) size.width - width else 0f
                drawRect(Color.Black, Offset(left, 0f), Size(width, size.height), alpha = 0.18f)
            }
            .clickable(
                interactionSource = null,
                indication = ripple(color = current.onChosen),
                enabled = !working,
                role = Role.Button,
            ) { applier.choose(picture, onAllowNetwork) }
            .semantics {
                // A download, a failure and the setting are said aloud, but not every percent: the
                // band shows that.
                liveRegion = LiveRegionMode.Polite
                if (state is ApplyState.Downloading && state.picture == picture) {
                    contentDescription = "Downloading"
                    state.fraction?.let { progressBarRangeInfo = ProgressBarRangeInfo(it.coerceIn(0f, 1f), 0f..1f) }
                }
            }
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center,
    ) {
        StudioText(label, 14.sp, 20.sp, current.onChosen, weight = FontWeight.SemiBold, tabular = true)
    }
}

/** What the caption under the carousel says: [line] is cut short when it must, [tail] never is. */
private class CaptionText(val title: String, val line: String, val tail: String? = null, val link: String? = null)

/**
 * The name of the picture in the middle and, under it, its collection, who made it and its
 * licence. Most of the pictures may only be shown with their credit and licence, so the licence is
 * kept whole and a long credit is cut short instead. A tap opens the picture's page on Commons,
 * where both come from. While the user's own photo is being set, or did not take, that is said here
 * whatever the page.
 */
@Composable
private fun Caption(cards: StudioCards, pager: PagerState) {
    val env = LocalAevum.current
    val context = LocalContext.current
    val appName = stringResource(R.string.app_name)
    val state = env.applier.state
    val card = cards.list.getOrNull(pager.currentPage)
    val picture = (card as? StudioCard.Curated)?.picture
    val text = when {
        state is ApplyState.Setting && state.picture == null -> CaptionText("Your photo", "Setting…")
        state is ApplyState.Failed && state.picture == null -> CaptionText("Your photo", state.reason)
        picture != null -> {
            val failure = (state as? ApplyState.Failed)?.takeIf { it.picture == picture }?.reason
            if (failure != null) {
                CaptionText(picture.title, failure, link = picture.source)
            } else {
                CaptionText(picture.title, "${picture.collection} · ${picture.credit}", " · ${picture.license}", picture.source)
            }
        }
        card is StudioCard.Current && card.owned -> CaptionText("Your wallpaper", "Set in $appName")
        else -> CaptionText("System wallpaper", wallpaperMissingHint())
    }
    // What the user is waiting on, said aloud when it changes; the caption of each page turned to
    // is not.
    val news = (state is ApplyState.Failed && (state.picture == null || state.picture == picture)) ||
        (state is ApplyState.Setting && state.picture == null)
    val ink = skin.onSurface
    val faint = ink.copy(alpha = 0.72f)
    val link = text.link
    Column(
        Modifier
            .fillMaxWidth()
            .clip(CaptionShape)
            .then(
                if (link == null) {
                    Modifier
                } else {
                    Modifier.clickable(
                        interactionSource = null,
                        indication = ripple(color = ink),
                        role = Role.Button,
                        onClickLabel = "Open on Wikimedia Commons",
                    ) {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(link))
                                    .addCategory(Intent.CATEGORY_BROWSABLE)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    }
                },
            )
            .semantics { if (news) liveRegion = LiveRegionMode.Polite },
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        StudioText(text.title, 22.sp, TitleLine, ink, weight = FontWeight.SemiBold)
        // The credit and its licence are always Latin text and read left to right. In a
        // right-to-left layout the row would put the licence first, and the separator would
        // dangle at the left edge.
        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                StudioText(text.line, 13.sp, SubLine, faint, Modifier.weight(1f, fill = false), weight = FontWeight.Normal)
                text.tail?.let { StudioText(it, 13.sp, SubLine, faint, weight = FontWeight.Normal) }
            }
        }
    }
}

/** The page dots: the page and two either side at most, smaller and fainter the further away. */
@Composable
private fun Dots(count: Int, pager: PagerState) {
    val ink = skin.onSurface
    // The carousel itself tells a screen reader where it is.
    Row(
        Modifier.height(6.dp).clearAndSetSemantics { },
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        carouselDots(count, pager.currentPage).forEach { dot ->
            Box(Modifier.size(dot.width.dp, dot.height.dp).background(ink.copy(alpha = dot.alpha), CircleShape))
        }
    }
}
