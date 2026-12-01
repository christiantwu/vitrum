package io.github.christiantwu.aevum.ui

import io.github.christiantwu.aevum.data.ApplyState
import io.github.christiantwu.aevum.data.CuratedWallpaper
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The studio's arithmetic: how small the home screen is drawn above the sheet and where, which
// cards the wallpaper carousel holds, its page dots, and what the button on a card says. Plain
// numbers and values, shared by what draws and what lays out so the two cannot disagree; no
// Compose or Android in here, so all of it is tested directly.

/** The room kept above and below the small home screen, in dp. */
internal const val STUDIO_MARGIN = 16f

/** The room kept at each side of it, in dp. */
internal const val STUDIO_SIDE = 24f

/** The least height worth drawing the home screen small in, in dp. */
internal const val STUDIO_MIN_REGION = 160f

/**
 * How small the home screen is drawn so that all of it shows above the sheet: 1 is full size. The
 * window is [width] by [height]; the status bar takes [topInset] of it and the sheet covers the
 * bottom [sheetVisible]. The picture keeps [margin] clear above and below and [side] at each side.
 *
 * With less than [minRegion] left for it, a miniature would be too small to judge anything by, so
 * the home screen stays full size (1) and the sheet lies over it.
 */
internal fun studioScale(
    width: Float,
    height: Float,
    topInset: Float,
    sheetVisible: Float,
    margin: Float,
    side: Float,
    minRegion: Float,
): Float {
    val region = height - topInset - sheetVisible - 2f * margin
    return if (region < minRegion) 1f else min(region / height, (width - 2f * side) / width)
}

/** The middle of what is left between the status bar and the sheet, where the small home screen is centred. */
internal fun studioCenterY(height: Float, topInset: Float, sheetVisible: Float): Float =
    topInset + (height - topInset - sheetVisible) / 2f

/** One page dot under the carousel, in dp, and how solid it is. */
internal class DotSpec(val width: Float, val height: Float, val alpha: Float)

/**
 * The dots under a carousel of [count] pages showing page [current]: fifty dots would not fit and
 * would say nothing, so only the page, its neighbours and theirs get one, smaller and fainter the
 * further away. There are fewer at either end, which is how the ends show.
 */
internal fun carouselDots(count: Int, current: Int): List<DotSpec> {
    if (count <= 0) return emptyList()
    val here = current.coerceIn(0, count - 1)
    return (max(0, here - 2)..min(count - 1, here + 2)).map { page ->
        when (abs(page - here)) {
            0 -> DotSpec(18f, 6f, 1f)
            1 -> DotSpec(6f, 6f, 0.48f)
            else -> DotSpec(4f, 4f, 0.36f)
        }
    }
}

/** One card in the wallpaper carousel. */
internal sealed interface StudioCard {
    /** A picture from the catalog. */
    data class Curated(val picture: CuratedWallpaper) : StudioCard

    /**
     * The wallpaper on the screen now, when it is none of the catalog's: the user's own photo
     * ([owned]) or, with no copy to show, whatever the system has.
     */
    data class Current(val owned: Boolean) : StudioCard
}

/** The carousel's cards in order, and which of them ([current]) is the wallpaper on the screen now. */
internal class StudioCards(val list: List<StudioCard>, val current: Int)

/**
 * The carousel for the [curated] catalog, in its order. When this app set the wallpaper ([owned])
 * from the catalog picture [currentId], that card is the current one. Otherwise the wallpaper on
 * the screen has no card of its own, so it gets one in front of the rest: there is always a card
 * to come back to.
 */
internal fun studioCards(curated: List<CuratedWallpaper>, owned: Boolean, currentId: String?): StudioCards {
    val cards = curated.map(StudioCard::Curated)
    val at = if (owned && currentId != null) curated.indexOfFirst { it.id == currentId } else -1
    return if (at >= 0) StudioCards(cards, at) else StudioCards(listOf(StudioCard.Current(owned)) + cards, 0)
}

/** The first card of [collection]; the current card when the catalog has no such collection. */
internal fun StudioCards.firstOf(collection: String): Int =
    list.indexOfFirst { it is StudioCard.Curated && it.picture.collection == collection }.takeIf { it >= 0 } ?: current

/**
 * What the button on the centred [card] says while the wallpaper is in [state], or null for no
 * button. [isCurrent] is whether the card is the wallpaper on the screen now, which there is
 * nothing to do with. While a picture is being set nothing else can start, so no other card
 * offers to.
 */
internal fun applyLabel(state: ApplyState, card: StudioCard, isCurrent: Boolean): String? {
    val picture = (card as? StudioCard.Curated)?.picture ?: return null
    return when {
        state is ApplyState.Setting -> if (state.picture == picture) "Setting…" else null
        state is ApplyState.Downloading && state.picture == picture ->
            state.fraction?.let { "${(it.coerceIn(0f, 1f) * 100f).roundToInt()}%" } ?: "Downloading…"
        state is ApplyState.NeedsNetwork && state.picture == picture -> "Allow network"
        state is ApplyState.Failed && state.picture == picture -> "Try again"
        isCurrent -> null
        else -> "Set wallpaper"
    }
}

/**
 * [value] moved to the nearest whole [step]. A slider works its steps out through pixels, so one
 * can come back a hair off (0.15000001); this is what gets kept, so a setting only ever holds the
 * steps themselves.
 */
internal fun quantized(value: Float, step: Float): Float =
    if (step > 0f) (value / step).roundToInt() * step else value
