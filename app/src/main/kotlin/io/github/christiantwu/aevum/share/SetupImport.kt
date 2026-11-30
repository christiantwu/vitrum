package io.github.christiantwu.aevum.share

import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.util.Log
import io.github.christiantwu.aevum.Aevum
import io.github.christiantwu.aevum.data.Categories
import io.github.christiantwu.aevum.data.CategoryStore
import io.github.christiantwu.aevum.data.FeedState
import io.github.christiantwu.aevum.data.FeedStore
import io.github.christiantwu.aevum.data.HomeLayout
import io.github.christiantwu.aevum.data.HomeStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

/** The other Aevum app, found ready to hand over its setup. */
class SetupSource internal constructor(
    val packageName: String,
    /** Its name, as the launcher shows it: Aevum or Vitrum. */
    val label: String,
    /** Never set up (no home screen saved yet): nothing worth copying. */
    val fresh: Boolean,
)

/** Finds the other Aevum app and copies its setup into this one. */
object SetupImport {
    private const val TAG = "AevumSetup"

    /**
     * The other Aevum app, if it is installed, signed like this one and able to hand its setup over.
     * Null for any failure: not installed, a build from before the copy existed, another key.
     */
    suspend fun find(context: Context): SetupSource? = withContext(Dispatchers.IO) {
        runCatching {
            val pm = context.packageManager
            val sibling = siblingPackage(context.packageName)
            val provider = pm.resolveContentProvider(SetupContract.authority(sibling), 0)
            if (provider == null || provider.packageName != sibling) return@runCatching null
            if (pm.checkSignatures(context.packageName, sibling) != PackageManager.SIGNATURE_MATCH) return@runCatching null
            val description = describe(context, sibling) ?: return@runCatching null
            val label = pm.getApplicationLabel(pm.getApplicationInfo(sibling, 0)).toString()
            SetupSource(sibling, label, description.getBoolean(SetupContract.KEY_FRESH))
        }.onFailure { Log.i(TAG, "no setup to copy", it) }.getOrNull()
    }

    /** How many widgets bound here copying [source] would remove; 0 if that cannot be told. */
    suspend fun widgetsLost(context: Context, env: Aevum, source: SetupSource): Int {
        val setup = read(context, source) ?: return 0
        return widgetsRemovedByCopy(context.packageName, env.home.layout.value, setup.home, env.feed.state.value, setup.feed)
    }

    /**
     * Copies [source]'s setup over this app's: the home screen and dock, folders, categories,
     * feeds, settings and usage, and the wallpaper when [source] set the one showing now.
     * Everything is read and checked before anything here changes. Null when done, otherwise what
     * went wrong, to show.
     */
    suspend fun copy(context: Context, env: Aevum, source: SetupSource): String? {
        val setup = read(context, source) ?: return "Couldn't read the setup of ${source.label}. Nothing here changed."
        val own = context.packageName
        // Once begun, finished: the sheet closing must not leave half a setup behind. Each store
        // saves its part atomically; the parts together are not, so copying again is always safe.
        return withContext(NonCancellable + Dispatchers.Main) {
            runCatching {
                env.home.update { setup.home.forCopyInto(own, it) }
                env.categories.update { setup.categories.withoutAppsOf(own) }
                env.feed.adopt(setup.feed ?: FeedState())
                env.usage.adopt(setup.usage, setup.launchLog)
                env.prefs.adopt(setup.prefs, DESIGN_PREF_KEYS)
                setup.wallpaper?.let { env.wallpaper.adopt(it, setup.wallpaperInfo) }
                Log.i(TAG, "copied the setup of ${source.packageName}")
                null
            }.getOrElse {
                Log.w(TAG, "could not finish copying the setup of ${source.packageName}", it)
                "Part of the setup couldn't be copied. Copying again is safe."
            }
        }
    }

    private class Setup(
        val home: HomeLayout,
        val categories: Categories,
        val feed: FeedState?,
        val launchLog: List<String>,
        val prefs: Bundle,
        val usage: Bundle,
        val wallpaper: ByteArray?,
        val wallpaperInfo: Bundle,
    )

    /** Everything [source] has to hand over, read now and decoded; null if any of it is unreadable. */
    private suspend fun read(context: Context, source: SetupSource): Setup? = withContext(Dispatchers.IO) {
        runCatching {
            val sibling = source.packageName
            val description = describe(context, sibling) ?: error("$sibling did not describe its setup")
            val files = description.getStringArrayList(SetupContract.KEY_FILES).orEmpty().toSet()
            fun bytes(name: String): ByteArray =
                context.contentResolver.openInputStream(SetupContract.fileUri(sibling, name))?.use { it.readBytes() }
                    ?: throw FileNotFoundException(name)
            fun text(name: String): String? = if (name in files) String(bytes(name)) else null
            Setup(
                home = HomeStore.decode(text(SetupContract.HOME) ?: error("$sibling has no home screen saved")),
                categories = text(SetupContract.CATEGORIES)?.let { CategoryStore.decode(it) } ?: Categories(),
                feed = text(SetupContract.FEED)?.let { FeedStore.decode(it) },
                launchLog = text(SetupContract.LAUNCH_LOG)?.lines().orEmpty(),
                prefs = description.getBundle(SetupContract.KEY_PREFS) ?: Bundle(),
                usage = description.getBundle(SetupContract.KEY_USAGE) ?: Bundle(),
                // Optional: the other app may let its copy go at any moment, and then there is none to take.
                wallpaper = if (SetupContract.WALLPAPER in files) runCatching { bytes(SetupContract.WALLPAPER) }.getOrNull() else null,
                wallpaperInfo = description.getBundle(SetupContract.KEY_WALLPAPER) ?: Bundle(),
            )
        }.onFailure { Log.w(TAG, "could not read the setup of ${source.packageName}", it) }.getOrNull()
    }

    private fun describe(context: Context, sibling: String): Bundle? =
        context.contentResolver.call(SetupContract.authority(sibling), SetupContract.METHOD_DESCRIBE, null, null)
            ?.takeIf { it.getInt(SetupContract.KEY_FORMAT) == SetupContract.FORMAT }
}
