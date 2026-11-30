package io.github.christiantwu.aevum.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.util.Calendar
import kotlin.math.exp
import kotlin.math.ln
import android.os.Bundle
import android.util.AtomicFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * Seed of the prediction engine: an exponentially decayed launch count per app, plus an
 * append-only launch log so later models can be evaluated offline against real history.
 * Everything stays on the device.
 */
class UsageStore(context: Context) {
    private val prefs = context.getSharedPreferences("usage", Context.MODE_PRIVATE)
    private val log = File(context.filesDir, "launch_log.csv")

    /** Appending a launch and rewriting the whole log (a setup copy) must not interleave. */
    private val logLock = Any()

    /** Bumped on every launch so Compose re-ranks. */
    var version by mutableIntStateOf(0)
        private set

    fun record(entry: AppEntry, source: String) {
        val now = System.currentTimeMillis()
        val score = score(entry.key, now) + 1f
        prefs.edit().putString(entry.key, "$score,$now").apply()
        val cal = Calendar.getInstance()
        val hourOfWeek = (cal.get(Calendar.DAY_OF_WEEK) - 1) * 24 + cal.get(Calendar.HOUR_OF_DAY)
        synchronized(logLock) { runCatching { log.appendText("$now,$hourOfWeek,$source,${entry.key}\n") } }
        version++
    }

    fun score(key: String, now: Long = System.currentTimeMillis()): Float = decayed(prefs.getString(key, null), now) ?: 0f

    /** A saved "score,time" decayed to [now]; null if it is not one. */
    private fun decayed(raw: String?, now: Long): Float? {
        val parts = raw?.split(',') ?: return null
        val score = parts.getOrNull(0)?.toFloatOrNull() ?: return null
        val time = parts.getOrNull(1)?.toLongOrNull() ?: return null
        val age = (now - time).coerceAtLeast(0L)
        return score * exp(-LN2 * age.toFloat() / HALF_LIFE_MS)
    }

    /**
     * Takes the other Aevum app's usage (setup copy): each app's score becomes the larger of the
     * two, so copying twice changes nothing, and the two launch logs become one.
     */
    suspend fun adopt(scores: Bundle, otherLog: List<String>) {
        withContext(Dispatchers.IO) {
            val now = System.currentTimeMillis()
            val edit = prefs.edit()
            for (key in scores.keySet()) {
                val theirs = decayed(scores.getString(key), now) ?: continue
                edit.putString(key, "${max(score(key, now), theirs)},$now")
            }
            edit.apply()
            synchronized(logLock) {
                val merged = mergeLaunchLogs(runCatching { log.readLines() }.getOrDefault(emptyList()), otherLog)
                val atomic = AtomicFile(log)
                val stream = atomic.startWrite()
                runCatching {
                    stream.write(merged.joinToString("") { "$it\n" }.toByteArray())
                    atomic.finishWrite(stream)
                }.onFailure { atomic.failWrite(stream) }.getOrThrow()
            }
        }
        version++
    }

    /** Most likely apps first; unknown apps keep their incoming (alphabetical) order. */
    fun rank(apps: List<AppEntry>): List<AppEntry> {
        val now = System.currentTimeMillis()
        return apps.sortedByDescending { score(it.key, now) }
    }

    private companion object {
        const val HALF_LIFE_MS = 3f * 24 * 60 * 60 * 1000
        val LN2 = ln(2.0).toFloat()
    }
}

/** Two launch logs as one: every well-formed line once, oldest first. */
internal fun mergeLaunchLogs(own: List<String>, other: List<String>): List<String> =
    (own + other)
        .filter { line -> line.split(',').let { it.size >= 4 && it[0].toLongOrNull() != null } }
        .distinct()
        .sortedBy { it.substringBefore(',').toLong() }
