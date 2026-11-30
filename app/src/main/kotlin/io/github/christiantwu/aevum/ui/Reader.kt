package io.github.christiantwu.aevum.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import coil3.compose.AsyncImage
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.ArticleBlock
import io.github.christiantwu.aevum.data.ArticleResult
import io.github.christiantwu.aevum.data.FeedItem
import io.github.christiantwu.aevum.data.Span
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlin.math.min

/** A story being read, and the card it opened from (in window coordinates). */
class ReaderRequest(
    val item: FeedItem,
    val source: String,
    val origin: Rect,
    val corner: Dp,
    val color: Color,
)

/**
 * While [active], the card draws itself into [layer] instead of onto the screen, so the reader
 * can grow out of a picture of it while the card's own spot stays empty.
 */
fun Modifier.readerSnapshot(active: () -> Boolean, layer: GraphicsLayer?): Modifier =
    if (layer == null) {
        this
    } else {
        drawWithContent {
            if (active()) layer.record { this@drawWithContent.drawContent() } else drawContent()
        }
    }

/** A rounded rectangle anywhere inside the layer it clips. */
private class RoundRectAt(private val rect: Rect, private val radius: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline =
        Outline.Rounded(RoundRect(rect, CornerRadius(radius)))
}

/**
 * A feed story, read in place. The card grows into a sheet that nearly fills the screen: its
 * picture fades out as the article fades in, and the card's colour turns into the page's.
 * Back (with the predictive gesture), the close button, a tap outside, or pulling down from the
 * top all shrink it back into its card.
 */
@Composable
fun ArticleReader(
    request: ReaderRequest,
    snapshot: GraphicsLayer,
    frosted: ImageBitmap?,
    closeSignal: Int,
    onOpenOriginal: (String) -> Unit,
    onClosed: () -> Unit,
) {
    val env = LocalAevum.current
    val current = skin
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val morph = remember(request) { Animatable(0f) }
    val back = remember(request) { Animatable(0f) }
    var pull by remember(request) { mutableFloatStateOf(0f) }
    var closing by remember(request) { mutableStateOf(false) }
    val result by produceState<ArticleResult?>(null, request) { value = env.feed.article(request.item) }
    val list = rememberLazyListState()

    LaunchedEffect(request) { morph.animateTo(1f, spring(dampingRatio = 0.84f, stiffness = 260f)) }

    fun close() {
        if (closing) return
        closing = true
        scope.launch {
            launch { animate(pull, 0f, animationSpec = spring(stiffness = 380f)) { v, _ -> pull = v } }
            launch { back.animateTo(0f, spring(stiffness = 380f)) }
            morph.animateTo(0f, spring(dampingRatio = 1f, stiffness = 330f))
            onClosed()
        }
    }

    val startSignal = remember(request) { closeSignal }
    LaunchedEffect(closeSignal) { if (closeSignal != startSignal) close() }

    PredictiveBackHandler(enabled = !closing) { events ->
        try {
            events.collect { back.snapTo(it.progress) }
            close()
        } catch (e: CancellationException) {
            scope.launch { back.animateTo(0f, spring(stiffness = 500f)) }
            throw e
        }
    }

    // Pulling down from the top of the article drags the sheet with it; far enough lets it go.
    val dismissAt = with(density) { 110.dp.toPx() }
    val pullConnection = remember(request) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                if (pull > 0f && available.y < 0f && source == NestedScrollSource.UserInput) {
                    val used = maxOf(available.y, -pull)
                    pull += used
                    return Offset(0f, used)
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (available.y > 0f && source == NestedScrollSource.UserInput && !closing) {
                    pull += available.y * 0.6f
                    return Offset(0f, available.y)
                }
                return Offset.Zero
            }

            override suspend fun onPreFling(available: Velocity): Velocity {
                if (pull <= 0f) return Velocity.Zero
                if (pull > dismissAt || available.y > 2400f) {
                    close()
                } else {
                    animate(pull, 0f, animationSpec = spring(dampingRatio = 0.8f, stiffness = 500f)) { v, _ -> pull = v }
                }
                return available
            }
        }
    }

    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val w = constraints.maxWidth.toFloat()
        val h = constraints.maxHeight.toFloat()
        val fullW = constraints.maxWidth
        val fullH = constraints.maxHeight
        val target = with(density) {
            val margin = 10.dp.toPx()
            val width = min(w - 2 * margin, 700.dp.toPx())
            val left = (w - width) / 2
            Rect(left, statusTop.toPx() + margin, left + width, h - navBottom.toPx() - margin)
        }
        val origin = request.origin.takeUnless { it.isEmpty } ?: target.deflate(target.width / 3)
        val fromCorner = with(density) { request.corner.toPx() }
        val toCorner = with(density) { 32.dp.toPx() }
        fun rect(): Rect = lerp(origin, target, morph.value).translate(0f, pull)
        fun shrink(): Float = 1f - 0.1f * back.value - 0.12f * (pull / h).coerceIn(0f, 1f)

        // The dim behind; a tap on it closes.
        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    alpha = morph.value.coerceIn(0f, 1f) * (1f - 0.4f * back.value) * (1f - (pull / (dismissAt * 3f)).coerceIn(0f, 0.6f))
                }
                .background(Color.Black.copy(alpha = READER_SCRIM_ALPHA))
                .pointerInput(request) { detectTapGestures { close() } },
        )

        Box(
            Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val r = rect()
                    val p = morph.value
                    val s = shrink()
                    transformOrigin = TransformOrigin(r.center.x / size.width, r.center.y / size.height)
                    scaleX = s
                    scaleY = s
                    shape = RoundRectAt(r, lerp(fromCorner, toCorner, p.coerceIn(0f, 1f)) + 16.dp.toPx() * back.value)
                    clip = true
                    shadowElevation = 24.dp.toPx() * p.coerceIn(0f, 1f)
                }
                .readerSheetFill(frosted, request.color, current.sheet) { morph.value },
        ) {
            ReaderSheetBackdrop(frosted) { morph.value }

            // The article, laid out once at its full size and carried along with the sheet.
            Box(
                Modifier
                    .layout { measurable, _ ->
                        val placeable = measurable.measure(Constraints.fixed(target.width.toInt(), target.height.toInt()))
                        layout(fullW, fullH) { placeable.place(target.left.toInt(), target.top.toInt()) }
                    }
                    .graphicsLayer {
                        val r = rect()
                        val s = r.width / target.width
                        transformOrigin = TransformOrigin(0f, 0f)
                        scaleX = s
                        scaleY = s
                        translationX = r.left - target.left
                        translationY = r.top - target.top
                        alpha = ((morph.value - 0.18f) / 0.5f).coerceIn(0f, 1f)
                    },
            ) {
                ReaderPage(request, result, list, pullConnection, onOpenOriginal = { onOpenOriginal(request.item.link) }, onClose = ::close)
            }

            // The card itself, fading out as it grows.
            Box(
                Modifier
                    .fillMaxSize()
                    .graphicsLayer { alpha = (1f - morph.value / 0.4f).coerceIn(0f, 1f) }
                    .drawBehind {
                        val r = rect()
                        val s = r.width / origin.width
                        translate(r.left, r.top) { scale(s, s, pivot = Offset.Zero) { drawLayer(snapshot) } }
                    },
            )
        }
    }
}

@Composable
private fun ReaderPage(
    request: ReaderRequest,
    result: ArticleResult?,
    list: androidx.compose.foundation.lazy.LazyListState,
    connection: NestedScrollConnection,
    onOpenOriginal: () -> Unit,
    onClose: () -> Unit,
) {
    val current = skin
    val item = request.item
    val article = (result as? ArticleResult.Ready)?.article ?: (result as? ArticleResult.Failed)?.fallback
    val hero = item.image ?: article?.image
    val blocks = article?.blocks.orEmpty().filterNot { it is ArticleBlock.Picture && it.url == hero }
    val label = readerLabelColor(current)

    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            Modifier.fillMaxSize().nestedScroll(connection),
            state = list,
            contentPadding = PaddingValues(bottom = 112.dp),
        ) {
            if (hero != null) {
                item(key = "hero") {
                    AsyncImage(
                        model = hero,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(1.75f).background(current.onSurface.copy(alpha = 0.06f)),
                    )
                }
            }
            item(key = "head") {
                Column(
                    Modifier.padding(start = 24.dp, end = 24.dp, top = if (hero != null) 22.dp else 72.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        "${request.source.uppercase()}  ·  ${ago(item.published)}",
                        color = label,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.sp,
                        maxLines = 1,
                    )
                    Text(item.title, color = current.onSurface, fontSize = 27.sp, lineHeight = 33.sp, fontWeight = FontWeight.Bold)
                }
            }
            when (result) {
                null -> item(key = "loading") {
                    Column(Modifier.padding(horizontal = 24.dp, vertical = 18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        WavyProgress(Modifier.fillMaxWidth())
                        Text("Loading the story…", color = current.onSurface.copy(alpha = 0.6f), fontSize = 14.sp)
                    }
                }
                is ArticleResult.Failed -> item(key = "why") {
                    Text(
                        if (result.fallback != null) "${result.reason} This is the preview from the feed; the whole story is on the original page." else result.reason,
                        color = current.onSurface.copy(alpha = 0.72f),
                        fontSize = 14.sp,
                        lineHeight = 20.sp,
                        modifier = Modifier
                            .padding(horizontal = 18.dp, vertical = 10.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(20.dp))
                            .background(current.field)
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    )
                }
                is ArticleResult.Ready -> Unit
            }
            items(blocks) { block -> Block(block, current.onSurface, readerLinkColor(current), current.field) }
        }

        // Close, at the top corner; over a picture it needs its own dark disc to show.
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(14.dp)
                .size(40.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.38f))
                .clickable(onClick = onClose),
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(14.dp)) {
                val stroke = 2.dp.toPx()
                drawLine(Color.White, Offset.Zero, Offset(size.width, size.height), stroke, StrokeCap.Round)
                drawLine(Color.White, Offset(size.width, 0f), Offset(0f, size.height), stroke, StrokeCap.Round)
            }
        }

        // The way out to the publisher's own page.
        val pill = RoundedCornerShape(50)
        Row(
            Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 22.dp)
                .readerPillPlate(pill, current)
                .clip(pill)
                .clickable(onClick = onOpenOriginal)
                .padding(start = 22.dp, end = 18.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val ink = current.onAccentBlock
            Text("Open original", color = ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(10.dp))
            Canvas(Modifier.size(12.dp)) {
                val stroke = 1.8.dp.toPx()
                drawLine(ink, Offset(0f, size.height), Offset(size.width, 0f), stroke, StrokeCap.Round)
                drawLine(ink, Offset(size.width * 0.3f, 0f), Offset(size.width, 0f), stroke, StrokeCap.Round)
                drawLine(ink, Offset(size.width, 0f), Offset(size.width, size.height * 0.7f), stroke, StrokeCap.Round)
            }
        }
    }
}

@Composable
private fun Block(block: ArticleBlock, ink: Color, link: Color, field: Color) {
    val body = ink.copy(alpha = 0.88f)
    when (block) {
        is ArticleBlock.Paragraph -> Text(
            remember(block, link) { annotated(block.spans, link) },
            color = body,
            fontSize = 17.sp,
            lineHeight = 27.sp,
            modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
        )
        is ArticleBlock.Heading -> Text(
            block.text,
            color = ink,
            fontSize = if (block.level <= 2) 22.sp else 19.sp,
            lineHeight = if (block.level <= 2) 28.sp else 25.sp,
            fontWeight = if (block.level <= 2) FontWeight.Bold else FontWeight.SemiBold,
            modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 20.dp, bottom = 4.dp),
        )
        is ArticleBlock.Quote -> Row(Modifier.padding(horizontal = 24.dp, vertical = 10.dp).height(IntrinsicSize.Min)) {
            Box(Modifier.width(3.dp).fillMaxHeight().clip(RoundedCornerShape(2.dp)).background(link))
            Spacer(Modifier.width(16.dp))
            Text(remember(block, link) { annotated(block.spans, link) }, color = body, fontSize = 18.sp, lineHeight = 28.sp, fontStyle = FontStyle.Italic)
        }
        is ArticleBlock.Bullet -> Row(Modifier.padding(start = 24.dp + 20.dp * block.depth, end = 24.dp, top = 4.dp, bottom = 4.dp)) {
            Text(block.marker, color = link, fontSize = 17.sp, lineHeight = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
            Text(remember(block, link) { annotated(block.spans, link) }, color = body, fontSize = 17.sp, lineHeight = 26.sp)
        }
        is ArticleBlock.Picture -> {
            var failed by remember(block.url) { mutableStateOf(false) }
            if (!failed) {
                Column(Modifier.padding(vertical = 10.dp)) {
                    // With its size known, its space is kept before it loads, so the story never
                    // jumps (or re-lays out) under the reader as pictures arrive.
                    val ratio = block.ratio
                    AsyncImage(
                        model = block.url,
                        contentDescription = block.caption,
                        contentScale = if (ratio != null) ContentScale.Crop else ContentScale.FillWidth,
                        onError = { failed = true },
                        modifier = Modifier
                            .padding(horizontal = 16.dp)
                            .fillMaxWidth()
                            .then(if (ratio != null) Modifier.aspectRatio(ratio) else Modifier)
                            .clip(RoundedCornerShape(20.dp))
                            .background(ink.copy(alpha = 0.06f)),
                    )
                    block.caption?.let {
                        Text(it, color = ink.copy(alpha = 0.6f), fontSize = 13.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 8.dp))
                    }
                }
            }
        }
        is ArticleBlock.Code -> Text(
            block.text,
            color = body,
            fontFamily = FontFamily.Monospace,
            fontSize = 13.sp,
            lineHeight = 19.sp,
            softWrap = false,
            modifier = Modifier
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(field)
                .horizontalScroll(rememberScrollState())
                .padding(16.dp),
        )
    }
}

private fun annotated(spans: List<Span>, link: Color): AnnotatedString = buildAnnotatedString {
    for (span in spans) {
        val style = SpanStyle(
            fontWeight = if (span.bold) FontWeight.Bold else null,
            fontStyle = if (span.italic) FontStyle.Italic else null,
            fontFamily = if (span.code) FontFamily.Monospace else null,
        )
        if (span.link != null) {
            withLink(LinkAnnotation.Url(span.link, TextLinkStyles(SpanStyle(color = link, textDecoration = TextDecoration.Underline)))) {
                withStyle(style) { append(span.text) }
            }
        } else {
            withStyle(style) { append(span.text) }
        }
    }
}
