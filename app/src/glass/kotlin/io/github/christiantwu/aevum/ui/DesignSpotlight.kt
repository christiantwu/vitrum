package io.github.christiantwu.aevum.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Search's other sections (contacts, files, the calculator...) in Vitrum: rows sit straight on
// the glass, and pills and badges are white glass.

@Composable
internal fun SpotlightSectionHeader(title: String) {
    val current = skin
    Text(
        title,
        color = current.onSurface.copy(alpha = 0.62f),
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 4.dp),
    )
}

internal fun Modifier.spotlightChipFill(current: Skin): Modifier =
    background(Color.White.copy(alpha = 0.14f)).border(1.dp, Color.White.copy(alpha = 0.18f), CircleShape)

internal fun spotlightCalculatorFill(current: Skin): Color = Color.White.copy(alpha = 0.12f)

internal fun spotlightCalculatorCopyInk(current: Skin): Color = current.onSurface.copy(alpha = 0.85f)

internal fun spotlightRowFill(current: Skin): Color = Color.Transparent

internal fun spotlightBadgeFill(current: Skin, accent: Boolean): Color =
    if (accent) Color.White.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.14f)

internal fun spotlightBadgeInk(current: Skin, accent: Boolean): Color = current.onSurface
