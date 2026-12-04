package io.github.christiantwu.aevum.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.MediaStore
import android.util.AtomicFile
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Owns the saved home screen. Every change goes through [update], which swaps in the new layout
 * at once and writes it to disk in the background, in order, through an atomic file so a crash
 * mid-write cannot leave a half-written layout.
 */
class HomeStore(
    private val context: Context,
    private val repo: AppRepository,
    private val usage: UsageStore,
    private val widgets: Widgets,
) {
    private val file = AtomicFile(File(context.filesDir, "home.json"))
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val writer = Dispatchers.IO.limitedParallelism(1)
    private val lock = Any()

    /**
     * Held whenever the shortcuts on the home screen are compared with the ones Android has pinned
     * here, and from agreeing to a new one until it has its place. Without it the comparison could
     * fall in between, find a shortcut pinned but not placed, and give it straight back. Agreeing
     * waits only so long for an answer (see [AppRepository.acceptPin]), so nothing waits on it longer.
     */
    private val pinSync = Mutex()

    private val _layout = MutableStateFlow(HomeLayout())
    val layout: StateFlow<HomeLayout> = _layout

    /** No home screen was saved when this process started: the app's first run, or its data was cleared. */
    val firstRun: Boolean

    init {
        val saved = runCatching { decode(String(file.readFully())) }.getOrNull()
        firstRun = saved == null
        if (saved != null) {
            _layout.value = saved
        } else {
            // First run: wait until the app list is known, then lay out a starting screen.
            scope.launch {
                val apps = repo.apps.first { it.isNotEmpty() }
                update { current -> if (current.desktop.isEmpty() && current.dock.isEmpty()) seed(apps) else current }
            }
        }
        scope.launch {
            repo.removed.collect { (packageName, serial) -> update { it.withoutPackage(packageName, serial) } }
        }
        scope.launch {
            repo.pinned.collect { pinSync.withLock { settlePins() } }
        }
    }

    /**
     * How many pages the screen shows side by side now (2 on an unfolded foldable). Edits close
     * up empty pages a whole screen at a time (see [HomeLayout.normalized]).
     */
    @Volatile var pagesPerScreen = 1

    fun update(transform: (HomeLayout) -> HomeLayout) {
        val removedWidgets: Set<Int>
        val removedPins: Set<String>
        val after: HomeLayout
        synchronized(lock) {
            val before = _layout.value
            // The grouping applies to this edit only; the layout kept and saved carries none.
            after = transform(before.copy(screenPages = pagesPerScreen)).copy(screenPages = 1)
            if (after == before) return
            _layout.value = after
            removedWidgets = before.widgetIds - after.widgetIds
            removedPins = before.pinnedKeys - after.pinnedKeys
            scope.launch(writer) {
                val stream = file.startWrite()
                runCatching {
                    stream.write(encode(after).toByteArray())
                    file.finishWrite(stream)
                }.onFailure {
                    file.failWrite(stream)
                    Log.w("AevumHome", "could not save the home layout", it)
                }
            }
        }
        // A widget that left the layout, however it left, gives its id back to the system.
        removedWidgets.forEach(widgets::delete)
        // So does a pinned shortcut: Android goes on keeping one for as long as a home app holds it.
        if (removedPins.isNotEmpty()) {
            scope.launch { pinSync.withLock { repo.unpin(pinsToKeep(removedPins, _layout.value.pinnedKeys)) } }
        }
    }

    /**
     * Agrees to another app's request and puts its shortcut in the first free place. False if
     * Android would not pin it, in which case nothing is added.
     */
    suspend fun addPinned(pin: PendingPin): Boolean = withContext(NonCancellable) {
        // Once begun, finished: the prompt going away after Android was asked must not leave the
        // shortcut pinned but never placed, which the next settling would then give back.
        pinSync.withLock {
            val entry = repo.acceptPin(pin) ?: return@withLock false
            var placed = false
            update { layout ->
                if (layout.holdsApp(entry.key)) {
                    placed = true
                    return@update layout
                }
                val cell = layout.firstFit(1, 1) ?: return@update layout
                val (next, id) = layout.withAdded(entry.key, cell)
                placed = id != null
                next
            }
            // Pinned but with nowhere to go: given back, so asking again asks again.
            if (!placed) repo.unpin(pinsToKeep(setOf(entry.key), _layout.value.pinnedKeys))
            placed
        }
    }

    /**
     * Makes the home screen and Android agree on what is pinned. A shortcut Android no longer has
     * leaves the home screen; one pinned here that is nowhere on the home screen (removed while
     * Aevum was not the home app, so Android would not take it back) is given back, or Android
     * would answer the next request for it with "already there" and show nothing. A shortcut whose
     * app is not installed, or arrived only just now, is neither: Android returns none for it yet,
     * and it is matched when Android has it back (see [PinnedShortcuts.settling]).
     */
    private suspend fun settlePins() {
        val now = repo.pinned.value
        val present = now.entries.mapTo(HashSet()) { it.key }
        // Asked before the update, which must not wait on Android, and only of what could go.
        val installed = _layout.value.missingPinOwners(present, now.knownSerials, now.settling)
            .filterTo(HashSet()) { (packageName, serial) -> repo.isInstalled(packageName, serial) }
        update { it.withoutMissingPins(present, now.knownSerials, installed) }
        val placed = _layout.value.pinnedKeys
        val stray = present - placed
        if (stray.isNotEmpty()) repo.unpin(pinsToKeep(stray, placed))
    }

    /** Phone, messages, browser and camera in the dock; the eight most used other apps along the bottom rows. */
    private fun seed(apps: List<AppEntry>): HomeLayout {
        val personal = apps.filter { it.profile == ProfileKind.Personal }
        val dock = defaultDock(personal)
        var id = 1L
        val dockItems = dock.map { AppItem(id++, it.key) }
        val rest = usage.rank(personal - dock.toSet()).take(GRID_COLUMNS * 2)
        val desktop = rest.mapIndexed { index, app ->
            Placed(AppItem(id++, app.key), 0, index % GRID_COLUMNS, GRID_ROWS - 2 + index / GRID_COLUMNS)
        }
        return HomeLayout(desktop, dockItems, id)
    }

    private fun defaultDock(personal: List<AppEntry>): List<AppEntry> {
        val pm = context.packageManager
        val wanted = listOf(
            Intent(Intent.ACTION_DIAL),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING),
            Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_BROWSER),
            Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA),
        )
        val picked = LinkedHashSet<AppEntry>()
        for (intent in wanted) {
            val pkg = runCatching {
                pm.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)?.activityInfo?.packageName
            }.getOrNull() ?: continue
            personal.firstOrNull { it.component.packageName == pkg }?.let(picked::add)
        }
        for (app in personal) {
            if (picked.size >= 4) break
            picked.add(app)
        }
        return picked.take(4)
    }

    internal companion object {
        /**
         * A home screen saved before its grid could be changed says nothing of its size: it was
         * 4×5, and stays so whatever a new one starts with.
         */
        private const val UNSIZED_COLUMNS = 4
        private const val UNSIZED_ROWS = 5

        fun encode(layout: HomeLayout): String = JSONObject().apply {
            put("version", 1)
            put("columns", layout.columns)
            put("rows", layout.rows)
            put("nextId", layout.nextId)
            put("desktop", JSONArray(layout.desktop.map {
                JSONObject().put("page", it.page).put("col", it.col).put("row", it.row).put("item", encode(it.item))
            }))
            put("dock", JSONArray(layout.dock.map(::encode)))
        }.toString()

        fun encode(item: HomeItem): JSONObject = when (item) {
            is AppItem -> JSONObject().put("id", item.id).put("app", item.appKey)
            is FolderItem -> JSONObject().put("id", item.id).put("folder", item.title).put("apps", JSONArray(item.apps.map(::encode)))
                .put("large", item.large)
            is WidgetItem -> JSONObject().put("id", item.id).put("widget", item.appWidgetId).put("provider", item.provider)
                .put("user", item.userSerial).put("spanX", item.spanX).put("spanY", item.spanY)
                .put("insets", JSONArray(listOf(item.insetLeft, item.insetTop, item.insetRight, item.insetBottom)))
        }

        fun decode(text: String): HomeLayout {
            val json = JSONObject(text)
            val desktop = json.getJSONArray("desktop").objects().map {
                Placed(decodeItem(it.getJSONObject("item")), it.getInt("page"), it.getInt("col"), it.getInt("row"))
            }
            val dock = json.getJSONArray("dock").objects().map(::decodeItem)
            return HomeLayout(
                desktop, dock, json.getLong("nextId"),
                columns = json.optInt("columns", UNSIZED_COLUMNS).coerceIn(GRID_COLUMN_RANGE),
                rows = json.optInt("rows", UNSIZED_ROWS).coerceIn(GRID_ROW_RANGE),
            ).normalized()
        }

        fun decodeItem(json: JSONObject): HomeItem =
            if (json.has("app")) {
                AppItem(json.getLong("id"), json.getString("app"))
            } else if (json.has("widget")) {
                json.optJSONArray("insets").let { i ->
                    fun inset(n: Int) = i?.optInt(n)?.coerceIn(0, QUARTERS - 1) ?: 0
                    WidgetItem(
                        json.getLong("id"), json.getInt("widget"), json.getString("provider"),
                        json.getLong("user"), json.getInt("spanX"), json.getInt("spanY"),
                        inset(0), inset(1), inset(2), inset(3),
                    )
                }
            } else {
                FolderItem(
                    json.getLong("id"),
                    json.getString("folder"),
                    json.getJSONArray("apps").objects().map { AppItem(it.getLong("id"), it.getString("app")) },
                    large = json.optBoolean("large"),
                )
            }

        fun JSONArray.objects(): List<JSONObject> = (0 until length()).map(::getJSONObject)
    }
}
