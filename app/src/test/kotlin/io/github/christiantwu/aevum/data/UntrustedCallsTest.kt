package io.github.christiantwu.aevum.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class UntrustedCallsTest {
    private val calls = UntrustedCalls(timeoutMs = 100, maxWaiting = 2)

    @Test fun `an answer comes back`() = runBlocking {
        assertEquals(true, calls.call { true })
        assertEquals("site", calls.call { "site" })
    }

    @Test fun `anything thrown is no answer`() = runBlocking {
        assertNull(calls.call<Boolean> { throw IllegalStateException("forged") })
        assertNull(calls.call<Boolean> { throw NullPointerException() })
        assertNull(calls.call<String> { null })
    }

    @Test fun `a call that never returns is given up, and the caller goes on`() = runBlocking {
        val never = CountDownLatch(1)
        val started = System.nanoTime()
        assertNull(calls.call { never.await(); true })
        assertTrue(TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started) < 2_000)
        never.countDown()
    }

    @Test fun `too many calls still out asks nothing more until one returns`() = runBlocking {
        val stuck = CountDownLatch(1)
        val returned = CountDownLatch(2)
        assertFalse(calls.full)
        repeat(2) { assertNull(calls.call { try { stuck.await(); true } finally { returned.countDown() } }) }
        assertTrue(calls.full)
        var asked = false
        assertNull(calls.call { asked = true; true })
        assertFalse(asked)
        stuck.countDown()
        assertTrue(returned.await(2, TimeUnit.SECONDS))
        // The given-up threads count down just after their block ends; let them.
        var answer: Boolean? = null
        repeat(50) { if (answer == null) answer = calls.call { true } ?: run { Thread.sleep(20); null } }
        assertEquals(true, answer)
    }
}
