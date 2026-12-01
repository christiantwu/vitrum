package io.github.christiantwu.aevum.data

import android.content.Context
import android.graphics.ImageDecoder
import android.util.Log
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import io.github.christiantwu.aevum.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/** One of the wallpapers Aevum offers, all from Wikimedia Commons, each under its own free licence. */
@Immutable
data class CuratedWallpaper(
    val id: String,
    val collection: String,
    val title: String,
    val credit: String,
    val license: String,
    val licenseUrl: String,
    /** The file's page on Commons: where the credit and licence come from. */
    val source: String,
    /** The full picture, fetched only when it is chosen. */
    val url: String,
    val width: Int,
    val height: Int,
) {
    /** A small square preview shipped inside Aevum, so the carousel shows every picture at once and offline. */
    val thumbnail: String get() = "file:///android_asset/wallpapers/$id.webp"
}

sealed interface WallpaperDownload {
    data class Progress(val fraction: Float) : WallpaperDownload
    data class Done(val file: File) : WallpaperDownload
    data class Failed(val reason: String) : WallpaperDownload
}

/**
 * The curated wallpapers. The list and the previews are part of the app; a full picture is
 * downloaded from Wikimedia only when someone chooses it, then handed to [WallpaperStore] and
 * deleted. See WALLPAPERS.md for every picture's credit and licence.
 */
class CuratedWallpapers(private val context: Context) {
    val all: List<CuratedWallpaper> by lazy {
        runCatching {
            val json = JSONObject(context.assets.open("wallpapers/catalog.json").bufferedReader().use { it.readText() })
            val array = json.getJSONArray("wallpapers")
            (0 until array.length()).map { i ->
                val w = array.getJSONObject(i)
                CuratedWallpaper(
                    id = w.getString("id"),
                    collection = w.getString("collection"),
                    title = w.getString("title"),
                    credit = w.getString("credit"),
                    license = w.getString("license"),
                    licenseUrl = w.optString("licenseUrl"),
                    source = w.getString("source"),
                    url = w.getString("url"),
                    width = w.getInt("width"),
                    height = w.getInt("height"),
                )
            }
        }.onFailure { Log.w(TAG, "could not read the wallpaper list", it) }.getOrDefault(emptyList())
    }

    private val folder = File(context.cacheDir, "wallpapers")
    private val userAgent = "${context.getString(R.string.app_name)} wallpapers (Android home app)"

    /**
     * The cache holds one picture, and a download clears out every other file as it starts: a
     * second download running beside the first would delete the first one's half-written file
     * under it. So they take turns, the next starting only once the last has stopped writing.
     */
    private val cache = Mutex()

    /**
     * [wallpaper]'s square preview, decoded off the main thread straight into GPU memory, ready
     * to be drawn as large as the home screen. Null if it cannot be read. Not kept: one is asked
     * for each time the carousel settles on a picture, and the last two at most are on screen.
     */
    suspend fun preview(wallpaper: CuratedWallpaper): ImageBitmap? = withContext(Dispatchers.IO) {
        // A device that will not hand out GPU memory for it gets an ordinary bitmap, uploaded once.
        val decoded = decodePreview(wallpaper, ImageDecoder.ALLOCATOR_HARDWARE) ?: decodePreview(wallpaper, ImageDecoder.ALLOCATOR_SOFTWARE)
        if (decoded == null) Log.w(TAG, "could not read the preview of ${wallpaper.id}")
        decoded?.asImageBitmap()
    }

    private fun decodePreview(wallpaper: CuratedWallpaper, allocator: Int) = runCatching {
        val source = ImageDecoder.createSource(context.assets, "wallpapers/${wallpaper.id}.webp")
        ImageDecoder.decodeBitmap(source) { decoder, _, _ -> decoder.allocator = allocator }
    }.getOrNull()

    /** Fetches [wallpaper] into the cache, reporting progress; a finished download is reused. */
    fun download(wallpaper: CuratedWallpaper): Flow<WallpaperDownload> = flow { cache.withLock { fetch(wallpaper) } }.flowOn(Dispatchers.IO)

    private suspend fun FlowCollector<WallpaperDownload>.fetch(wallpaper: CuratedWallpaper) {
        folder.mkdirs()
        val done = File(folder, "${wallpaper.id}.img")
        // Only the picture being fetched is kept: trying all fifty must not leave fifty behind.
        folder.listFiles()?.filter { it != done }?.forEach { it.delete() }
        if (done.exists() && done.length() > 0) {
            emit(WallpaperDownload.Done(done))
            return
        }
        if (done.exists()) done.delete()
        val part = File(folder, "${wallpaper.id}.part")
        val failure: Exception? = try {
            val connection = (URL(wallpaper.url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", userAgent)
            }
            try {
                val status = connection.responseCode
                if (status !in 200..299) error("The picture could not be fetched (HTTP $status).")
                val total = connection.contentLengthLong.takeIf { it > 0 }
                var read = 0L
                var reported = -1
                connection.inputStream.use { input ->
                    part.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            // Given up on: noticed after every read, not only at the next whole
                            // percent, which a server that sends no length never reaches.
                            currentCoroutineContext().ensureActive()
                            val n = input.read(buffer)
                            if (n < 0) break
                            output.write(buffer, 0, n)
                            read += n
                            val percent = if (total != null) (read * 100 / total).toInt() else -1
                            if (percent != reported) {
                                reported = percent
                                if (total != null) emit(WallpaperDownload.Progress(read.toFloat() / total))
                            }
                        }
                    }
                }
                if (total != null && read != total) error("The download was cut short.")
            } finally {
                connection.disconnect()
            }
            null
        } catch (e: CancellationException) {
            // Closed mid-download: leave nothing half-written behind, and let the cancellation through.
            part.delete()
            throw e
        } catch (e: Exception) {
            e
        }
        if (failure == null && part.renameTo(done)) {
            emit(WallpaperDownload.Done(done))
        } else {
            part.delete()
            Log.w(TAG, "could not download ${wallpaper.id}", failure)
            emit(WallpaperDownload.Failed(failure?.message?.takeIf { it.endsWith(".") } ?: "Could not reach Wikimedia. Check the connection and try again."))
        }
    }

    /** Once set, the wallpaper lives in [WallpaperStore]; the download is not kept. */
    fun discard(wallpaper: CuratedWallpaper) {
        File(folder, "${wallpaper.id}.img").delete()
    }

    private companion object {
        const val TAG = "AevumWallpapers"
    }
}
