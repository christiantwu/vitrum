package io.github.christiantwu.aevum.data

import android.content.pm.ShortcutInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ResolveInfo
import android.net.Uri
import android.net.VpnService
import android.provider.AlarmClock
import android.provider.MediaStore
import android.service.autofill.AutofillService
import android.view.inputmethod.InputMethod
import android.content.ComponentName
import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.pm.LauncherApps
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

enum class ProfileKind(val label: String) {
    Personal("Personal"),
    Work("Work"),
    Private("Private"),
    Clone("Clone"),
}

/**
 * One launchable activity. An app is always identified by component *and* profile: the same
 * package installed in the work profile or Private Space is a different entry.
 */
@Immutable
data class AppEntry(
    val component: ComponentName,
    val user: UserHandle,
    val userSerial: Long,
    val label: String,
    val profile: ProfileKind,
) {
    /** Stable across reboots; safe to persist. */
    val key: String = "${component.flattenToShortString()}#$userSerial"
}

class AppRepository(private val context: Context) {
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _apps = MutableStateFlow<List<AppEntry>>(emptyList())
    val apps: StateFlow<List<AppEntry>> = _apps

    /** Package name and profile serial of each uninstalled app, so its icons can leave the home screen. */
    private val _removed = MutableSharedFlow<Pair<String, Long>>(extraBufferCapacity = 32)
    val removed: SharedFlow<Pair<String, Long>> = _removed

    /**
     * Package name and profile serial of each app installed again or changed in place. An update
     * may bring new icon artwork, or a monochrome layer it lacked, and what was worked out from the
     * old one would otherwise go on dressing the new.
     */
    private val _changed = MutableSharedFlow<Pair<String, Long>>(extraBufferCapacity = 32)
    val changed: SharedFlow<Pair<String, Long>> = _changed

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String, user: UserHandle) {
            _removed.tryEmit(packageName to userManager.getSerialNumberForUser(user))
            refresh()
        }

        override fun onPackageAdded(packageName: String, user: UserHandle) = updated(listOf(packageName), user)
        override fun onPackageChanged(packageName: String, user: UserHandle) = updated(listOf(packageName), user)
        override fun onPackagesAvailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = updated(names.asList(), user)
        override fun onPackagesUnavailable(names: Array<out String>, user: UserHandle, replacing: Boolean) = refresh()
        override fun onPackagesSuspended(names: Array<out String>, user: UserHandle) = refresh()
        override fun onPackagesUnsuspended(names: Array<out String>, user: UserHandle) = refresh()
    }

    private fun updated(names: List<String>, user: UserHandle) {
        val serial = userManager.getSerialNumberForUser(user)
        for (name in names) _changed.tryEmit(name to serial)
        refresh()
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        refresh()
    }

    fun refresh() {
        scope.launch { _apps.value = load() }
    }

    private fun load(): List<AppEntry> =
        launcherApps.profiles
            .flatMap { user ->
                val kind = profileKind(user)
                val serial = userManager.getSerialNumberForUser(user)
                // A locked Private Space or a paused work profile throws or returns nothing.
                runCatching { launcherApps.getActivityList(null, user) }
                    .getOrDefault(emptyList())
                    .map { AppEntry(it.componentName, user, serial, it.label.toString(), kind) }
            }
            .filter { it.component.packageName != context.packageName }
            .sortedWith(compareBy({ it.label.lowercase() }, { it.userSerial }))

    /**
     * Each app's starting category, as (key, category name or null): see [AppClassifier]. Slow (it
     * asks which apps handle what, and may open APKs), so never on the main thread, and only for
     * apps that have not been sorted before.
     */
    fun classify(apps: List<AppEntry>): List<Pair<String, String?>> {
        if (apps.isEmpty()) return emptyList()
        val roles by lazy { roleIndex() }
        val byPackage = HashMap<Pair<String, Long>, String?>()
        return apps.map { entry ->
            val packageName = entry.component.packageName
            entry.key to byPackage.getOrPut(packageName to entry.userSerial) {
                // A well-known app needs nothing read from the phone.
                AppClassifier.known(packageName)?.label ?: run {
                    val info = runCatching { launcherApps.getApplicationInfo(packageName, 0, entry.user) }.getOrNull()
                    AppClassifier.classify(
                        AppFacts(
                            packageName = packageName,
                            label = entry.label,
                            declared = info?.let(::declaredCategory) ?: -1,
                            roles = roles[packageName].orEmpty(),
                            system = info != null && info.flags and ApplicationInfo.FLAG_SYSTEM != 0,
                        ),
                    )?.label
                }
            }
        }
    }

    /**
     * The category an app declares in its own manifest (`ApplicationInfo.CATEGORY_*`), or -1. Read
     * from the APK itself: the installed app's `category` also carries whatever its installer said
     * (Google Play files most apps under "productivity"), which is not the app's word.
     */
    @Suppress("DEPRECATION")
    private fun declaredCategory(installed: ApplicationInfo): Int {
        val own = runCatching { context.packageManager.getPackageArchiveInfo(installed.sourceDir, 0)?.applicationInfo }.getOrNull() ?: return -1
        return when {
            own.category != ApplicationInfo.CATEGORY_UNDEFINED -> own.category
            // Older games set only this flag.
            own.flags and ApplicationInfo.FLAG_IS_GAME != 0 -> ApplicationInfo.CATEGORY_GAME
            else -> -1
        }
    }

    /** Which apps do which jobs, asked of Android itself: who handles texting, email, maps, a VPN... */
    private fun roleIndex(): Map<String, Set<AppRole>> {
        val pm = context.packageManager
        val found = HashMap<String, MutableSet<AppRole>>()
        fun note(role: AppRole, infos: List<ResolveInfo>) = infos.forEach { info ->
            val pkg = info.activityInfo?.packageName ?: info.serviceInfo?.packageName ?: return@forEach
            found.getOrPut(pkg) { mutableSetOf() } += role
        }
        fun activities(role: AppRole, intent: Intent) = note(
            role,
            runCatching { pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())) }.getOrDefault(emptyList()),
        )
        fun services(role: AppRole, action: String) = note(
            role,
            runCatching { pm.queryIntentServices(Intent(action), PackageManager.ResolveInfoFlags.of(0)) }.getOrDefault(emptyList()),
        )
        fun main(role: AppRole, category: String) = activities(role, Intent(Intent.ACTION_MAIN).addCategory(category))
        main(AppRole.Browser, Intent.CATEGORY_APP_BROWSER)
        main(AppRole.Calculator, Intent.CATEGORY_APP_CALCULATOR)
        main(AppRole.Calendar, Intent.CATEGORY_APP_CALENDAR)
        main(AppRole.Contacts, Intent.CATEGORY_APP_CONTACTS)
        main(AppRole.Email, Intent.CATEGORY_APP_EMAIL)
        main(AppRole.Files, Intent.CATEGORY_APP_FILES)
        main(AppRole.Gallery, Intent.CATEGORY_APP_GALLERY)
        main(AppRole.Maps, Intent.CATEGORY_APP_MAPS)
        main(AppRole.AppStore, Intent.CATEGORY_APP_MARKET)
        main(AppRole.Texting, Intent.CATEGORY_APP_MESSAGING)
        main(AppRole.Music, Intent.CATEGORY_APP_MUSIC)
        main(AppRole.Weather, Intent.CATEGORY_APP_WEATHER)
        main(AppRole.Fitness, Intent.CATEGORY_APP_FITNESS)
        activities(AppRole.Texting, Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:")))
        activities(AppRole.Email, Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")))
        activities(AppRole.Dialer, Intent(Intent.ACTION_DIAL, Uri.parse("tel:")))
        activities(AppRole.Maps, Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=")))
        activities(AppRole.Camera, Intent(MediaStore.ACTION_IMAGE_CAPTURE))
        activities(AppRole.Clock, Intent(AlarmClock.ACTION_SET_ALARM))
        services(AppRole.Vpn, VpnService.SERVICE_INTERFACE)
        services(AppRole.Passwords, AutofillService.SERVICE_INTERFACE)
        services(AppRole.Keyboard, InputMethod.SERVICE_INTERFACE)
        return found
    }

    private fun profileKind(user: UserHandle): ProfileKind {
        if (user == Process.myUserHandle()) return ProfileKind.Personal
        if (Build.VERSION.SDK_INT >= 35) {
            val type = runCatching { launcherApps.getLauncherUserInfo(user)?.userType }.getOrNull()
            when (type) {
                "android.os.usertype.profile.PRIVATE" -> return ProfileKind.Private
                "android.os.usertype.profile.CLONE" -> return ProfileKind.Clone
                "android.os.usertype.profile.MANAGED" -> return ProfileKind.Work
            }
        }
        return ProfileKind.Work
    }

    fun activityInfo(entry: AppEntry): LauncherActivityInfo? =
        runCatching { launcherApps.getActivityList(entry.component.packageName, entry.user) }
            .getOrNull()
            ?.firstOrNull { it.componentName == entry.component }

    /**
     * The quick actions an app offers (its static and dynamic shortcuts), best first. Only the
     * default home app may read them, so this is empty until Aevum is the home app.
     */
    fun shortcuts(entry: AppEntry): List<ShortcutInfo> {
        if (!runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) return emptyList()
        val query = LauncherApps.ShortcutQuery()
            .setPackage(entry.component.packageName)
            .setActivity(entry.component)
            .setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_MANIFEST or LauncherApps.ShortcutQuery.FLAG_MATCH_DYNAMIC)
        val found = runCatching { launcherApps.getShortcuts(query, entry.user) }.getOrNull().orEmpty()
        return found
            .filter { it.isEnabled }
            // Static ones first, as the system's own launcher does, then by the app's own ranking.
            .sortedWith(compareBy<ShortcutInfo>({ if (it.isDeclaredInManifest) 0 else 1 }, { it.rank }))
            .take(4)
    }

    fun shortcutIcon(shortcut: ShortcutInfo, densityDpi: Int): android.graphics.drawable.Drawable? =
        runCatching { launcherApps.getShortcutIconDrawable(shortcut, densityDpi) }.getOrNull()

    fun startShortcut(shortcut: ShortcutInfo, sourceBounds: Rect?, options: Bundle?) {
        runCatching { launcherApps.startShortcut(shortcut, sourceBounds, options) }
    }

    fun showDetails(entry: AppEntry, sourceBounds: Rect?) {
        runCatching { launcherApps.startAppDetailsActivity(entry.component, entry.user, sourceBounds, null) }
    }

    fun launch(entry: AppEntry, sourceBounds: Rect?, options: Bundle?) {
        runCatching { launcherApps.startMainActivity(entry.component, entry.user, sourceBounds, options) }
    }
}
