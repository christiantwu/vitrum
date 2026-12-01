package io.github.christiantwu.aevum.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Where setting a wallpaper has got to. One picture at a time is on its way: a curated one is
 * fetched and then set, the user's own photo is only set.
 */
sealed interface ApplyState {
    /** Nothing is on its way. */
    data object Idle : ApplyState

    /** [picture] was chosen while this app may not use the network, so nothing was fetched. */
    data class NeedsNetwork(val picture: CuratedWallpaper) : ApplyState

    /** [fraction] is how much has arrived, 0 to 1; null while the server has not said how much there is. */
    data class Downloading(val picture: CuratedWallpaper, val fraction: Float?) : ApplyState

    /** Handed to the system, which cannot be asked to stop. A null [picture] is the user's own photo. */
    data class Setting(val picture: CuratedWallpaper?) : ApplyState

    /** It did not work; [reason] is a sentence for the user. A null [picture] is the user's own photo. */
    data class Failed(val picture: CuratedWallpaper?, val reason: String) : ApplyState
}

/**
 * Fetches and sets wallpapers, one at a time, for the whole app rather than for the sheet that
 * asked: a picture chosen and then left to download (the sheet closed, the screen turned off)
 * still ends up on the screen, and whatever shows the sheet again finds it where it got to.
 *
 * Everything runs on [scope], in the app the main thread's, so [state] only changes between frames.
 * The work itself is handed in: [download] fetches a picture into the cache, [setFile] makes it
 * the wallpaper, [discard] lets the fetched file go, and [networkAllowed] says whether fetching
 * is allowed at all (on GrapheneOS an app's network can be switched off).
 */
class WallpaperApplier(
    private val scope: CoroutineScope,
    private val download: (CuratedWallpaper) -> Flow<WallpaperDownload>,
    private val setFile: suspend (File, String) -> Boolean,
    private val discard: (CuratedWallpaper) -> Unit,
    private val networkAllowed: () -> Boolean,
) {
    var state: ApplyState by mutableStateOf(ApplyState.Idle)
        private set

    /** How many wallpapers have been set; it goes up by one each time one is. */
    var applied: Int by mutableIntStateOf(0)
        private set

    /** The last job that fetched: the next fetch waits for it to have stopped writing. */
    private var fetching: Job? = null

    // Each start, and each cancel, takes a new turn; a job only writes [state] while the turn it
    // started on is still the current one. A download given up on stops only at its next read,
    // and must not then put its progress, or its failure, over whatever came after it.
    private var turn = 0

    // A photo picked while another picture is being set. The system is given one at a time, and
    // the user's later choice must still end up on the screen.
    private var waitingPhoto: (suspend () -> Boolean)? = null

    /**
     * Fetches [picture] and sets it. Choosing another while one is downloading gives that one up;
     * choosing the one already downloading changes nothing. Nothing starts while a wallpaper is
     * being set.
     */
    fun apply(picture: CuratedWallpaper) {
        val now = state
        if (now is ApplyState.Setting) return
        if (now is ApplyState.Downloading && now.picture == picture) return
        val previous = fetching
        previous?.cancel()
        val mine = ++turn
        if (!networkAllowed()) {
            state = ApplyState.NeedsNetwork(picture)
            return
        }
        state = ApplyState.Downloading(picture, null)
        fetching = scope.launch {
            // The cache keeps one file and each download clears it out first: the one before must
            // have stopped writing before this one starts.
            previous?.cancelAndJoin()
            if (mine != turn) return@launch
            val end = try {
                download(picture)
                    .onEach { if (it is WallpaperDownload.Progress && mine == turn) state = ApplyState.Downloading(picture, it.fraction) }
                    .first { it !is WallpaperDownload.Progress }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                WallpaperDownload.Failed(UNREACHABLE)
            }
            if (mine != turn) return@launch
            when (end) {
                is WallpaperDownload.Done -> {
                    state = ApplyState.Setting(picture)
                    val ok = setting { setFile(end.file, picture.id) }
                    discard(picture)
                    finish(ok, ApplyState.Failed(picture, "The picture could not be set."))
                }
                is WallpaperDownload.Failed -> state = ApplyState.Failed(picture, end.reason)
                is WallpaperDownload.Progress -> Unit
            }
        }
    }

    /**
     * Sets the user's own photo through [set], which says whether it worked. A download on its way
     * is given up for it; nothing starts while a wallpaper is being set, and a photo picked then is
     * set once that one is done (the last one picked, if several were).
     */
    fun applyPhoto(set: suspend () -> Boolean) {
        if (state is ApplyState.Setting) {
            waitingPhoto = set
            return
        }
        fetching?.cancel()
        val mine = ++turn
        state = ApplyState.Setting(null)
        scope.launch {
            val ok = setting(set)
            if (mine == turn) finish(ok, ApplyState.Failed(null, "That photo could not be set."))
        }
    }

    /**
     * Gives up the picture downloading, if one is. It reads as given up at once; the download
     * itself stops at its next read. A wallpaper already being set is not stopped.
     */
    fun cancelDownload() {
        if (state !is ApplyState.Downloading) return
        turn++
        fetching?.cancel()
        state = ApplyState.Idle
    }

    /** Forgets a failure, or a wait for the network to be allowed, so nothing is left asking. */
    fun clearFailure() {
        val now = state
        if (now is ApplyState.Failed || now is ApplyState.NeedsNetwork) state = ApplyState.Idle
    }

    private fun finish(ok: Boolean, failure: ApplyState.Failed) {
        if (ok) {
            state = ApplyState.Idle
            applied++
        } else {
            state = failure
        }
        waitingPhoto?.let {
            waitingPhoto = null
            applyPhoto(it)
        }
    }

    /**
     * Runs [set] to the end, whatever happens to the job: once the system has the picture, the
     * screen changes whether anyone is still watching, and stopping halfway would leave this
     * app's copy of it out of step with the screen.
     */
    private suspend fun setting(set: suspend () -> Boolean): Boolean = withContext(NonCancellable) {
        try {
            set()
        } catch (e: Exception) {
            false
        }
    }

    private companion object {
        const val UNREACHABLE = "Could not reach Wikimedia. Check the connection and try again."
    }
}
