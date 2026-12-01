package io.github.christiantwu.aevum

import android.app.Application
import android.content.Context
import androidx.compose.runtime.staticCompositionLocalOf
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.AppRepository
import io.github.christiantwu.aevum.data.CategoryStore
import io.github.christiantwu.aevum.data.CuratedWallpapers
import io.github.christiantwu.aevum.data.FeedStore
import io.github.christiantwu.aevum.data.HomeStore
import io.github.christiantwu.aevum.data.Prefs
import io.github.christiantwu.aevum.data.SpotlightEngine
import io.github.christiantwu.aevum.data.UsageStore
import io.github.christiantwu.aevum.data.WallpaperApplier
import io.github.christiantwu.aevum.data.WallpaperStore
import io.github.christiantwu.aevum.data.Widgets
import io.github.christiantwu.aevum.icons.IconCache
import io.github.christiantwu.aevum.ui.IconPosition
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/** Process-wide services; they outlive the activity so fold, rotate and theme changes are free. */
class Aevum(context: Context) {
    val repo = AppRepository(context)
    val icons = IconCache(context, repo)
    val prefs = Prefs(context)
    val wallpaper = WallpaperStore(context)
    val usage = UsageStore(context)
    val widgets = Widgets(context)
    val home = HomeStore(context, repo, usage, widgets)
    val categories = CategoryStore(context, repo)
    val feed = FeedStore(context, repo, widgets)
    val curated = CuratedWallpapers(context)

    /** Fetching and setting wallpapers: here, not in the sheet, so a picture on its way outlives it. */
    val applier = WallpaperApplier(
        scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate),
        download = curated::download,
        setFile = { file, id -> wallpaper.set(file, id) },
        discard = curated::discard,
        networkAllowed = feed::networkAllowed,
    )
    val spotlight = SpotlightEngine(context, repo)

    /** The icons currently on the home screen and dock; feeds the return-to-icon animation. */
    val homeIcons = LinkedHashMap<Pair<String, IconPosition>, Pair<AppEntry, IconPosition>>()
}

class AevumApp : Application() {
    /**
     * Made when the home screen first asks for it. A process started only so the other Aevum app
     * can read this one's setup (SetupProvider) builds no stores and lays out no home screen.
     */
    val env: Aevum by lazy { Aevum(this) }
}

val LocalAevum = staticCompositionLocalOf<Aevum> { error("Aevum environment not provided") }
