/*
 * The generated-glyph maths. Ported from AOSP's MonochromeIconFactory
 * (frameworks/libs/systemui, iconloaderlib/src/com/android/launcher3/icons/MonochromeIconFactory.java):
 *
 * Copyright (C) 2024 The Android Open Source Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 * Changed from the original: percentile stretch instead of min/max, the stretch anchored at the
 * background, a vote on the polarity where the background is mid-range, parameters decided
 * once per app and reused at every size, a contrast curve on the alpha, and a usability check.
 */
package io.github.christiantwu.aevum.icons

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// Everything here works on plain arrays with no android.graphics, so it runs in plain JUnit.
// Pixels are straight (not premultiplied) ARGB ints. Adaptive artwork arrives drawn onto opaque
// black, as AOSP draws it; only a legacy icon read on its own carries real transparency.

/** Adaptive layers are 108dp for a 72dp viewport. */
internal const val LAYER_SCALE = 1.5f

/** The stretch runs between these percentiles of brightness, so one outline pixel cannot set it. AOSP: 0 and 1. */
internal const val PERCENTILE_LOW = 0.02f
internal const val PERCENTILE_HIGH = 0.98f

/**
 * How the side of the background that holds the glyph is chosen. AOSP's rule: the glyph is the
 * dark side when the edge, mapped into the range between the percentiles, is above
 * [FLIP_THRESHOLD]. That is a coin toss for a background in the middle of the range, with
 * artwork on both sides of it (a white glyph with a dark outline on orange). With
 * [POLARITY_BY_MASS], an edge between [AMBIGUOUS_FROM] and [AMBIGUOUS_TO] is decided by which
 * side holds more contrast against it (pixel count times distance), so the larger figure wins.
 */
internal const val POLARITY_BY_MASS = true
internal const val FLIP_THRESHOLD = 0.5f
internal const val AMBIGUOUS_FROM = 0.25f
internal const val AMBIGUOUS_TO = 0.75f

/**
 * In that vote, pixels this close to the edge brightness, as a fraction of the furthest
 * percentile from it, are background shading (a vignette, a gradient) and do not count.
 */
internal const val POLARITY_DEAD_ZONE = 0.25f

/**
 * The stretch starts at the edge brightness instead of the far percentile, so the background
 * is fully clear by construction and whatever lies on its other side is dropped. Without it a
 * background between a darker and a brighter part lands mid-range and can come out solid.
 */
internal const val ANCHOR_AT_EDGE = true

/** Rows at the top and at the bottom of the full layer read as "background", as a fraction of its height. AOSP: 1/8. */
internal const val EDGE_ROWS_FRACTION = 0.125f

/** A free-form legacy icon has no layer: the border ring of the composed square stands in, this wide. */
internal const val LEGACY_RING_FRACTION = 0.08f

/**
 * A legacy icon whose silhouette fills at least this much of its own bounding box carries its
 * own tile (a rounded square, a circle). The tile is its background: the launcher's plate
 * replaces it and the glyph is what is drawn on it.
 */
internal const val LEGACY_TILE_FILL = 0.6f

/** The tile's colour is read from a ring just inside its silhouette, this wide as a fraction of the box. */
internal const val LEGACY_TILE_RING = 0.08f

/** Visible icon size, in pixels, at which an app's parameters are decided once. */
internal const val ANALYSIS_SIZE = 96

/** A stretch range below this many brightness levels (of 255) is flat artwork: amplifying it gives noise. */
internal const val MIN_RANGE = 40

/** The glyph must cover between these fractions of the icon's shape, or it is a blank or a blob. */
internal const val MIN_COVERAGE = 0.03f
internal const val MAX_COVERAGE = 0.70f

/** The same check for an app's own monochrome layer, which can be shipped empty or as a full square. */
internal const val NATIVE_MIN_COVERAGE = 0.02f
internal const val NATIVE_MAX_COVERAGE = 0.85f

/** A monochrome layer's pixel is ink above this alpha (of 255): tonal layers are drawn at 30 to 50%. */
internal const val NATIVE_INK_ALPHA = 24

/**
 * Where the contrast curve pivots. With [ADAPTIVE_MIDPOINT] the pivot is the Otsu split between
 * the app's background and its figure, kept inside [MIDPOINT_MIN]..[MIDPOINT_MAX]; a fixed 0.5
 * drops the paler half of a multi-coloured logo on a white background.
 */
internal const val ADAPTIVE_MIDPOINT = true
internal const val CURVE_MIDPOINT = 0.5f
internal const val MIDPOINT_MIN = 0.22f
internal const val MIDPOINT_MAX = 0.78f

/** The pivot stays at least this far above the background's own alpha (which is 0 when anchored). */
internal const val PIVOT_ABOVE_BACKGROUND = 0.15f

/**
 * The fallback draws how far each pixel's colour is from the artwork's background colour, so
 * that background lands exactly on the plate and a fallback icon keeps the same plate as its
 * neighbours. False gives a plain dark-to-light duotone, whose plate depends on the artwork.
 */
internal const val FALLBACK_ANCHORED = true

/** The fallback's ramp spans at least this many levels, so flat artwork shows but pure noise stays faint. */
internal const val FALLBACK_MIN_SPAN = 24

/**
 * How steep the glyph's edge is: 0 is AOSP's linear ramp, [MAX_CURVE] is nearly a threshold. A
 * linear ramp leaves much of a generated glyph half opaque, which all but disappears on a pale
 * plate even when the plate and glyph colours themselves contrast well.
 */
internal const val CURVE = 0.7f
internal const val MAX_CURVE = 0.95f

/** Which pixels of an analysed image are background samples, and which the icon shows. */
internal class Regions(val edge: BooleanArray, val visible: BooleanArray)

/**
 * A full adaptive layer [side] across: the top and bottom rows are the edge, the centred two
 * thirds is the icon. [shape] narrows the icon to its mask, row by row over that visible square.
 */
internal fun layerRegions(side: Int, shape: BooleanArray? = null): Regions {
    val rows = (side * EDGE_ROWS_FRACTION).roundToInt().coerceAtLeast(1)
    val visible = (side / LAYER_SCALE).roundToInt()
    val inset = (side - visible) / 2
    return Regions(
        edge = BooleanArray(side * side) { it / side < rows || it / side >= side - rows },
        visible = BooleanArray(side * side) {
            val x = it % side - inset
            val y = it / side - inset
            x in 0 until visible && y in 0 until visible && (shape == null || shape[y * visible + x])
        },
    )
}

/** A legacy icon composed on the launcher's plate, [size] across: all of it is icon, its border ring is the edge. */
internal fun composedRegions(size: Int, shape: BooleanArray? = null): Regions {
    val ring = (size * LEGACY_RING_FRACTION).roundToInt().coerceAtLeast(1)
    return Regions(
        edge = BooleanArray(size * size) {
            val x = it % size
            val y = it / size
            x < ring || x >= size - ring || y < ring || y >= size - ring
        },
        visible = shape ?: BooleanArray(size * size) { true },
    )
}

/**
 * For a legacy icon drawn alone on transparency: the ring just inside its silhouette, when
 * that silhouette is a tile ([LEGACY_TILE_FILL]); null for a free-form logo.
 */
internal fun tileRing(argb: IntArray, w: Int, h: Int): BooleanArray? {
    var left = w
    var top = h
    var right = -1
    var bottom = -1
    var filled = 0
    for (i in argb.indices) if (solid(argb[i])) {
        filled++
        left = min(left, i % w)
        right = max(right, i % w)
        top = min(top, i / w)
        bottom = max(bottom, i / w)
    }
    if (filled == 0) return null
    val boxW = right - left + 1
    val boxH = bottom - top + 1
    if (filled < boxW * boxH * LEGACY_TILE_FILL) return null
    val reach = (max(boxW, boxH) * LEGACY_TILE_RING).roundToInt().coerceAtLeast(1)
    return BooleanArray(w * h) { i ->
        if (!solid(argb[i])) return@BooleanArray false
        val x = i % w
        val y = i / w
        for (ny in y - reach..y + reach) for (nx in x - reach..x + reach) {
            if (nx < 0 || ny < 0 || nx >= w || ny >= h || !solid(argb[ny * w + nx])) return@BooleanArray true
        }
        false
    }
}

/** Decided once per app; applying it to the same artwork at any size gives the same glyph. */
internal data class MaskParams(
    /** Brightness that becomes fully transparent (before any flip). */
    val low: Int,
    /** Brightness that becomes fully opaque (before any flip). */
    val high: Int,
    /** True when the glyph is the dark side of the background, so the mask is inverted. */
    val flip: Boolean,
    /** Average brightness of the edge, 0..255: the artwork's background. */
    val edge: Int,
    /** Where the edge sits between the two percentiles, 0 the darkest and 1 the brightest. */
    val edgeMapped: Float,
    /** Curve pivot, in stretched and flipped alpha. */
    val midpoint: Float,
    /** Fraction of the icon's shape on the glyph side of the pivot. */
    val coverage: Float,
    val usable: Boolean,
    /** Average colour of the edge, for the fallback. */
    val edgeColour: Int,
    /** Colour distances from [edgeColour] that the fallback draws clear and solid. */
    val distLow: Int,
    val distHigh: Int,
) {
    val range: Int get() = high - low
}

/** AOSP's alpha: the plain average of red, green and blue. */
internal fun brightness(argb: Int): Int = (((argb shr 16) and 0xFF) + ((argb shr 8) and 0xFF) + (argb and 0xFF)) / 3

/** A pixel that is there at all. Everything is, except around a legacy icon read on its own. */
private fun solid(argb: Int): Boolean = (argb ushr 24) > 127

/** How far apart two colours are, 0..255: the largest difference of any channel, so hue alone counts. */
private fun distance(a: Int, b: Int): Int = max(
    abs(((a shr 16) and 0xFF) - ((b shr 16) and 0xFF)),
    max(abs(((a shr 8) and 0xFF) - ((b shr 8) and 0xFF)), abs((a and 0xFF) - (b and 0xFF))),
)

/** Reads an app's artwork once and decides its stretch range, polarity, curve pivot and usability. */
internal fun analyse(argb: IntArray, w: Int, h: Int, regions: Regions): MaskParams {
    require(argb.size == w * h && regions.edge.size == argb.size && regions.visible.size == argb.size)
    val histogram = IntArray(256)
    var visible = 0
    var edgeCount = 0
    var edgeSum = 0L
    var red = 0L
    var green = 0L
    var blue = 0L
    for (i in argb.indices) {
        val pixel = argb[i]
        if (!solid(pixel)) continue
        if (regions.edge[i]) {
            edgeCount++
            edgeSum += brightness(pixel)
            red += (pixel shr 16) and 0xFF
            green += (pixel shr 8) and 0xFF
            blue += pixel and 0xFF
        }
        if (regions.visible[i]) {
            histogram[brightness(pixel)]++
            visible++
        }
    }
    if (visible == 0) {
        return MaskParams(0, 0, false, 0, 0f, CURVE_MIDPOINT, 0f, false, 0, 0, FALLBACK_MIN_SPAN)
    }
    val darkest = percentile(histogram, visible, PERCENTILE_LOW)
    val brightest = percentile(histogram, visible, PERCENTILE_HIGH)
    // With no edge to read, the darkest level stands in, as if the artwork sat on black.
    val edge = if (edgeCount > 0) edgeSum.toFloat() / edgeCount else darkest.toFloat()
    val edgeColour = if (edgeCount > 0) {
        (0xFF shl 24) or ((red / edgeCount).toInt() shl 16) or ((green / edgeCount).toInt() shl 8) or (blue / edgeCount).toInt()
    } else {
        (0xFF shl 24) or (darkest shl 16) or (darkest shl 8) or darkest
    }

    // The fallback's range: how far the visible colours are from the background colour.
    val distances = IntArray(256)
    for (i in argb.indices) if (regions.visible[i] && solid(argb[i])) distances[distance(argb[i], edgeColour)]++
    val distLow = percentile(distances, visible, PERCENTILE_LOW)
    val distHigh = max(percentile(distances, visible, PERCENTILE_HIGH), distLow + FALLBACK_MIN_SPAN)

    val spread = brightest - darkest
    val edgeMapped = if (spread > 0) (edge - darkest) / spread else 0f
    val flip = glyphIsDarkSide(histogram, edge, darkest, brightest, edgeMapped)
    var low = darkest
    var high = brightest
    if (ANCHOR_AT_EDGE) {
        if (flip) high = min(high, edge.roundToInt()) else low = max(low, edge.roundToInt())
    }
    val range = high - low
    if (range <= 0) {
        // Nothing to stretch on the glyph's side of the background.
        return MaskParams(low, high, flip, edge.roundToInt(), edgeMapped, CURVE_MIDPOINT, 0f, false, edgeColour, distLow, distHigh)
    }

    // The same histogram after the stretch and flip, to find the pivot and the coverage.
    val stretched = IntArray(256)
    for (b in 0..255) if (histogram[b] != 0) stretched[stretch(b, low, range, flip)] += histogram[b]
    val background = stretch(edge.roundToInt(), low, range, flip) / 255f
    val midpoint = if (ADAPTIVE_MIDPOINT) {
        max(otsu(stretched, visible) / 255f, background + PIVOT_ABOVE_BACKGROUND).coerceIn(MIDPOINT_MIN, MIDPOINT_MAX)
    } else {
        CURVE_MIDPOINT
    }
    var above = 0
    for (a in 0..255) if (a / 255f > midpoint) above += stretched[a]
    val coverage = above.toFloat() / visible
    return MaskParams(
        low, high, flip, edge.roundToInt(), edgeMapped, midpoint, coverage, maskUsable(range, coverage),
        edgeColour, distLow, distHigh,
    )
}

/** True when the figure is darker than the background, so the dark side becomes the glyph. */
private fun glyphIsDarkSide(histogram: IntArray, edge: Float, darkest: Int, brightest: Int, edgeMapped: Float): Boolean {
    if (POLARITY_BY_MASS && edgeMapped > AMBIGUOUS_FROM && edgeMapped < AMBIGUOUS_TO) {
        val dead = max(brightest - edge, edge - darkest) * POLARITY_DEAD_ZONE
        var brighter = 0.0
        var darker = 0.0
        for (b in 0..255) {
            val away = b - edge
            if (away > dead) brighter += histogram[b] * away.toDouble() else if (-away > dead) darker -= histogram[b] * away.toDouble()
        }
        if (brighter != darker) return darker > brighter
    }
    return edgeMapped > FLIP_THRESHOLD
}

/** False for a mask that would draw as a blank plate, a solid blob or amplified noise. */
internal fun maskUsable(range: Int, coverage: Float): Boolean =
    range >= MIN_RANGE && coverage >= MIN_COVERAGE && coverage <= MAX_COVERAGE

/** How much of a monochrome layer is drawn: the share of the icon's shape with ink, and its mean alpha (0..1) there. */
internal class Ink(val coverage: Float, val meanAlpha: Float)

internal fun ink(argb: IntArray, visible: BooleanArray): Ink {
    var count = 0
    var inked = 0
    var sum = 0L
    for (i in argb.indices) if (visible[i]) {
        val alpha = argb[i] ushr 24
        count++
        sum += alpha
        if (alpha > NATIVE_INK_ALPHA) inked++
    }
    return if (count == 0) Ink(0f, 0f) else Ink(inked.toFloat() / count, sum / 255f / count)
}

/** False for a monochrome layer that is empty or fills the icon. */
internal fun nativeUsable(coverage: Float): Boolean = coverage >= NATIVE_MIN_COVERAGE && coverage <= NATIVE_MAX_COVERAGE

/**
 * The glyph's alpha for every pixel of [argb], which may be any size: the parameters are the
 * app's. A pixel's own transparency cuts the glyph, so nothing is drawn around a legacy tile.
 */
internal fun applyMask(argb: IntArray, params: MaskParams, curve: Float): ByteArray {
    val table = alphaTable(params, curve)
    return ByteArray(argb.size) { cut(table[brightness(argb[it])], argb[it]) }
}

/**
 * The fallback's alpha: a straight ramp over how far each pixel's colour is from the
 * background colour, stretched to the artwork. It has no polarity, so a figure on either side
 * of the background shows, as does one that differs only in hue. A single flat colour is
 * still a blank plate.
 */
internal fun applyFallback(argb: IntArray, params: MaskParams): ByteArray {
    val span = (params.distHigh - params.distLow).coerceAtLeast(1)
    val table = ByteArray(256) { d -> (((d - params.distLow).toFloat() / span).coerceIn(0f, 1f) * 255f).roundToInt().toByte() }
    return ByteArray(argb.size) { cut(table[distance(argb[it], params.edgeColour)], argb[it]) }
}

private fun cut(alpha: Byte, argb: Int): Byte {
    val own = argb ushr 24
    return if (own == 255) alpha else (((alpha.toInt() and 0xFF) * own + 127) / 255).toByte()
}

/** Brightness to alpha, for one app and curve strength. */
internal fun alphaTable(params: MaskParams, curve: Float): ByteArray {
    val range = params.range
    return ByteArray(256) { b ->
        if (range <= 0) 0
        else (contrast(stretch(b, params.low, range, params.flip) / 255f, params.midpoint, curve) * 255f).roundToInt().toByte()
    }
}

/** AOSP's rescale, clamped because the percentiles and the anchor leave pixels outside the range. */
private fun stretch(b: Int, low: Int, range: Int, flip: Boolean): Int {
    val p = ((b - low) * 255f / range).roundToInt().coerceIn(0, 255)
    return if (flip) 255 - p else p
}

/**
 * A straight line through [midpoint], steeper as [strength] rises. At strength 0 it is the
 * identity, AOSP's linear ramp, wherever the pivot is; as the strength grows the pivot's own
 * alpha moves to one half, so at [MAX_CURVE] the line is nearly a threshold at the pivot.
 */
internal fun contrast(alpha: Float, midpoint: Float, strength: Float): Float {
    val s = strength.coerceIn(0f, MAX_CURVE)
    val slope = 1f / (1f - s)
    val pivot = midpoint + (0.5f - midpoint) * (s / MAX_CURVE)
    return ((alpha - midpoint) * slope + pivot).coerceIn(0f, 1f)
}

/** The lowest brightness with at least [fraction] of the pixels at or below it. */
private fun percentile(histogram: IntArray, total: Int, fraction: Float): Int {
    val target = (total * fraction).toInt().coerceAtLeast(1)
    var seen = 0
    for (b in 0..255) {
        seen += histogram[b]
        if (seen >= target) return b
    }
    return 255
}

/** Otsu's threshold: the level that best splits a histogram into two groups. */
private fun otsu(histogram: IntArray, total: Int): Int {
    var sumAll = 0.0
    for (i in 0..255) sumAll += i.toDouble() * histogram[i]
    var sumBelow = 0.0
    var below = 0
    var best = 0.0
    var first = 127
    var last = 127
    for (t in 0..255) {
        below += histogram[t]
        if (below == 0) continue
        val over = total - below
        if (over == 0) break
        sumBelow += t.toDouble() * histogram[t]
        val gap = sumBelow / below - (sumAll - sumBelow) / over
        val between = below.toDouble() * over * gap * gap
        // Two clean groups give the same score for every level between them: take the middle.
        if (between > best * 1.0000001) {
            best = between
            first = t
            last = t
        } else if (between >= best * 0.9999999) {
            last = t
        }
    }
    return (first + last) / 2
}

/**
 * A 4x5 colour matrix mapping brightness onto a ramp: black becomes [dark], white becomes
 * [light]. Alpha is left alone.
 */
internal fun duotoneMatrix(dark: Int, light: Int): FloatArray {
    val m = FloatArray(20)
    for (row in 0..2) {
        val shift = 16 - row * 8
        val from = (dark shr shift) and 0xFF
        val to = (light shr shift) and 0xFF
        val k = (to - from) / 255f
        m[row * 5] = k * 0.2126f
        m[row * 5 + 1] = k * 0.7152f
        m[row * 5 + 2] = k * 0.0722f
        m[row * 5 + 4] = from.toFloat()
    }
    m[18] = 1f
    return m
}

/** Perceived brightness of a colour, 0..255; used to order a pair into dark and light. */
internal fun luma(argb: Int): Float =
    0.2126f * ((argb shr 16) and 0xFF) + 0.7152f * ((argb shr 8) and 0xFF) + 0.0722f * (argb and 0xFF)
