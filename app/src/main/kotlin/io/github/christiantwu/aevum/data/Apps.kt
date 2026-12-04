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
import android.os.SystemClock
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap

enum class ProfileKind(val label: String) {
    Personal("Personal"),
    Work("Work"),
    Private("Private"),
    Clone("Clone"),
}

/**
 * One launchable activity. An app is always identified by component *and* profile: the same
 * package installed in the work profile or Private Space is a different entry.
 *
 * A pinned shortcut (a website a browser was asked to add to the home screen) is an entry too, so
 * it is drawn, dragged and filed as an app is: [pinned] is its id, [component] the app that
 * published it. It is on the home screen only, never in the list of apps.
 */
@Immutable
data class AppEntry(
    val component: ComponentName,
    val user: UserHandle,
    val userSerial: Long,
    val label: String,
    val profile: ProfileKind,
    val pinned: String? = null,
) {
    /** Stable across reboots; safe to persist. */
    val key: String =
        if (pinned == null) "${component.flattenToShortString()}#$userSerial" else pinnedKey(component.packageName, pinned, userSerial)
}

/**
 * The shortcuts pinned to this home app, and the profiles ([knownSerials]) whose shortcuts could be
 * read: one missing from a profile that is not among them may only be locked away. [settling] are
 * the apps (package and profile serial) installed or changed only just now: Android gives an app's
 * shortcuts back from a backup when it sees the app arrive, in its own time, so one of theirs
 * missing may only not be back yet.
 */
data class PinnedShortcuts(
    val entries: List<AppEntry> = emptyList(),
    val knownSerials: Set<Long> = emptySet(),
    val settling: Set<Pair<String, Long>> = emptySet(),
)

/**
 * How long an app counts as [PinnedShortcuts.settling]. Android tells this app and restores the
 * shortcuts on separate paths with no order between them, which can fall far apart while a new
 * phone is installing all its apps at once; a shortcut that does not come back stays an empty cell
 * no longer than this.
 */
private const val SETTLE_MS = 60_000L

/**
 * Another app's request to pin [info], read once and kept: [request] is needed again only to agree
 * to it. [preview] is what it would be on the home screen.
 */
class PendingPin(val request: LauncherApps.PinItemRequest, val info: ShortcutInfo, val preview: AppEntry)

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

    private val _pinned = MutableStateFlow(PinnedShortcuts())
    val pinned: StateFlow<PinnedShortcuts> = _pinned

    /** Android's record of each pinned shortcut, by [AppEntry.key]: what its icon is asked for with. */
    @Volatile private var pinnedInfos: Map<String, ShortcutInfo> = emptyMap()

    /** When each app (package and profile serial) was last installed or changed, by the uptime clock: see [PinnedShortcuts.settling]. */
    private val arrived = ConcurrentHashMap<Pair<String, Long>, Long>()

    /**
     * Everything that reads the pinned shortcuts or gives them back, one at a time and in order. A
     * reading begun before a shortcut was pinned and finished after would otherwise say the new one
     * is gone. Agreeing to a new one is not on it, only the reading after: the request it answers
     * may be another app's, which may never return.
     */
    private val pins = Dispatchers.IO.limitedParallelism(1)

    /**
     * Calls on a pin request. Any app can make one up and send it here, and every call on it goes
     * to whichever app made it. Reading a request and agreeing to one wait apart: an app that sends
     * requests that never answer can use up the reads, but not the answer to a request the user is
     * looking at, which only a tap can ask for.
     */
    private val reader = UntrustedCalls(timeoutMs = 3_000, maxWaiting = 16)
    private val answerer = UntrustedCalls(timeoutMs = 3_000, maxWaiting = 4)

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

        // Told of every app's shortcuts, most of them quick actions that are not pinned anywhere.
        // Only an app with something pinned here, now or before, can have changed what the home
        // screen shows; a shortcut is marked pinned only if it is pinned to this home app. One
        // newly pinned counts: given back from a backup after its app arrived, or agreed to after
        // the answer was given up on.
        override fun onShortcutsChanged(packageName: String, shortcuts: List<ShortcutInfo>, user: UserHandle) {
            val serial = userManager.getSerialNumberForUser(user)
            val known = _pinned.value.entries.any { it.component.packageName == packageName && it.userSerial == serial }
            if (!known && shortcuts.none { it.isPinned }) return
            // Its name or picture may be new.
            _changed.tryEmit(packageName to serial)
            refreshPinned()
        }
    }

    private fun updated(names: List<String>, user: UserHandle) {
        val serial = userManager.getSerialNumberForUser(user)
        val now = SystemClock.uptimeMillis()
        for (name in names) {
            _changed.tryEmit(name to serial)
            arrived[name to serial] = now
        }
        refresh()
        // Read again once they have settled (a little after, so it is past for certain), so their
        // shortcuts are judged then, whether or not anything else about them changes.
        scope.launch {
            delay(SETTLE_MS + 1_000)
            refreshPinned()
        }
    }

    init {
        launcherApps.registerCallback(callback, Handler(Looper.getMainLooper()))
        refresh()
    }

    fun refresh() {
        scope.launch { _apps.value = load() }
        refreshPinned()
    }

    fun refreshPinned() {
        scope.launch(pins) { loadPinned() }
    }

    /**
     * Reads the shortcuts pinned here. Only the default home app may: until Aevum is, nothing is
     * known, which is not the same as nothing being pinned.
     */
    private fun loadPinned() {
        if (!runCatching { launcherApps.hasShortcutHostPermission() }.getOrDefault(false)) {
            _pinned.value = PinnedShortcuts()
            return
        }
        val infos = HashMap<String, ShortcutInfo>()
        val entries = ArrayList<AppEntry>()
        val known = HashSet<Long>()
        val query = LauncherApps.ShortcutQuery().setQueryFlags(LauncherApps.ShortcutQuery.FLAG_MATCH_PINNED)
        for (user in launcherApps.profiles) {
            // A locked Private Space or a paused work profile throws, or answers with nothing.
            val readable = runCatching { userManager.isUserUnlocked(user) && !userManager.isQuietModeEnabled(user) }.getOrDefault(false)
            if (!readable) continue
            val found = runCatching { launcherApps.getShortcuts(query, user) }.getOrNull() ?: continue
            val serial = userManager.getSerialNumberForUser(user)
            val kind = profileKind(user)
            known += serial
            for (info in found) {
                val entry = pinnedEntry(info, serial, kind)
                infos[entry.key] = info
                entries += entry
            }
        }
        pinnedInfos = infos
        val now = SystemClock.uptimeMillis()
        arrived.values.removeIf { now - it >= SETTLE_MS }
        _pinned.value = PinnedShortcuts(entries, known, arrived.keys.toSet())
    }

    private fun pinnedEntry(info: ShortcutInfo, serial: Long, kind: ProfileKind) = AppEntry(
        // The activity it belongs to where its app says; the package is all that is relied on.
        component = info.activity ?: ComponentName(info.`package`, ""),
        user = info.userHandle,
        userSerial = serial,
        label = (info.shortLabel ?: info.longLabel ?: "").toString(),
        profile = kind,
        pinned = info.id,
    )

    /**
     * What another app is asking to have pinned, if [intent] is such a request and it is a
     * shortcut; null if not, or if it could not be read. The request is read once, here: any app
     * can make one up, and each look at it is a call into whoever made it.
     */
    suspend fun pinRequest(intent: Intent): PendingPin? = reader.call {
        val request = launcherApps.getPinItemRequest(intent) ?: return@call null
        if (request.requestType != LauncherApps.PinItemRequest.REQUEST_TYPE_SHORTCUT || !request.isValid) return@call null
        val info = request.shortcutInfo ?: return@call null
        // Read here too, so a made-up shortcut missing its package or id fails here, not later.
        // Android keeps a shortcut's activity in its own app; one claiming another app's, or none
        // at all, is made up, and would be shown and keyed as one app and drawn as another.
        val packageName: String? = info.`package`
        val preview = pinnedPreview(info).takeIf { it.pinned != null && it.component.packageName == packageName } ?: return@call null
        // And only from an app that is installed in that profile, as any app that can ask is. A
        // made-up request can name anything at any length, and the name is kept while its icon is drawn.
        if (packageName == null || !isInstalled(packageName, userManager.getSerialNumberForUser(info.userHandle))) return@call null
        PendingPin(request, info, preview)
    }

    /**
     * So many requests are still unanswered (another app sending ones that never answer) that no
     * more are read until one is: a request could not be read for that, not for being wrong.
     */
    val pinRequestsJammed: Boolean get() = reader.full

    /** What a shortcut another app wants pinned would be on the home screen, before anything is agreed to. */
    private fun pinnedPreview(info: ShortcutInfo): AppEntry {
        val serial = userManager.getSerialNumberForUser(info.userHandle)
        return pinnedEntry(info, serial, profileKind(info.userHandle))
    }

    /**
     * Agrees to [pin]: Android pins the shortcut to this home app. Returns it as it now is, or
     * null if Android would not (the request was answered already, or its app is gone), or if no
     * answer came in time, which is taken as a no.
     */
    suspend fun acceptPin(pin: PendingPin): AppEntry? {
        if (answerer.call { pin.request.accept() } != true) return null
        return withContext(pins) {
            loadPinned()
            _pinned.value.entries.firstOrNull { it.key == pin.preview.key }
        }
    }

    /**
     * Gives back shortcuts that left the home screen. [keep] is, for each app and profile that lost
     * one, the ids still there (see [pinsToKeep]).
     */
    suspend fun unpin(keep: Map<Pair<String, Long>, List<String>>) {
        if (keep.isEmpty()) return
        withContext(pins) {
            for ((owner, ids) in keep) {
                val (packageName, serial) = owner
                val user = userManager.getUserForSerialNumber(serial) ?: continue
                runCatching { launcherApps.pinShortcuts(packageName, ids, user) }
            }
            loadPinned()
        }
    }

    /** Whether [packageName] is installed in the profile [userSerial]; false when that cannot be told. */
    fun isInstalled(packageName: String, userSerial: Long): Boolean {
        val user = userManager.getUserForSerialNumber(userSerial) ?: return false
        return runCatching { launcherApps.getApplicationInfo(packageName, 0, user) != null }.getOrDefault(false)
    }

    /** What the user knows the app [packageName] as, in [user]'s profile. */
    fun appLabel(packageName: String, user: UserHandle): String? = runCatching {
        launcherApps.getApplicationInfo(packageName, 0, user)?.loadLabel(context.packageManager)?.toString()
    }.getOrNull()?.takeIf { it.isNotBlank() }

    /** An entry's own artwork: an app's icon, or a pinned shortcut's picture. */
    fun icon(entry: AppEntry, densityDpi: Int): android.graphics.drawable.Drawable? =
        if (entry.pinned == null) {
            activityInfo(entry)?.getIcon(densityDpi)
        } else {
            pinnedInfos[entry.key]?.let { shortcutIcon(it, densityDpi) }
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
        // A pinned shortcut is one action already; the app's other actions are not its own.
        if (entry.pinned != null) return emptyList()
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

    /** Opens an app, or a pinned shortcut. False if Android would not: a shortcut its app has withdrawn. */
    fun launch(entry: AppEntry, sourceBounds: Rect?, options: Bundle?): Boolean = runCatching {
        if (entry.pinned == null) {
            launcherApps.startMainActivity(entry.component, entry.user, sourceBounds, options)
        } else {
            launcherApps.startShortcut(entry.component.packageName, entry.pinned, sourceBounds, options, entry.user)
        }
    }.isSuccess
}
