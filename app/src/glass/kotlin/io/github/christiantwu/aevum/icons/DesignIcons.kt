package io.github.christiantwu.aevum.icons

import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader

// Vitrum's icons: a rim of light and a gloss, as if the icon were behind curved glass.

/** Draws over an icon already stamped through [mask], [margin] in from the bitmap's edge, [size] across. */
internal fun drawGlassRim(target: Canvas, mask: Path, margin: Float, size: Int) {
    target.save()
    target.clipPath(mask)
    // Gloss: light pooled in the upper part of the icon, as if from a curved glass front.
    val gloss = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, margin, 0f, margin + size * 0.58f, 0x47FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP)
    }
    target.drawRect(margin, margin, margin + size, margin + size * 0.62f, gloss)
    // A faint deepening along the bottom: the glass is thicker where it curves away.
    val depth = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(0f, margin + size * 0.7f, 0f, margin + size, 0x00000000, 0x24000000, Shader.TileMode.CLAMP)
    }
    target.drawRect(margin, margin + size * 0.7f, margin + size, margin + size, depth)
    // A faint darker band just inside the edge, where the glass bends light away; it keeps
    // the rim readable on a light icon.
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeWidth = size * 0.09f
        color = 0x18000000
    }
    target.drawPath(mask, edge)
    // The rim's light: brightest where it comes in (top-left), softer where it leaves
    // (bottom-right), nearly nothing along the sides in between.
    val light = LinearGradient(
        margin, margin, margin + size, margin + size,
        intArrayOf(0xFFFFFFFF.toInt(), 0xB3FFFFFF.toInt(), 0x1FFFFFFF, 0x1FFFFFFF, 0xCCFFFFFF.toInt()),
        floatArrayOf(0f, 0.2f, 0.42f, 0.68f, 1f),
        Shader.TileMode.CLAMP,
    )
    // Across the rim, from the edge inward: a band that fades from bright at the edge to
    // nothing. It is a blurred stroke centred on the edge, of which only the inner half
    // survives the clip, so it is strongest at the edge and dies away inside.
    val fadeWidth = size * 0.075f
    val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeWidth = fadeWidth
        shader = light
        maskFilter = BlurMaskFilter(fadeWidth * 0.55f, BlurMaskFilter.Blur.NORMAL)
    }
    target.drawPath(mask, glow)
    // And one pixel of full brightness right on the outer edge.
    val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.style = Paint.Style.STROKE
        strokeWidth = 2.2f
        shader = light
    }
    target.drawPath(mask, line)
    target.restore()
}
