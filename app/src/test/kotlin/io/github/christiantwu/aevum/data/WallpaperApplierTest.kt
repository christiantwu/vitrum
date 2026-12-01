package io.github.christiantwu.aevum.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * The applier with every piece of real work replaced: downloads are channels or flows the test
 * drives step by step, and setting a wallpaper waits for the test to say how it went. It all runs
 * on the test's one thread, so each step happens exactly when the test lets it.
 */
class WallpaperApplierTest {
    private val a = picture("a")
    private val b = picture("b")
    private val file = File("a.img")

    private class Fakes {
        var network = true
        val downloads = mutableMapOf<String, Flow<WallpaperDownload>>()
        val asked = mutableListOf<String>()
        val sets = mutableListOf<Pair<File, String>>()
        var setResult = CompletableDeferred<Boolean>()
        val discarded = mutableListOf<String>()
    }

    private fun run(body: suspend Rig.() -> Unit) = runBlocking {
        val scope = CoroutineScope(coroutineContext + SupervisorJob(coroutineContext[Job]))
        val fakes = Fakes()
        val applier = WallpaperApplier(
            scope = scope,
            download = { p ->
                fakes.asked += p.id
                fakes.downloads.getValue(p.id)
            },
            setFile = { f, id ->
                fakes.sets += f to id
                fakes.setResult.await()
            },
            discard = { fakes.discarded += it.id },
            networkAllowed = { fakes.network },
        )
        try {
            Rig(applier, fakes).body()
        } finally {
            scope.cancel()
        }
    }

    private class Rig(val applier: WallpaperApplier, val fakes: Fakes) {
        /** Lets everything that can run, run. */
        suspend fun settle() = repeat(50) { yield() }
    }

    @Test
    fun `a download that arrives is set, then let go`() = run {
        val arriving = Channel<WallpaperDownload>(Channel.UNLIMITED)
        fakes.downloads["a"] = arriving.receiveAsFlow()
        applier.apply(a)
        assertEquals(ApplyState.Downloading(a, null), applier.state)
        settle()
        arriving.send(WallpaperDownload.Progress(0.25f))
        settle()
        assertEquals(ApplyState.Downloading(a, 0.25f), applier.state)
        arriving.send(WallpaperDownload.Progress(0.75f))
        settle()
        assertEquals(ApplyState.Downloading(a, 0.75f), applier.state)
        arriving.send(WallpaperDownload.Done(file))
        settle()
        assertEquals(ApplyState.Setting(a), applier.state)
        assertEquals(listOf(file to "a"), fakes.sets)
        assertEquals(0, applier.applied)
        fakes.setResult.complete(true)
        settle()
        assertEquals(ApplyState.Idle, applier.state)
        assertEquals(1, applier.applied)
        assertEquals(listOf("a"), fakes.discarded)
    }

    @Test
    fun `with the network off nothing is fetched`() = run {
        fakes.network = false
        applier.apply(a)
        settle()
        assertEquals(ApplyState.NeedsNetwork(a), applier.state)
        assertTrue(fakes.asked.isEmpty())
    }

    @Test
    fun `a failed download says why`() = run {
        fakes.downloads["a"] = flowOf(WallpaperDownload.Progress(0.1f), WallpaperDownload.Failed("The download was cut short."))
        applier.apply(a)
        settle()
        assertEquals(ApplyState.Failed(a, "The download was cut short."), applier.state)
        assertTrue(fakes.sets.isEmpty())
    }

    @Test
    fun `a download that throws is a failure, not a stuck one`() = run {
        fakes.downloads["a"] = flow { throw java.io.IOException("socket closed") }
        applier.apply(a)
        settle()
        assertTrue(applier.state is ApplyState.Failed)
        fakes.downloads["a"] = flowOf(WallpaperDownload.Done(file))
        fakes.setResult.complete(true)
        applier.apply(a)
        settle()
        assertEquals(1, applier.applied)
    }

    @Test
    fun `a picture the system will not take is a failure, and the download still goes`() = run {
        fakes.downloads["a"] = flowOf(WallpaperDownload.Done(file))
        fakes.setResult.complete(false)
        applier.apply(a)
        settle()
        assertEquals(ApplyState.Failed(a, "The picture could not be set."), applier.state)
        assertEquals(0, applier.applied)
        assertEquals(listOf("a"), fakes.discarded)
    }

    @Test
    fun `choosing another gives the first up, and waits for it to stop writing`() = run {
        val events = mutableListOf<String>()
        val stopped = CompletableDeferred<Unit>()
        fakes.downloads["a"] = flow {
            events += "start a"
            emit(WallpaperDownload.Progress(0.5f))
            try {
                awaitCancellation()
            } finally {
                // A download notices it was given up only at its next read: some time later.
                withContext(NonCancellable) { stopped.await() }
                events += "end a"
            }
        }
        fakes.downloads["b"] = flow {
            events += "start b"
            emit(WallpaperDownload.Progress(0.1f))
            awaitCancellation()
        }
        applier.apply(a)
        settle()
        assertEquals(ApplyState.Downloading(a, 0.5f), applier.state)
        applier.apply(b)
        assertEquals(ApplyState.Downloading(b, null), applier.state)
        settle()
        assertEquals(listOf("start a"), events)
        assertEquals(ApplyState.Downloading(b, null), applier.state)
        stopped.complete(Unit)
        settle()
        assertEquals(listOf("start a", "end a", "start b"), events)
        assertEquals(ApplyState.Downloading(b, 0.1f), applier.state)
    }

    @Test
    fun `choosing the picture already on its way changes nothing`() = run {
        var starts = 0
        fakes.downloads["a"] = flow {
            starts++
            emit(WallpaperDownload.Progress(0.4f))
            awaitCancellation()
        }
        applier.apply(a)
        settle()
        applier.apply(a)
        settle()
        assertEquals(1, starts)
        assertEquals(ApplyState.Downloading(a, 0.4f), applier.state)
    }

    @Test
    fun `nothing starts while a wallpaper is being set`() = run {
        fakes.downloads["a"] = flowOf(WallpaperDownload.Done(file))
        applier.apply(a)
        settle()
        assertEquals(ApplyState.Setting(a), applier.state)
        applier.apply(b)
        applier.cancelDownload()
        applier.clearFailure()
        settle()
        assertEquals(ApplyState.Setting(a), applier.state)
        assertEquals(listOf("a"), fakes.asked)
        fakes.setResult.complete(true)
        settle()
        assertEquals(ApplyState.Idle, applier.state)
        assertEquals(1, applier.applied)
    }

    @Test
    fun `a photo picked while a picture is being set is set after it`() = run {
        fakes.downloads["a"] = flowOf(WallpaperDownload.Done(file))
        applier.apply(a)
        settle()
        assertEquals(ApplyState.Setting(a), applier.state)
        var photoSet = false
        applier.applyPhoto {
            photoSet = true
            true
        }
        settle()
        assertEquals(ApplyState.Setting(a), applier.state)
        assertFalse(photoSet)
        fakes.setResult.complete(true)
        settle()
        assertTrue(photoSet)
        assertEquals(ApplyState.Idle, applier.state)
        assertEquals(2, applier.applied)
        assertEquals(listOf("a"), fakes.asked)
    }

    @Test
    fun `a download given up reads as given up at once, and the next one still works`() = run {
        fakes.downloads["a"] = flowOf(WallpaperDownload.Done(file))
        applier.apply(a)
        // Given up before its job ran at all: it must not go on to set the picture.
        applier.cancelDownload()
        assertEquals(ApplyState.Idle, applier.state)
        settle()
        assertEquals(ApplyState.Idle, applier.state)
        assertTrue(fakes.sets.isEmpty())
        fakes.downloads["b"] = flowOf(WallpaperDownload.Done(file))
        fakes.setResult.complete(true)
        applier.apply(b)
        settle()
        assertEquals(listOf(file to "b"), fakes.sets)
        assertEquals(1, applier.applied)
    }

    @Test
    fun `the user's photo is set, or says it could not be`() = run {
        applier.applyPhoto { true }
        assertEquals(ApplyState.Setting(null), applier.state)
        settle()
        assertEquals(ApplyState.Idle, applier.state)
        assertEquals(1, applier.applied)
        applier.applyPhoto { false }
        settle()
        assertEquals(ApplyState.Failed(null, "That photo could not be set."), applier.state)
        assertEquals(1, applier.applied)
    }

    @Test
    fun `a photo gives up a download on its way`() = run {
        fakes.downloads["a"] = flow {
            emit(WallpaperDownload.Progress(0.3f))
            awaitCancellation()
        }
        applier.apply(a)
        settle()
        applier.applyPhoto { true }
        settle()
        assertEquals(ApplyState.Idle, applier.state)
        assertEquals(1, applier.applied)
        assertTrue(fakes.sets.isEmpty())
    }

    @Test
    fun `clearing forgets a failure or a wait for the network, and nothing else`() = run {
        fakes.network = false
        applier.apply(a)
        applier.clearFailure()
        assertEquals(ApplyState.Idle, applier.state)
        fakes.network = true
        fakes.downloads["a"] = flowOf(WallpaperDownload.Failed("The picture could not be fetched (HTTP 503)."))
        applier.apply(a)
        settle()
        applier.clearFailure()
        assertEquals(ApplyState.Idle, applier.state)
        fakes.downloads["a"] = flow {
            emit(WallpaperDownload.Progress(0.2f))
            awaitCancellation()
        }
        applier.apply(a)
        settle()
        applier.clearFailure()
        assertEquals(ApplyState.Downloading(a, 0.2f), applier.state)
    }

    private fun picture(id: String) =
        CuratedWallpaper(id, "Space", title = id, credit = "", license = "", licenseUrl = "", source = "", url = "", width = 0, height = 0)
}
