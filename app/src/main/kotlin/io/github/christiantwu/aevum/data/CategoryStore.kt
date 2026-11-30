package io.github.christiantwu.aevum.data

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Owns the launcher's categories. As with the home screen, a change shows at once and is written
 * in the background, in order, through an atomic file. Private Space apps are never written here:
 * nothing Aevum keeps should say what is in it.
 */
class CategoryStore(context: Context, private val repo: AppRepository) {
    private val file = AtomicFile(File(context.filesDir, "categories.json"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val lock = Any()
    private val seeding = AtomicBoolean(false)

    private val _state = MutableStateFlow(runCatching { decode(String(file.readFully())) }.getOrNull() ?: Categories())
    val state: StateFlow<Categories> = _state

    init {
        scope.launch {
            repo.removed.collect { (packageName, serial) -> update { it.withoutPackage(packageName, serial) } }
        }
        // A starting set made by an older rule (from 2, apps' declared categories alone, which
        // left nearly everything under "Other"): make it again, once. Then, as apps are installed,
        // file each new one where it belongs.
        scope.launch {
            val first = repo.apps.first { it.isNotEmpty() }
            if (_state.value.seeded && _state.value.seedVersion < Categories.SEED_VERSION) {
                val classified = repo.classify(first.filter { it.profile != ProfileKind.Private })
                update { if (it.seedVersion >= Categories.SEED_VERSION) it else it.reseeded(classified) }
            }
            repo.apps.collect { apps ->
                val now = _state.value
                if (!now.seeded) return@collect
                val fresh = apps.filter { it.profile != ProfileKind.Private && it.key !in now.seen && now.of(it.key) == null }
                if (fresh.isEmpty()) return@collect
                val classified = repo.classify(fresh)
                update { it.withNewApps(classified) }
            }
        }
    }

    fun update(transform: (Categories) -> Categories) {
        synchronized(lock) {
            val before = _state.value
            val after = transform(before)
            if (after == before) return
            _state.value = after
            scope.launch(writer) {
                val stream = file.startWrite()
                runCatching {
                    stream.write(encode(after).toByteArray())
                    file.finishWrite(stream)
                }.onFailure {
                    file.failWrite(stream)
                    Log.w("AevumCategories", "could not save the categories", it)
                }
            }
        }
    }

    /**
     * The first time the launcher is arranged by category, sort the apps into a starting set
     * ([AppClassifier]), so it is not one long "Other". Only once, and never over the user's own.
     */
    fun seedOnce(apps: List<AppEntry>) {
        if (_state.value.seeded || apps.isEmpty()) return
        if (!seeding.compareAndSet(false, true)) return
        scope.launch {
            try {
                // Asks Android about every app, so never on the main thread.
                val classified = repo.classify(apps.filter { it.profile != ProfileKind.Private })
                update { now ->
                    when {
                        now.seeded -> now
                        now.list.isNotEmpty() -> now.copy(seeded = true, seedVersion = Categories.SEED_VERSION, seen = now.seen + classified.map { it.first })
                        else -> Categories.suggested(classified)
                    }
                }
            } finally {
                seeding.set(false)
            }
        }
    }

    internal companion object {
        fun encode(categories: Categories): String = JSONObject()
            .put("next", categories.nextId)
            .put("seeded", categories.seeded)
            .put("seedVersion", categories.seedVersion)
            .put("seen", JSONArray(categories.seen.sorted()))
            .put(
                "list",
                JSONArray().apply {
                    categories.list.forEach { c ->
                        put(JSONObject().put("id", c.id).put("name", c.name).put("apps", JSONArray(c.apps.sorted())))
                    }
                },
            )
            .toString()

        fun decode(text: String): Categories {
            val json = JSONObject(text)
            val array = json.getJSONArray("list")
            val list = (0 until array.length()).map { i ->
                val c = array.getJSONObject(i)
                val apps = c.getJSONArray("apps")
                AppCategory(c.getLong("id"), c.getString("name"), (0 until apps.length()).map(apps::getString).toSet())
            }.filter { it.apps.isNotEmpty() && it.name.isNotBlank() }
            val next = maxOf(json.optLong("next", 1), (list.maxOfOrNull { it.id } ?: 0) + 1)
            val seen = json.optJSONArray("seen")?.let { a -> (0 until a.length()).map(a::getString).toSet() }.orEmpty()
            return Categories(list, next, json.optBoolean("seeded", false), json.optInt("seedVersion", 0), seen)
        }
    }
}
