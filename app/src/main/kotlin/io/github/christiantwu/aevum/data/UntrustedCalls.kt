package io.github.christiantwu.aevum.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

/**
 * Calls into another app's process, which may throw anything, answer nonsense or never answer.
 * Each call runs on a thread of its own that is given up after [timeoutMs]: a call into another
 * process cannot be interrupted, so waiting on it from a shared thread or under a lock would hold
 * those too, for as long as that app likes. At most [maxWaiting] calls are out at once; past that
 * nothing more is asked until one returns, so an app that keeps asking cannot pile up threads.
 */
class UntrustedCalls(private val timeoutMs: Long, private val maxWaiting: Int) {
    private val waiting = AtomicInteger()

    /** As many calls are out as may be: the next is refused, unless one returns first. */
    val full: Boolean get() = waiting.get() >= maxWaiting

    /** What [block] returned, or null if it threw, had not returned in time, or too many calls are still out. */
    suspend fun <T : Any> call(block: () -> T?): T? {
        if (waiting.incrementAndGet() > maxWaiting) {
            waiting.decrementAndGet()
            return null
        }
        val answer = CompletableDeferred<T?>()
        thread(isDaemon = true, name = "untrusted-call") {
            try {
                answer.complete(runCatching(block).getOrNull())
            } finally {
                waiting.decrementAndGet()
            }
        }
        return withTimeoutOrNull(timeoutMs) { answer.await() }
    }
}
