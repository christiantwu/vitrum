package io.github.christiantwu.aevum.ui

import kotlin.math.max
import kotlin.math.min

// How far apart icons sit on a home page and in the dock, where the apps sit on a folder's face and
// when each part of a drop into one shows, and where the keyboard sits while search settles. Plain
// numbers, shared by the layout that draws and the editor that aims drops, so the two cannot
// disagree; no Compose or Android in here, so all of it is tested directly.

/**
 * The space to leave at each side of a home page so [columns] icons of size [icon] sit evenly
 * across [width]: as far from the page's edges as from each other. Columns that simply divide the
 * width leave twice as much between two icons as beside the outer ones, and the icons read as
 * drifting apart. Zero when the icons would not fit with any space between them.
 */
internal fun pageSideInset(width: Float, columns: Int, icon: Float): Float =
    ((width - columns * icon) / (columns + 1) / 2f).coerceAtLeast(0f)

/** A cell's width on a home page of [width]: the columns share what is left between the side insets. */
internal fun pageCellWidth(width: Float, columns: Int, icon: Float): Float =
    (width - 2f * pageSideInset(width, columns, icon)) / columns.coerceAtLeast(1)

/**
 * How far apart the dock's icons sit, centre to centre, in a dock [width] wide: as far as the
 * home page's columns ([cell]), so a dock holding as many icons as the grid has columns lines up
 * with them; closer when [slots] of them would not fit; never so close that they touch while
 * there is room.
 */
internal fun dockSlotWidth(width: Float, slots: Int, cell: Float, icon: Float): Float =
    min(width / slots.coerceAtLeast(1), max(cell, icon * 1.25f))

/** How large a mini icon is on a small folder's face, as a share of the face. */
internal const val FOLDER_MINI = 0.33f

/** The gap between two mini icons on that face, as a share of it. */
internal const val FOLDER_GAP = 0.07f

/**
 * How far to the right of the centre of a small folder's face, [icon] across, the centre of mini
 * [index] sits. Two to a row in reading order, so the first is the right-hand one when [rtl].
 */
internal fun folderSlotDx(index: Int, icon: Float, rtl: Boolean): Float =
    (index % 2 - 0.5f) * (FOLDER_MINI + FOLDER_GAP) * icon * (if (rtl) -1f else 1f)

/**
 * The same, downward. [count] is how many apps the folder holds: up to two share one row across
 * the middle, more make two rows. Only the first four have a place on the face.
 */
internal fun folderSlotDy(index: Int, count: Int, icon: Float): Float {
    val rows = (count.coerceIn(1, 4) + 1) / 2
    return (index / 2 - (rows - 1) / 2f) * (FOLDER_MINI + FOLDER_GAP) * icon
}

/** How far [x] has come from [from] to [to]: 0 until it starts, 1 once it is there. */
internal fun ramp(x: Float, from: Float, to: Float): Float = ((x - from) / (to - from)).coerceIn(0f, 1f)

// A drop into a folder, by its progress p from the finger lifting (0) to done (1). The folder's
// own mini icons come in underneath the icons flying to their places, and only once they are solid
// do the flying ones fade. Crossfaded, both would be half there at once and the plate would show
// through the pair of them.

/** The folder's own mini icon, under the one flying to its place. */
internal fun mergeMiniAlpha(p: Float): Float = ramp(p, 0.86f, 0.93f)

/**
 * An icon flying into the folder. When it [handsOver] to a mini icon it stays until that one is
 * solid; with no place on the face to land on, it fades on its way into the middle.
 */
internal fun mergeFlyerAlpha(p: Float, handsOver: Boolean): Float =
    if (handsOver) 1f - ramp(p, 0.93f, 1f) else 1f - ramp(p, 0.5f, 0.9f)

/** The name of the app a folder was made around: gone before the folder's own name starts to show. */
internal fun mergeOldLabelAlpha(p: Float): Float = 1f - ramp(p, 0f, 0.4f)

/** The new folder's name, in the same place. */
internal fun mergeNewLabelAlpha(p: Float): Float = ramp(p, 0.4f, 0.85f)

/**
 * How much of the keyboard is up while search settles after the finger lets go. It goes with the
 * reveal [progress] toward where search is [opening] or closing to, and never back: a bouncy
 * settle swings past rest and back a little, and a keyboard that followed it both ways would
 * arrive, dip and arrive again. [held] is what this returned the frame before, null on the first
 * frame after release.
 */
internal fun settlingKeyboard(held: Float?, progress: Float, opening: Boolean): Float {
    val now = progress.coerceIn(0f, 1f)
    return when {
        held == null -> now
        opening -> max(held, now)
        else -> min(held, now)
    }
}
