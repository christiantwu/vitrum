package io.github.christiantwu.aevum.share

import android.content.Context
import android.net.Uri
import android.os.Bundle
import io.github.christiantwu.aevum.data.SEARCH_ACCESS_OFFERED
import io.github.christiantwu.aevum.data.SETUP_OFFER_DONE
import io.github.christiantwu.aevum.data.WallpaperStore
import io.github.christiantwu.aevum.data.startingIconTheme
import java.io.File

/**
 * How Aevum and Vitrum hand each other their setup ("Copy setup from …"). Each app serves its
 * own through [SetupProvider]; the other reads it with [SetupImport]. Only the other Aevum app,
 * signed with the same key or by the author ([SetupTrust]), may ask.
 */
internal object SetupContract {
    /** Raised when what is served changes in a way an older reader would get wrong. */
    const val FORMAT = 1
    const val METHOD_DESCRIBE = "describe"

    const val KEY_FORMAT = "format"
    const val KEY_DESIGN = "design"
    const val KEY_FRESH = "fresh"
    const val KEY_FILES = "files"
    const val KEY_PREFS = "prefs"
    const val KEY_USAGE = "usage"
    const val KEY_WALLPAPER = "wallpaper"

    const val HOME = "home.json"
    const val CATEGORIES = "categories.json"
    const val FEED = "feed.json"
    const val LAUNCH_LOG = "launch_log.csv"
    const val WALLPAPER = "wallpaper.jpg"

    /** Every file the other app may read, in this app's files directory: names, never paths. */
    val FILES = setOf(HOME, CATEGORIES, FEED, LAUNCH_LOG, WALLPAPER)

    fun authority(packageName: String) = "$packageName.setup"

    fun fileUri(packageName: String, name: String): Uri = Uri.parse("content://${authority(packageName)}/file/$name")

    /**
     * Settings that stay with the app that saved them: each app's own record of asking Android for
     * permissions, whether the chips that ask for search's permissions were closed (the new app has
     * to ask again), whether this app already offered a copy, and whether it already offered search's
     * permissions together (Android grants them to each app separately, so each asks once itself).
     */
    fun neverCopy(key: String): Boolean =
        key == "style" || key.startsWith("asked_") || key == "search_sources_hint_hidden" || key == SETUP_OFFER_DONE ||
            key == SEARCH_ACCESS_OFFERED

    /**
     * The settings this app serves: those it [saved], with the icon theme it shows even when it has
     * not saved one yet. A process started only to serve its setup never builds Prefs, which is what
     * decides and saves the theme, so an install not opened since it was updated would otherwise
     * hand over its old Themed icons switch instead, which the other app ignores.
     */
    fun servedPrefs(saved: Map<String, *>, fresh: Boolean): Map<String, *> {
        val kept = saved.filterKeys { !neverCopy(it) }
        val theme = startingIconTheme(kept["icon_theme"] as? String, kept["themed_icons"] as? Boolean, fresh, HAD_THEMED_ICONS)
        return kept + ("icon_theme" to theme.name)
    }

    /** What this app has to hand over: its settings and usage, its wallpaper's identity, and which files exist. */
    fun describe(context: Context): Bundle = Bundle().apply {
        putInt(KEY_FORMAT, FORMAT)
        putString(KEY_DESIGN, DESIGN)
        val fresh = !File(context.filesDir, HOME).exists()
        putBoolean(KEY_FRESH, fresh)
        putStringArrayList(KEY_FILES, ArrayList(FILES.filter { File(context.filesDir, it).exists() }))
        putBundle(KEY_PREFS, servedPrefs(context.getSharedPreferences("prefs", Context.MODE_PRIVATE).all, fresh).toBundle())
        putBundle(KEY_USAGE, context.getSharedPreferences("usage", Context.MODE_PRIVATE).all.toBundle())
        putBundle(KEY_WALLPAPER, WallpaperStore.describe(context))
    }

    private fun Map<String, *>.toBundle(): Bundle = Bundle().also { bundle ->
        for ((key, value) in this) {
            when (value) {
                is Boolean -> bundle.putBoolean(key, value)
                is Float -> bundle.putFloat(key, value)
                is Int -> bundle.putInt(key, value)
                is Long -> bundle.putLong(key, value)
                is String -> bundle.putString(key, value)
                is Set<*> -> bundle.putStringArrayList(key, ArrayList(value.filterIsInstance<String>()))
            }
        }
    }
}
