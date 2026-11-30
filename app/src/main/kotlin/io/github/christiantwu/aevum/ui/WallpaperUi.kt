package io.github.christiantwu.aevum.ui

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import coil3.compose.AsyncImage
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.CuratedWallpaper
import io.github.christiantwu.aevum.data.WallpaperDownload
import kotlinx.coroutines.launch
import androidx.compose.ui.res.stringResource
import io.github.christiantwu.aevum.R

/**
 * The wallpaper gallery: the curated pictures in their collections, and the user's own photos.
 * The same sheet as the widget picker, in each app's own design; a picture opens full screen,
 * cropped exactly as the home screen will show it, and is downloaded while it is looked at.
 */
@Composable
fun BoxScope.WallpaperGallery(
    visible: Boolean,
    frosted: ImageBitmap?,
    onPickPhoto: () -> Unit,
    /** Whether a picture is shown full screen: the status bar's icons follow it. */
    onPreview: (Boolean) -> Unit,
    onDismiss: () -> Unit,
) {
    val env = LocalAevum.current
    val shown by animateFloatAsState(if (visible) 1f else 0f, spring(dampingRatio = 0.9f, stiffness = 340f), label = "wallpapers")
    val composed by remember { derivedStateOf { shown > 0.001f } }
    var previewing by remember { mutableStateOf<CuratedWallpaper?>(null) }
    LaunchedEffect(visible) { if (!visible) previewing = null }
    val previewOpen = previewing != null
    LaunchedEffect(previewOpen) { onPreview(previewOpen) }
    if (!composed && !visible) return

    val collections = remember { env.curated.all.groupBy { it.collection }.toList() }
    val window = LocalWindowInfo.current.containerSize
    // Tiles are cut to the screen's own shape (within reason), so each shows what you would get.
    val tileAspect = if (window.height > 0) (window.width.toFloat() / window.height).coerceIn(0.5f, 0.8f) else 0.6f
    val top = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    BackHandler(enabled = previewing != null) { previewing = null }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = shown.coerceIn(0f, 1f)
                val s = 0.96f + 0.04f * shown
                scaleX = s
                scaleY = s
            }
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onDismiss),
    ) {
        PickerSheetBackdrop(frosted, top)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = 104.dp),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 720.dp)
                .fillMaxSize()
                .pickerSheetList(frosted, top),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = pickerListTop(frosted, top), bottom = bottom + 24.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "title", span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Wallpapers", color = skin.onSurface, fontSize = 28.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Space, landscapes and paintings from Wikimedia Commons, free to use. A picture is downloaded only when you open it.",
                        color = skin.onSurface.copy(alpha = 0.65f),
                        fontSize = 13.sp,
                    )
                }
            }
            item(key = "photos", span = { GridItemSpan(maxLineSpan) }) {
                Row(Modifier.padding(vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PillButton("Choose from your photos", onClick = onPickPhoto)
                }
            }
            collections.forEach { (collection, pictures) ->
                item(key = "heading-$collection", span = { GridItemSpan(maxLineSpan) }, contentType = "heading") {
                    CollectionHeading(collection)
                }
                items(pictures, key = { it.id }, contentType = { "tile" }) { picture ->
                    AsyncImage(
                        model = picture.thumbnail,
                        contentDescription = picture.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(tileAspect)
                            .clip(RoundedCornerShape(18.dp))
                            .background(skin.onSurface.copy(alpha = 0.08f))
                            .clickable { previewing = picture },
                    )
                }
            }
        }
        previewing?.let { picture ->
            key(picture.id) {
                WallpaperPreview(picture, onClose = { previewing = null }, onSet = onDismiss)
            }
        }
    }
}

/**
 * One picture, full screen and cropped as the home screen will crop it. Its preview shows at once;
 * the full picture downloads meanwhile and replaces it. Credit and licence sit under it, and a tap
 * on them opens the picture's page on Commons.
 */
@Composable
private fun BoxScope.WallpaperPreview(picture: CuratedWallpaper, onClose: () -> Unit, onSet: () -> Unit) {
    val env = LocalAevum.current
    val appName = stringResource(R.string.app_name)
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.9f, stiffness = 420f)) }

    // GrapheneOS can switch an app's network off; then there is nothing to download until it is on.
    var networkAllowed by remember { mutableStateOf(env.feed.networkAllowed()) }
    LifecycleResumeEffect(Unit) {
        networkAllowed = env.feed.networkAllowed()
        onPauseOrDispose { }
    }
    val askForNetwork = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        networkAllowed = granted
        if (!granted) {
            // Where the system has no prompt for it, the switch lives in the app's settings page.
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    var attempt by remember { mutableIntStateOf(0) }
    val download by produceState<WallpaperDownload?>(null, picture, attempt, networkAllowed) {
        value = null
        if (networkAllowed) env.curated.download(picture).collect { value = it }
    }
    var fullLoaded by remember { mutableStateOf(false) }
    val sharp by animateFloatAsState(if (fullLoaded) 1f else 0f, tween(350), label = "sharp")
    var setting by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .graphicsLayer {
                alpha = appear.value
                val s = 1.04f - 0.04f * appear.value
                scaleX = s
                scaleY = s
            }
            .background(Color.Black)
            // Taps on the picture do nothing; the backdrop behind must not close the gallery.
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { },
    ) {
        // Framed as Android will frame it: cut to the wallpaper's shape (the largest screen's,
        // which on a foldable is wider than the cover screen), then centred on this screen.
        val window = LocalWindowInfo.current.containerSize
        val density = LocalDensity.current
        val aspect = env.wallpaper.cropAspect(window.height >= window.width)
            ?: (window.width.toFloat() / window.height.coerceAtLeast(1))
        val frame = with(density) {
            val w = window.width.toFloat()
            val h = window.height.toFloat()
            if (w / h < aspect) DpSize((h * aspect).toDp(), h.toDp()) else DpSize(w.toDp(), (w / aspect).toDp())
        }
        Box(Modifier.fillMaxSize().clipToBounds(), contentAlignment = Alignment.Center) {
            Box(Modifier.requiredSize(frame)) {
                AsyncImage(
                    model = picture.thumbnail,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                (download as? WallpaperDownload.Done)?.let { done ->
                    AsyncImage(
                        model = done.file,
                        contentDescription = picture.title,
                        contentScale = ContentScale.Crop,
                        onSuccess = { fullLoaded = true },
                        modifier = Modifier.fillMaxSize().graphicsLayer { alpha = sharp },
                    )
                }
            }
        }
        // Darkened at the top and bottom only, so the controls read over any picture.
        Box(
            Modifier
                .fillMaxWidth()
                .height(140.dp)
                .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.45f), Color.Transparent))),
        )
        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .height(300.dp)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.72f)))),
        )
        Box(
            Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(12.dp)
                .size(48.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.35f))
                .clickable(onClick = onClose)
                .semantics { contentDescription = "Close" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.size(16.dp)) {
                val w = 2.dp.toPx()
                drawLine(Color.White, Offset.Zero, Offset(size.width, size.height), w, StrokeCap.Round)
                drawLine(Color.White, Offset(size.width, 0f), Offset(0f, size.height), w, StrokeCap.Round)
            }
        }
        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Column(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .clickable {
                        runCatching {
                            context.startActivity(
                                Intent(Intent.ACTION_VIEW, Uri.parse(picture.source))
                                    .addCategory(Intent.CATEGORY_BROWSABLE)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                            )
                        }
                    },
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(picture.title, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    "${picture.credit} · ${picture.license}",
                    color = Color.White.copy(alpha = 0.8f),
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            val state = download
            when {
                !networkAllowed -> {
                    Text("$appName's network access is off, so the picture cannot be fetched.", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    PreviewButton("Allow network access") { askForNetwork.launch(Manifest.permission.INTERNET) }
                }
                state is WallpaperDownload.Failed -> {
                    Text(state.reason, color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                    PreviewButton("Try again") { attempt++ }
                }
                state is WallpaperDownload.Done -> PreviewButton(if (setting) "Setting…" else "Set wallpaper", enabled = !setting) {
                    setting = true
                    scope.launch {
                        val ok = env.wallpaper.set(state.file)
                        env.curated.discard(picture)
                        setting = false
                        if (ok) onSet()
                    }
                }
                else -> {
                    val fraction = (state as? WallpaperDownload.Progress)?.fraction ?: 0f
                    PreviewButton("Downloading ${(fraction * 100).toInt()}%", enabled = false, progress = fraction) { }
                }
            }
        }
    }
}

/** A white pill over the picture; while downloading, a darker band fills it from the left. */
@Composable
private fun PreviewButton(text: String, enabled: Boolean = true, progress: Float? = null, onClick: () -> Unit) {
    val ink = Color(0xFF15181D)
    Box(
        Modifier
            .fillMaxWidth()
            .height(54.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = if (enabled || progress != null) 0.95f else 0.7f))
            .then(
                if (progress != null && progress > 0f) {
                    val band = ink.copy(alpha = 0.16f)
                    Modifier.background(
                        Brush.horizontalGradient(0f to band, progress to band, progress to Color.Transparent, 1f to Color.Transparent),
                    )
                } else {
                    Modifier
                },
            )
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = ink.copy(alpha = if (enabled) 1f else 0.75f), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}
