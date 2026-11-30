package io.github.christiantwu.aevum.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.staggeredgrid.LazyStaggeredGridScope
import androidx.compose.foundation.lazy.staggeredgrid.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateMap
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.christiantwu.aevum.data.FeedItem

// The left page's stories in Vitrum: dark glass cards over the frosted wallpaper.

internal fun feedColumns(wide: Boolean): Int = if (wide) 2 else 1

@Composable
internal fun BoxScope.FeedRefreshSpinner(spinner: @Composable BoxScope.() -> Unit) {
    spinner()
}

@Composable
internal fun FeedRefreshWave(refreshing: Boolean) {
}

/** The header sits over the frosted wallpaper. */
internal fun feedHeaderStyle(plain: TextStyle): TextStyle = OnWallpaper

internal fun LazyStaggeredGridScope.feedStories(
    items: List<FeedItem>,
    titles: Map<Long, String>,
    wide: Boolean,
    seeds: SnapshotStateMap<String, Int>,
    reading: () -> String?,
    snapshot: GraphicsLayer?,
    onOpen: (ReaderRequest) -> Unit,
) {
    items(items, key = { it.key }) { item ->
        val source = titles[item.sourceId].orEmpty()
        val at = remember { IconPosition() }
        FeedCard(
            item,
            source,
            Modifier.animateItem().readerSnapshot({ reading() == item.key }, snapshot).onPlaced { at.coordinates = it },
        ) { onOpen(ReaderRequest(item, source, at.bounds(), 26.dp, Color.Transparent)) }
    }
}

@Composable
private fun FeedCard(item: FeedItem, source: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) 0.975f else 1f, spring(dampingRatio = 0.6f, stiffness = 600f), label = "press")
    var imageFailed by remember(item.image) { mutableStateOf(false) }
    val hasImage = item.image != null && !imageFailed

    Column(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(CardShape)
            .background(skin.card)
            .border(0.5.dp, Color.White.copy(alpha = 0.10f), CardShape)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        if (hasImage) {
            AsyncImage(
                model = item.image,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).background(skin.onSurface.copy(alpha = 0.06f)),
                onError = { imageFailed = true },
            )
        }
        Column(Modifier.padding(horizontal = 18.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    source.uppercase(),
                    color = skin.accent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.8.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Text("  ·  " + ago(item.published), color = skin.onSurface.copy(alpha = 0.55f), fontSize = 11.sp, maxLines = 1)
            }
            Text(
                item.title,
                color = skin.onSurface,
                fontSize = 18.sp,
                lineHeight = 23.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
            if (item.summary.isNotBlank()) {
                Text(
                    item.summary,
                    color = skin.onSurface.copy(alpha = 0.72f),
                    fontSize = 14.sp,
                    lineHeight = 19.sp,
                    maxLines = if (hasImage) 2 else 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}
