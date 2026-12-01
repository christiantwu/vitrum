package io.github.christiantwu.aevum.data

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Rect
import android.graphics.ImageDecoder
import android.net.Uri
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import android.hardware.display.DisplayManager
import android.os.Handler
import android.os.Looper
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.abs
import kotlin.math.roundToInt
import java.io.File
import kotlin.math.max
import android.os.Bundle

/**
 * The launcher-owned wallpaper. Android will not hand a launcher the system wallpaper's pixels
 * without "All files access", so Aevum sets the wallpaper itself and keeps its own copy. Glass
 * surfaces refract that copy; with no copy they fall back to plain blur and tint.
 *
 * The screen shows the system's wallpaper, not the copy, so the copy is only right while the
 * system still shows the picture Aevum set. When the wallpaper is changed anywhere else, the copy
 * is let go, so glass never refracts a picture that is no longer there.
 */
class WallpaperStore(private val context: Context) {
    private val file = File(context.filesDir, "wallpaper.jpg")
    private val prefs = context.getSharedPreferences("wallpaper", Context.MODE_PRIVATE)
    private val manager = WallpaperManager.getInstance(context)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    /** One picture at a time: saving a new one and re-cutting the old one must not interleave. */
    private val mutex = Mutex()

    // The largest screen seen (see shape()), and which way up the screen is now. Declared before
    // init, which starts work that reads them.
    @Volatile private var largestShort = prefs.getInt(KEY_SCREEN_SHORT, 0)
    @Volatile private var largestLong = prefs.getInt(KEY_SCREEN_LONG, 0)
    @Volatile private var portrait = true

    /** While Aevum is setting the wallpaper itself, the change it causes is not someone else's. */
    @Volatile private var setting = false
    /** Incremented on every release/set so an in-flight set or reshape never publishes stale state. */
    private val generation = AtomicInteger(0)

    private val _bitmap = MutableStateFlow<ImageBitmap?>(null)
    val bitmap: StateFlow<ImageBitmap?> = _bitmap

    /**
     * The wallpaper, heavily blurred, computed once. Large surfaces (the search backdrop, the app
     * drawer) cross-fade to this instead of blurring the screen live: a full-screen blur whose
     * radius changes every frame costs tens of milliseconds per frame even on a flagship.
     */
    private val _frosted = MutableStateFlow<ImageBitmap?>(null)
    val frosted: StateFlow<ImageBitmap?> = _frosted

    /**
     * Which of the curated pictures [bitmap] is, or null for anything else: the user's own photo,
     * one taken over from the other Aevum app, or none at all. It changes in the same moment as
     * the picture, so nothing can show one picture under the other's name.
     */
    private val _curatedId = MutableStateFlow(if (file.exists()) prefs.getString(KEY_CURATED, null) else null)
    val curatedId: StateFlow<String?> = _curatedId

    init {
        scope.launch {
            noteBuiltInScreens()
            mutex.withLock { if (file.exists()) BitmapFactory.decodeFile(file.path)?.let(::publish) }
            lockFollowsHomeOnce()
        }
        // Changed while Aevum is on screen (by an app that rotates wallpapers, say).
        runCatching {
            manager.addOnColorsChangedListener(
                { _, which -> if (which and WallpaperManager.FLAG_SYSTEM != 0) checkStillOurs() },
                Handler(Looper.getMainLooper()),
            )
        }
    }

    /**
     * Takes [sharp] over: it is cut to the wallpaper's shape (and let go if that is a new picture),
     * blurred, and both are moved to the GPU for good. Glass draws them in many places every
     * frame (the drawer, the dock, every folder); an ordinary bitmap of this size was being
     * uploaded to the GPU again and again, costing whole frames.
     */
    private fun publish(sharp: Bitmap) {
        val shaped = shape(sharp)
        if (shaped !== sharp) sharp.recycle()
        val frosted = frost(shaped)
        _frosted.value = frosted.onGpu().asImageBitmap()
        _bitmap.value = shaped.onGpu().asImageBitmap()
    }

    /** This bitmap as a GPU-only (hardware) one, letting the original go; itself if that fails. */
    private fun Bitmap.onGpu(): Bitmap {
        if (config == Bitmap.Config.HARDWARE) return this
        val gpu = runCatching { copy(Bitmap.Config.HARDWARE, false) }.getOrNull() ?: return this
        recycle()
        return gpu
    }

    // -----------------------------------------------------------------------------------------
    // The wallpaper's shape. Android crops a wallpaper once, centred, to the shape of the device's
    // largest screen, and shows every screen the middle of that crop at the screen's own height
    // (or width). On a foldable that is the inner screen's near-square: the cover screen shows a
    // narrow middle strip of it, so the picture does not jump on folding. Glass must look through
    // the same crop, or it shows the picture at another size than the screen around it. Android
    // will not tell an app the crop, so Aevum applies the same rule.
    // -----------------------------------------------------------------------------------------

    /** The window Aevum is shown in now; called whenever it changes (folding, turning). */
    fun noteScreen(width: Int, height: Int) {
        if (width <= 0 || height <= 0) return
        val nowPortrait = height >= width
        val turned = nowPortrait != portrait
        portrait = nowPortrait
        if ((noteLargest(width, height) || turned) && file.exists()) reshape()
    }

    /**
     * Every built-in screen, the switched-off inner one of a folded phone included, where Android
     * lists those (newer versions); otherwise the screens on now, and later whatever Aevum is shown
     * on ([noteScreen]), so a foldable learns its inner screen the first time it is opened.
     */
    private fun noteBuiltInScreens() {
        val manager = context.getSystemService(DisplayManager::class.java)
        val builtIn = runCatching { manager.getDisplays(DisplayManager.DISPLAY_CATEGORY_BUILT_IN_DISPLAYS).toList() }.getOrDefault(emptyList())
        val displays = builtIn + runCatching { manager.displays.toList() }.getOrDefault(emptyList())
        displays.forEach { d -> d.mode?.let { noteLargest(it.physicalWidth, it.physicalHeight) } }
        Log.i(TAG, "built-in screens: ${builtIn.joinToString { "${it.mode?.physicalWidth}x${it.mode?.physicalHeight}" }}; wallpaper shape ${largestShort}x$largestLong")
    }

    /** True when [width] × [height] is the largest screen yet. */
    private fun noteLargest(width: Int, height: Int): Boolean {
        val short = minOf(width, height)
        val long = maxOf(width, height)
        if (short.toLong() * long <= largestShort.toLong() * largestLong) return false
        largestShort = short
        largestLong = long
        prefs.edit().putInt(KEY_SCREEN_SHORT, short).putInt(KEY_SCREEN_LONG, long).apply()
        return true
    }

    private fun reshape() {
        val gen = generation.get()
        scope.launch {
            mutex.withLock {
                if (gen == generation.get() && file.exists()) BitmapFactory.decodeFile(file.path)?.let(::publish)
            }
        }
    }

    /**
     * Width over height of the wallpaper's crop, the way up the screen is now ([portrait]), or
     * null before any screen is known.
     */
    fun cropAspect(portrait: Boolean = this.portrait): Float? {
        if (largestShort <= 0) return null
        return if (portrait) largestShort.toFloat() / largestLong else largestLong.toFloat() / largestShort
    }

    /** [src] cut to [cropAspect], centred; [src] itself when it already has that shape. */
    private fun shape(src: Bitmap): Bitmap {
        val aspect = cropAspect() ?: return src
        val own = src.width.toFloat() / src.height
        if (abs(own - aspect) < 0.004f) return src
        return if (own > aspect) {
            val w = (src.height * aspect).roundToInt().coerceIn(1, src.width)
            Bitmap.createBitmap(src, (src.width - w) / 2, 0, w, src.height)
        } else {
            val h = (src.width / aspect).roundToInt().coerceIn(1, src.height)
            Bitmap.createBitmap(src, 0, (src.height - h) / 2, src.width, h)
        }
    }

    /**
     * The part of a [width] by [height] picture the system is told to use: its middle, in the shape
     * of the largest screen held upright, as [shape] cuts Aevum's copy. Left to itself, Android
     * keeps all of a wide picture and, on a foldable, shows the cover screen a strip left of its
     * middle (it pans only within the inner screen's share, aligned left), while the glass showed
     * the middle. Told the crop, it shows the middle on every screen. Null to leave it to Android.
     */
    private fun centredCrop(width: Int, height: Int): Rect? {
        val aspect = cropAspect(portrait = true) ?: return null
        if (width <= 0 || height <= 0) return null
        val own = width.toFloat() / height
        if (abs(own - aspect) < 0.004f) return null
        return if (own > aspect) {
            val w = (height * aspect).roundToInt().coerceIn(1, width)
            Rect((width - w) / 2, 0, (width - w) / 2 + w, height)
        } else {
            val h = (width / aspect).roundToInt().coerceIn(1, height)
            Rect(0, (height - h) / 2, width, (height - h) / 2 + h)
        }
    }

    /** A photo the user picked: decoded first, so its stored rotation is applied. */
    suspend fun set(uri: Uri): Boolean = set(ImageDecoder.createSource(context.contentResolver, uri), original = null, curatedId = null)

    /**
     * A downloaded picture, already upright: the system is given the file itself (re-encoding a
     * large bitmap for it takes seconds), and only Aevum's smaller copy is decoded. [curatedId]
     * names it when it is one of the curated pictures.
     */
    suspend fun set(file: File, curatedId: String? = null): Boolean = set(ImageDecoder.createSource(file), original = file, curatedId)

    /**
     * The system gets the picture at up to [SYSTEM_DIMENSION] on its long side (or [original]
     * untouched), so it stays sharp on every screen; Aevum's own copy, which glass blurs anyway,
     * is kept at [MAX_DIMENSION].
     */
    private suspend fun set(source: ImageDecoder.Source, original: File?, curatedId: String?): Boolean = withContext(Dispatchers.IO) {
        val gen = generation.incrementAndGet()
        val limit = if (original != null) MAX_DIMENSION else SYSTEM_DIMENSION
        var originalWidth = 0
        var originalHeight = 0
        val decoded = runCatching {
            ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                originalWidth = info.size.width
                originalHeight = info.size.height
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                val scale = limit.toFloat() / max(info.size.width, info.size.height)
                if (scale < 1f) decoder.setTargetSize((info.size.width * scale).roundToInt(), (info.size.height * scale).roundToInt())
            }
        }.getOrNull() ?: return@withContext false
        setting = true
        try {
            val id = runCatching {
                // Home and lock screen alike: one wallpaper, not two.
                if (original != null) {
                    val hint = centredCrop(originalWidth, originalHeight)
                    original.inputStream().use { manager.setStream(it, hint, true, BOTH_SCREENS) }
                } else {
                    manager.setBitmap(decoded, centredCrop(decoded.width, decoded.height), true, BOTH_SCREENS)
                }
            }.getOrDefault(0)
            // A new picture: its colours are noted on the next check, once Android has them.
            if (gen == generation.get()) {
                val edit = prefs.edit().putInt(KEY_ID, id).remove(KEY_COLORS)
                if (curatedId != null) edit.putString(KEY_CURATED, curatedId) else edit.remove(KEY_CURATED)
                edit.apply()
            }
        } finally {
            setting = false
        }
        val scale = MAX_DIMENSION.toFloat() / max(decoded.width, decoded.height)
        val copy = if (scale >= 1f) decoded else {
            Bitmap.createScaledBitmap(decoded, (decoded.width * scale).roundToInt(), (decoded.height * scale).roundToInt(), true)
                .also { decoded.recycle() }
        }
        mutex.withLock {
            if (gen != generation.get()) {
                copy.recycle()
                return@withContext false
            }
            // Saved atomically and whole, so it can be cut again for another shape of screen.
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            runCatching {
                copy.compress(Bitmap.CompressFormat.JPEG, 95, stream)
                atomic.finishWrite(stream)
            }.onFailure {
                atomic.failWrite(stream)
                Log.w(TAG, "could not save wallpaper copy", it)
            }
            _curatedId.value = curatedId
            publish(copy)
        }
        true
    }

    /**
     * Whether the system still shows the picture Aevum set; if not, let the copy go. A copy made
     * before Aevum kept the wallpaper's id is taken to match whatever is showing now.
     */
    fun checkStillOurs() {
        if (setting || !file.exists()) return
        val now = runCatching { manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        if (now <= 0) return
        val ours = prefs.getInt(KEY_ID, 0)
        val colors = systemColors()
        when {
            ours <= 0 -> prefs.edit().putInt(KEY_ID, now).putString(KEY_COLORS, colors).apply()
            // Ours: note its colours once Android has worked them out, to know it again by them.
            ours == now -> if (colors != null && !prefs.contains(KEY_COLORS)) prefs.edit().putString(KEY_COLORS, colors).apply()
            // A new number for the same picture (Android renumbers a wallpaper when, say, the lock
            // screen starts or stops sharing it): still ours.
            colors != null && colors == prefs.getString(KEY_COLORS, null) -> {
                Log.i(TAG, "wallpaper renumbered $ours -> $now, same picture; keeping it")
                prefs.edit().putInt(KEY_ID, now).apply()
            }
            else -> {
                Log.i(TAG, "the system wallpaper was changed elsewhere ($ours -> $now); letting Aevum's copy go")
                release()
            }
        }
    }

    /** The system wallpaper's colours as Android extracted them, as text, or null if not known yet. */
    private fun systemColors(): String? = runCatching { manager.getWallpaperColors(WallpaperManager.FLAG_SYSTEM) }.getOrNull()
        ?.let { c -> listOf(c.primaryColor, c.secondaryColor, c.tertiaryColor).joinToString(",") { it?.toArgb()?.toString() ?: "-" } }

    /**
     * Aevum used to set the home screen only, which left the lock screen with a picture of its own.
     * Once, if the home screen's picture is Aevum's, take the lock screen's own picture away: with
     * none, Android shows the home screen's there too.
     */
    private fun lockFollowsHomeOnce() {
        if (prefs.getBoolean(KEY_LOCK_FOLLOWS, false)) return
        prefs.edit().putBoolean(KEY_LOCK_FOLLOWS, true).apply()
        if (!file.exists()) return
        runCatching {
            if (manager.getWallpaperId(WallpaperManager.FLAG_LOCK) <= 0) return
            val ours = prefs.getInt(KEY_ID, 0)
            // Only when the home screen's picture is Aevum's (or from before Aevum kept its id).
            if (ours > 0 && ours != manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)) return
            setting = true
            try {
                manager.clear(WallpaperManager.FLAG_LOCK)
                // Android renumbers the home wallpaper when the lock screen starts sharing it;
                // that is still Aevum's picture, not a change made somewhere else.
                val shared = manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM)
                if (shared > 0) prefs.edit().putInt(KEY_ID, shared).apply()
            } finally {
                setting = false
            }
        }.onFailure { Log.w(TAG, "could not let the lock screen follow the home screen", it) }
    }

    /**
     * Takes the picture the other Aevum app set (setup copy), when it is the one the system shows
     * now: its id or colours match. Both apps then own it, and whichever sets a new one later
     * becomes its only owner. Never sets the system wallpaper itself: that would lower the picture's
     * resolution and make the other app let its copy go. False if the picture is not the one showing.
     */
    suspend fun adopt(jpeg: ByteArray, info: Bundle): Boolean = withContext(Dispatchers.IO) {
        val now = runCatching { manager.getWallpaperId(WallpaperManager.FLAG_SYSTEM) }.getOrDefault(-1)
        if (now <= 0) return@withContext false
        val theirId = info.getInt(KEY_ID, 0)
        val theirColors = info.getString(KEY_COLORS)
        val colors = systemColors()
        if (!((theirId > 0 && theirId == now) || (theirColors != null && theirColors == colors))) return@withContext false
        val decoded = runCatching { BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size) }.getOrNull() ?: return@withContext false
        val gen = generation.incrementAndGet()
        noteLargest(info.getInt(KEY_SCREEN_SHORT, 0), info.getInt(KEY_SCREEN_LONG, 0))
        mutex.withLock {
            if (gen != generation.get()) {
                decoded.recycle()
                return@withContext false
            }
            // Their file as it is: already the whole picture at Aevum's size.
            val atomic = AtomicFile(file)
            val stream = atomic.startWrite()
            val saved = runCatching {
                stream.write(jpeg)
                atomic.finishWrite(stream)
            }.onFailure {
                atomic.failWrite(stream)
                Log.w(TAG, "could not save the adopted wallpaper", it)
            }.isSuccess
            if (!saved) {
                decoded.recycle()
                return@withContext false
            }
            // Which picture it is does not come across: to this app it is a picture of its own.
            prefs.edit().putInt(KEY_ID, now).putString(KEY_COLORS, theirColors ?: colors).putBoolean(KEY_LOCK_FOLLOWS, true)
                .remove(KEY_CURATED).apply()
            _curatedId.value = null
            publish(decoded)
        }
        true
    }

    /** Go back to whatever wallpaper the system shows; glass falls back to blur. */
    fun release() {
        val gen = generation.incrementAndGet()
        prefs.edit().remove(KEY_ID).remove(KEY_COLORS).remove(KEY_CURATED).apply()
        _curatedId.value = null
        _bitmap.value = null
        _frosted.value = null
        scope.launch {
            mutex.withLock {
                if (gen == generation.get()) {
                    file.delete()
                    _bitmap.value = null
                    _frosted.value = null
                }
            }
        }
    }

    /** Shrink to an eighth, box-blur three times (close to a Gaussian), and let the GPU scale it back up. */
    private fun frost(src: Bitmap): Bitmap = Frost.blur(src, halvings = 3, radius = FROST_RADIUS)

    internal companion object {
        /** What the other Aevum app needs to know about this one's wallpaper to take it ([adopt]). */
        fun describe(context: Context): Bundle {
            val prefs = context.getSharedPreferences("wallpaper", Context.MODE_PRIVATE)
            return Bundle().apply {
                putInt(KEY_ID, prefs.getInt(KEY_ID, 0))
                putString(KEY_COLORS, prefs.getString(KEY_COLORS, null))
                putInt(KEY_SCREEN_SHORT, prefs.getInt(KEY_SCREEN_SHORT, 0))
                putInt(KEY_SCREEN_LONG, prefs.getInt(KEY_SCREEN_LONG, 0))
            }
        }

        // Aevum's own copy: covers the inner display of a foldable at full resolution.
        const val MAX_DIMENSION = 2600

        // What the system is given: a landscape picture keeps more than a screen's height.
        const val SYSTEM_DIMENSION = 4096

        const val KEY_ID = "system_wallpaper_id"
        const val KEY_COLORS = "system_wallpaper_colors"
        const val KEY_SCREEN_SHORT = "largest_screen_short"
        const val KEY_SCREEN_LONG = "largest_screen_long"
        const val TAG = "AevumWallpaper"
        const val KEY_LOCK_FOLLOWS = "lock_follows_home"
        const val KEY_CURATED = "curated_id"
        const val BOTH_SCREENS = WallpaperManager.FLAG_SYSTEM or WallpaperManager.FLAG_LOCK

        // In eighth-scale pixels; three passes of this are roughly a 40px Gaussian at full size.
        const val FROST_RADIUS = 5
    }
}

/** Cheap, strong blur for pictures drawn large: shrink by halves, box-blur three times each way. */
object Frost {
    fun blur(src: Bitmap, halvings: Int, radius: Int): Bitmap {
        var small = src
        repeat(halvings) {
            val next = Bitmap.createScaledBitmap(small, max(1, small.width / 2), max(1, small.height / 2), true)
            if (small !== src) small.recycle()
            small = next
        }
        val w = small.width
        val h = small.height
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        small.getPixels(a, 0, w, 0, 0, w, h)
        if (small !== src) small.recycle()
        repeat(3) {
            boxBlur(a, b, w, h, radius, horizontal = true)
            boxBlur(b, a, w, h, radius, horizontal = false)
        }
        return Bitmap.createBitmap(a, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun boxBlur(src: IntArray, dst: IntArray, w: Int, h: Int, radius: Int, horizontal: Boolean) {
        val lines = if (horizontal) h else w
        val length = if (horizontal) w else h
        val window = radius * 2 + 1
        for (line in 0 until lines) {
            fun index(i: Int): Int {
                val c = i.coerceIn(0, length - 1)
                return if (horizontal) line * w + c else c * w + line
            }
            var r = 0
            var g = 0
            var bl = 0
            for (i in -radius..radius) {
                val px = src[index(i)]
                r += px shr 16 and 0xFF
                g += px shr 8 and 0xFF
                bl += px and 0xFF
            }
            for (i in 0 until length) {
                dst[index(i)] = (0xFF shl 24) or ((r / window) shl 16) or ((g / window) shl 8) or (bl / window)
                val leaving = src[index(i - radius)]
                val entering = src[index(i + radius + 1)]
                r += (entering shr 16 and 0xFF) - (leaving shr 16 and 0xFF)
                g += (entering shr 8 and 0xFF) - (leaving shr 8 and 0xFF)
                bl += (entering and 0xFF) - (leaving and 0xFF)
            }
        }
    }
}
