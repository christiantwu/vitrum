package io.github.christiantwu.aevum.ui

import kotlin.math.max
import kotlin.math.min

// How far apart icons sit on a home page and in the dock, and where the keyboard sits while search
// settles. Plain numbers, shared by the layout that draws and the editor that aims drops, so the
// two cannot disagree; no Compose or Android in here, so all of it is tested directly.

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
