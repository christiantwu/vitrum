package io.github.christiantwu.aevum.data

import android.Manifest
import android.app.SearchManager
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ShortcutInfo
import android.net.Uri
import android.os.Environment
import android.provider.CalendarContract
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import android.text.format.DateFormat
import androidx.compose.runtime.Immutable
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import java.text.DecimalFormatSymbols
import java.text.Normalizer
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.pow

@Immutable
data class CalcResult(val expression: String, val formatted: String, val copyValue: String)

@Immutable
data class ContactHit(
    val id: Long,
    val lookupKey: String,
    val name: String,
    val phone: String?,
    val email: String?,
    val photoUri: String?,
)

@Immutable
data class FileHit(
    val id: Long,
    val name: String,
    val mimeType: String,
    val sizeBytes: Long,
    val folder: String,
    val contentUri: Uri,
    val kindBadge: String,
)

@Immutable
data class CalendarHit(
    val id: Long,
    val title: String,
    val startMillis: Long,
    val endMillis: Long,
    val timeLabel: String,
    val location: String?,
)

@Immutable
data class ShortcutHit(
    val shortcut: ShortcutInfo,
    val label: String,
    val app: AppEntry,
)

@Immutable
data class SettingHit(
    val id: String,
    val title: String,
    val subtitle: String,
    val action: String,
    val keywords: List<String>,
)

@Immutable
sealed interface QuickActionHit {
    data class OpenUrl(val display: String, val url: String) : QuickActionHit
    data class CallOrText(val number: String) : QuickActionHit
    data class WebSearch(val query: String) : QuickActionHit
}

@Immutable
data class SpotlightResults(
    val calculator: CalcResult? = null,
    val shortcuts: List<ShortcutHit> = emptyList(),
    val contacts: List<ContactHit> = emptyList(),
    val files: List<FileHit> = emptyList(),
    val calendar: List<CalendarHit> = emptyList(),
    val settings: List<SettingHit> = emptyList(),
    val quickActions: List<QuickActionHit> = emptyList(),
) {
    val isEmpty: Boolean
        get() = calculator == null && shortcuts.isEmpty() && contacts.isEmpty() &&
            files.isEmpty() && calendar.isEmpty() && settings.isEmpty() && quickActions.isEmpty()

    /** Anything found on the phone itself, as opposed to only the offer to search the web. */
    val foundOnPhone: Boolean
        get() = calculator != null || shortcuts.isNotEmpty() || contacts.isNotEmpty() || files.isNotEmpty() ||
            calendar.isNotEmpty() || settings.isNotEmpty() || quickActions.any { it !is QuickActionHit.WebSearch }
}

data class SpotlightPermissions(
    val contacts: Boolean,
    val allFiles: Boolean,
    val media: Boolean,
    val calendar: Boolean,
) {
    fun has(source: SearchSource): Boolean = when (source) {
        SearchSource.Contacts -> contacts
        SearchSource.Media -> media || allFiles
        SearchSource.AllFiles -> allFiles
        SearchSource.Calendar -> calendar
    }
}

/** What search can look through beyond apps, each behind a permission the user grants or not. */
enum class SearchSource(val label: String, val permissions: Array<String>) {
    Contacts("Contacts", arrayOf(Manifest.permission.READ_CONTACTS)),
    Media(
        "Photos & media",
        arrayOf(
            Manifest.permission.READ_MEDIA_IMAGES,
            Manifest.permission.READ_MEDIA_VIDEO,
            Manifest.permission.READ_MEDIA_AUDIO,
            Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED,
        ),
    ),
    /** Documents and everything else in storage: a special access, granted in Settings. */
    AllFiles("All files", emptyArray()),
    Calendar("Calendar", arrayOf(Manifest.permission.READ_CALENDAR)),
}

/**
 * On-device universal Spotlight search engine: searches contacts, files (MediaStore + all files
 * when granted), calendar events, app shortcuts, system settings, calculator math, and quick web /
 * phone actions. All I/O runs off the main thread and degrades gracefully when permissions are off.
 */
class SpotlightEngine(private val context: Context, private val repo: AppRepository) {
    @Volatile private var cachedShortcuts: List<ShortcutHit> = emptyList()
    @Volatile private var cachedAppsSignature: Int = 0

    fun permissions(): SpotlightPermissions = SpotlightPermissions(
        contacts = has(Manifest.permission.READ_CONTACTS),
        allFiles = runCatching { Environment.isExternalStorageManager() }.getOrDefault(false),
        media = has(Manifest.permission.READ_MEDIA_IMAGES) ||
            has(Manifest.permission.READ_MEDIA_VIDEO) ||
            has(Manifest.permission.READ_MEDIA_AUDIO) ||
            // "Select photos" on Android 14 and later: only those, but the user has answered.
            has(Manifest.permission.READ_MEDIA_VISUAL_USER_SELECTED),
        calendar = has(Manifest.permission.READ_CALENDAR),
    )

    private fun has(permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    suspend fun search(query: String, apps: List<AppEntry>): SpotlightResults = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return@withContext SpotlightResults()

        val calc = SpotlightCalculator.evaluate(trimmed, DecimalFormatSymbols.getInstance().decimalSeparator)
        val settings = SpotlightSettings.search(trimmed).take(5)
        val quick = SpotlightQuickActions.forQuery(trimmed)
        val perms = permissions()

        coroutineScope {
            val contactsDef = async { if (perms.contacts && trimmed.length >= 2) searchContacts(trimmed) else emptyList() }
            val filesDef = async { if (trimmed.length >= 2) searchFiles(trimmed, perms) else emptyList() }
            val calendarDef = async { if (perms.calendar && trimmed.length >= 2) searchCalendar(trimmed) else emptyList() }
            val shortcutsDef = async { if (trimmed.length >= 2) searchShortcuts(trimmed, apps) else emptyList() }

            SpotlightResults(
                calculator = calc,
                shortcuts = shortcutsDef.await(),
                contacts = contactsDef.await(),
                files = filesDef.await(),
                calendar = calendarDef.await(),
                settings = settings,
                quickActions = quick,
            )
        }
    }

    private fun searchShortcuts(query: String, apps: List<AppEntry>): List<ShortcutHit> {
        val sig = apps.size * 31 + (apps.firstOrNull()?.key?.hashCode() ?: 0) + (apps.lastOrNull()?.key?.hashCode() ?: 0)
        val all = if (sig == cachedAppsSignature && cachedShortcuts.isNotEmpty()) {
            cachedShortcuts
        } else {
            val fresh = apps.filter { it.profile != ProfileKind.Private }.flatMap { app ->
                repo.shortcuts(app).mapNotNull { sc ->
                    val label = (sc.longLabel ?: sc.shortLabel)?.toString()?.trim().orEmpty()
                    if (label.isEmpty()) null else ShortcutHit(sc, label, app)
                }
            }
            cachedShortcuts = fresh
            cachedAppsSignature = sig
            fresh
        }
        val q = query.lowercase(Locale.getDefault())
        return all
            .mapNotNull { hit ->
                val l = hit.label.lowercase(Locale.getDefault())
                val appL = hit.app.label.lowercase(Locale.getDefault())
                val tier = when {
                    l.startsWith(q) -> 0
                    l.split(' ', '-', '.').any { it.startsWith(q) } -> 1
                    l.contains(q) -> 2
                    appL.startsWith(q) -> 3
                    else -> return@mapNotNull null
                }
                hit to tier
            }
            .sortedBy { it.second }
            .distinctBy { "${it.first.app.key}/${it.first.shortcut.id}" }
            .take(5)
            .map { it.first }
    }

    /**
     * Contacts matching [query], best first: Android matches on more than the name (nicknames,
     * emails, companies, numbers), so whose name itself matches, and how, decides the order, and
     * starred contacts only break ties within that ([ContactRanking]).
     */
    private fun searchContacts(query: String): List<ContactHit> = runCatching {
        val uri = Uri.withAppendedPath(ContactsContract.Contacts.CONTENT_FILTER_URI, Uri.encode(query))
        val projection = arrayOf(
            ContactsContract.Contacts._ID,
            ContactsContract.Contacts.LOOKUP_KEY,
            ContactsContract.Contacts.DISPLAY_NAME_PRIMARY,
            ContactsContract.Contacts.PHOTO_THUMBNAIL_URI,
            ContactsContract.Contacts.HAS_PHONE_NUMBER,
            ContactsContract.Contacts.STARRED,
        )
        class Found(val id: Long, val lookup: String, val name: String, val photo: String?, val hasPhone: Boolean, val starred: Boolean)
        val found = ArrayList<Found>()
        // The phonebook's own order (case- and accent-aware, pinyin for Chinese), not byte order.
        context.contentResolver.query(uri, projection, null, null, "${ContactsContract.Contacts.SORT_KEY_PRIMARY} ASC")?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts._ID)
            val lookupIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.LOOKUP_KEY)
            val nameIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.DISPLAY_NAME_PRIMARY)
            val photoIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.PHOTO_THUMBNAIL_URI)
            val hasPhoneIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.HAS_PHONE_NUMBER)
            val starredIdx = c.getColumnIndexOrThrow(ContactsContract.Contacts.STARRED)
            // Every match is ranked (a good name match can sort late); the numbers and addresses
            // are looked up for the few shown only.
            while (c.moveToNext()) {
                val name = c.getString(nameIdx)?.trim().orEmpty()
                if (name.isEmpty()) continue
                found += Found(
                    id = c.getLong(idIdx),
                    lookup = c.getString(lookupIdx).orEmpty(),
                    name = name,
                    photo = c.getString(photoIdx),
                    hasPhone = c.getInt(hasPhoneIdx) > 0,
                    starred = c.getInt(starredIdx) > 0,
                )
            }
        }
        ContactRanking.best(query, found, CONTACTS_SHOWN, name = { it.name }, starred = { it.starred })
            .map { f ->
                val phone = if (f.hasPhone) primaryPhone(f.id) else null
                val email = if (phone == null) primaryEmail(f.id) else null
                ContactHit(f.id, f.lookup, f.name, phone, email, f.photo)
            }
    }.getOrDefault(emptyList())

    private fun primaryPhone(contactId: Long): String? = runCatching {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            "${ContactsContract.CommonDataKinds.Phone.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            "${ContactsContract.CommonDataKinds.Phone.IS_SUPER_PRIMARY} DESC, ${ContactsContract.CommonDataKinds.Phone.IS_PRIMARY} DESC",
        )?.use { c -> if (c.moveToFirst()) c.getString(0)?.trim() else null }
    }.getOrNull()

    private fun primaryEmail(contactId: Long): String? = runCatching {
        context.contentResolver.query(
            ContactsContract.CommonDataKinds.Email.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS),
            "${ContactsContract.CommonDataKinds.Email.CONTACT_ID} = ?",
            arrayOf(contactId.toString()),
            "${ContactsContract.CommonDataKinds.Email.IS_PRIMARY} DESC",
        )?.use { c -> if (c.moveToFirst()) c.getString(0)?.trim() else null }
    }.getOrNull()

    private fun searchFiles(query: String, perms: SpotlightPermissions): List<FileHit> = runCatching {
        val results = ArrayList<FileHit>(8)
        val seenNames = HashSet<String>()
        val contentUri = MediaStore.Files.getContentUri("external")
        val projection = arrayOf(
            MediaStore.Files.FileColumns._ID,
            MediaStore.Files.FileColumns.DISPLAY_NAME,
            MediaStore.Files.FileColumns.MIME_TYPE,
            MediaStore.Files.FileColumns.SIZE,
            MediaStore.Files.FileColumns.RELATIVE_PATH,
        )
        val selection = "${MediaStore.Files.FileColumns.DISPLAY_NAME} LIKE ? AND ${MediaStore.Files.FileColumns.SIZE} > 0"
        val args = arrayOf("%${query.replace("%", "").replace("_", "")}%")
        val sort = "${MediaStore.Files.FileColumns.DATE_MODIFIED} DESC"
        context.contentResolver.query(contentUri, projection, selection, args, sort)?.use { c ->
            val idIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns._ID)
            val nameIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.DISPLAY_NAME)
            val mimeIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.MIME_TYPE)
            val sizeIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.SIZE)
            val relIdx = c.getColumnIndexOrThrow(MediaStore.Files.FileColumns.RELATIVE_PATH)
            while (c.moveToNext() && results.size < 8) {
                val id = c.getLong(idIdx)
                val name = c.getString(nameIdx)?.trim().orEmpty()
                if (name.isEmpty() || name.startsWith(".")) continue
                val rel = c.getString(relIdx)?.trim('/')?.ifEmpty { "Storage" } ?: "Storage"
                if (!seenNames.add("$rel/$name")) continue
                val mime = c.getString(mimeIdx) ?: guessMime(name)
                val size = c.getLong(sizeIdx)
                val itemUri = ContentUris.withAppendedId(contentUri, id)
                results.add(FileHit(id, name, mime, size, rel, itemUri, fileKindLabel(mime, name)))
            }
        }
        // If All Files Access is granted and MediaStore missed freshly created/unindexed files in
        // Downloads or Documents, scan those top-level user directories quickly as a supplement.
        if (perms.allFiles && results.size < 6) {
            val q = query.lowercase(Locale.getDefault())
            val dirs = listOf(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
            )
            dirs.forEach { dir ->
                if (results.size >= 8 || !dir.isDirectory) return@forEach
                dir.listFiles()
                    ?.asSequence()
                    ?.filter { it.isFile && !it.name.startsWith(".") && it.name.lowercase(Locale.getDefault()).contains(q) }
                    ?.sortedByDescending { it.lastModified() }
                    ?.forEach { file ->
                        if (results.size >= 8) return@forEach
                        val rel = dir.name
                        if (!seenNames.add("$rel/${file.name}")) return@forEach
                        val mime = guessMime(file.name)
                        results.add(
                            FileHit(
                                id = file.absolutePath.hashCode().toLong(),
                                name = file.name,
                                mimeType = mime,
                                sizeBytes = file.length(),
                                folder = rel,
                                contentUri = Uri.fromFile(file),
                                kindBadge = fileKindLabel(mime, file.name),
                            ),
                        )
                    }
            }
        }
        results
    }.getOrDefault(emptyList())

    /**
     * Calendar events matching [query], one row per event at its next time (or, if it is over,
     * its last time this past week). Searches occurrences, so a weekly meeting made months ago is
     * found at this week's date.
     */
    private fun searchCalendar(query: String): List<CalendarHit> = runCatching {
        val now = System.currentTimeMillis()
        val day = 24L * 60 * 60 * 1000
        val uri = CalendarContract.Instances.CONTENT_SEARCH_URI.buildUpon()
            .appendPath((now - 7 * day).toString())
            .appendPath((now + 366 * day).toString())
            .appendPath(query)
            .build()
        val projection = arrayOf(
            CalendarContract.Instances.EVENT_ID,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.EVENT_LOCATION,
        )
        val upcoming = LinkedHashMap<Long, CalendarHit>()
        val past = LinkedHashMap<Long, CalendarHit>()
        val dateFmt = DateFormat.getMediumDateFormat(context)
        val timeFmt = DateFormat.getTimeFormat(context)
        context.contentResolver.query(uri, projection, null, null, "${CalendarContract.Instances.BEGIN} ASC")?.use { c ->
            while (c.moveToNext() && upcoming.size < 4) {
                val title = c.getString(1)?.trim().orEmpty()
                if (title.isEmpty()) continue
                val id = c.getLong(0)
                val begin = c.getLong(2)
                val date = Date(begin)
                val hit = CalendarHit(
                    id = id,
                    title = title,
                    startMillis = begin,
                    endMillis = c.getLong(3),
                    timeLabel = "${dateFmt.format(date)} · ${timeFmt.format(date)}",
                    location = c.getString(4)?.trim()?.takeIf { it.isNotEmpty() },
                )
                // Ascending: the first upcoming time of each event is its next; past ones keep the latest.
                if (begin >= now) upcoming.putIfAbsent(id, hit) else past[id] = hit
            }
        }
        (upcoming.values + past.values.filter { it.id !in upcoming }.reversed()).take(4)
    }.getOrDefault(emptyList())

    // -----------------------------------------------------------------------------------------
    // Actions
    // -----------------------------------------------------------------------------------------

    fun openContact(hit: ContactHit) {
        val uri = ContactsContract.Contacts.getLookupUri(hit.id, hit.lookupKey)
            ?: ContentUris.withAppendedId(ContactsContract.Contacts.CONTENT_URI, hit.id)
        startExternal(Intent(Intent.ACTION_VIEW, uri))
    }

    fun dial(number: String) {
        startExternal(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number, null)))
    }

    fun message(number: String) {
        startExternal(Intent(Intent.ACTION_SENDTO, Uri.fromParts("smsto", number, null)))
    }

    fun openFile(hit: FileHit) {
        // Avoid FileUriExposedException on raw file:// URIs by falling back to Downloads/Storage manager.
        if (hit.contentUri.scheme == "file") {
            val f = File(hit.contentUri.path ?: return)
            val byMedia = resolveMediaUri(f)
            if (byMedia != null) {
                launchFileUri(byMedia, hit.mimeType)
                return
            }
            startExternal(Intent(Intent.ACTION_VIEW).setType("vnd.android.document/directory"))
            return
        }
        launchFileUri(hit.contentUri, hit.mimeType)
    }

    private fun launchFileUri(uri: Uri, mimeType: String) {
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, mimeType)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!runCatching { context.startActivity(intent) }.isSuccess) {
            val fallback = Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "*/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(fallback) }
        }
    }

    private fun resolveMediaUri(file: File): Uri? = runCatching {
        val uri = MediaStore.Files.getContentUri("external")
        context.contentResolver.query(
            uri,
            arrayOf(MediaStore.Files.FileColumns._ID),
            "${MediaStore.Files.FileColumns.DISPLAY_NAME} = ? AND ${MediaStore.Files.FileColumns.SIZE} = ?",
            arrayOf(file.name, file.length().toString()),
            null,
        )?.use { c -> if (c.moveToFirst()) ContentUris.withAppendedId(uri, c.getLong(0)) else null }
    }.getOrNull()

    fun openCalendarEvent(hit: CalendarHit) {
        val uri = ContentUris.withAppendedId(CalendarContract.Events.CONTENT_URI, hit.id)
        startExternal(
            Intent(Intent.ACTION_VIEW, uri)
                .putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, hit.startMillis)
                .putExtra(CalendarContract.EXTRA_EVENT_END_TIME, hit.endMillis),
        )
    }

    fun openSetting(hit: SettingHit) {
        if (!startExternal(Intent(hit.action))) {
            startExternal(Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun openAllFilesPermissionSettings() {
        val appUri = Uri.parse("package:${context.packageName}")
        if (!startExternal(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, appUri))) {
            startExternal(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
        }
    }

    /** Aevum's own page in Settings, where a permission Android no longer asks about can be changed. */
    fun openAppPermissionSettings() {
        startExternal(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
    }

    fun openUrl(url: String) {
        startExternal(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
    }

    /** The default browser's package, if there is one (not the "choose an app" screen). */
    private fun defaultBrowser(): String? = runCatching {
        val probe = Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com")).addCategory(Intent.CATEGORY_BROWSABLE)
        context.packageManager.resolveActivity(probe, PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong()))
            ?.activityInfo?.packageName?.takeIf { it != "android" }
    }.getOrNull()

    /** The name of the browser a web search opens in, for the search row; null if none is set. */
    val webSearchApp: String? by lazy {
        defaultBrowser()?.let { pkg ->
            runCatching { context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrNull()
        }
    }

    /**
     * Searches the web in the default browser, with the search engine chosen there. A browser that
     * does not take searches gets a DuckDuckGo page instead.
     */
    fun searchWeb(query: String) {
        val browser = defaultBrowser()
        val asked = browser != null && startExternal(
            Intent(Intent.ACTION_WEB_SEARCH).setPackage(browser).putExtra(SearchManager.QUERY, query),
        )
        if (!asked) openUrl("https://duckduckgo.com/?q=${Uri.encode(query)}")
    }

    fun copyToClipboard(label: String, text: String) {
        val cm = context.getSystemService(ClipboardManager::class.java) ?: return
        cm.setPrimaryClip(ClipData.newPlainText(label, text))
    }

    private fun startExternal(intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}

// ---------------------------------------------------------------------------------------------
// Pure-Kotlin helpers (unit-tested in SpotlightTest.kt)
// ---------------------------------------------------------------------------------------------

/** How many contacts search shows. */
private const val CONTACTS_SHOWN = 6

/**
 * Orders contacts for a query by how their name matches it: the name starts with it, then a word
 * in the name does, then the name holds it anywhere, then everything Android matched on something
 * other than the name (a nickname, an email, a company, a number). Starred contacts come first
 * within each of those; otherwise the order given (A to Z) is kept.
 */
internal object ContactRanking {
    /** Lower case, accents and other marks dropped, as Android compares names when it searches. */
    fun normalize(text: String): String =
        Normalizer.normalize(text, Normalizer.Form.NFD).replace(MARKS, "").lowercase(Locale.ROOT)

    /** The words of [text], split at anything that is not a letter or a digit ("O'Brien" is o, brien). */
    fun words(text: String): List<String> = normalize(text).split(NOT_WORD).filter { it.isNotEmpty() }

    /**
     * 0: the name's first word starts with the query's first word and every query word starts a
     * word of the name; 1: every query word starts some word of the name, in any order; 2: the
     * name holds the query somewhere (letters and digits only, so "obrien" finds O'Brien); 3:
     * Android matched it on something other than the name.
     */
    fun tier(query: String, name: String): Int {
        val q = words(query)
        if (q.isEmpty()) return 3
        val n = words(name)
        val each = q.all { token -> n.any { it.startsWith(token) } }
        return when {
            each && n.firstOrNull()?.startsWith(q.first()) == true -> 0
            each -> 1
            q.joinToString("") in n.joinToString("") -> 2
            else -> 3
        }
    }

    fun <T> best(query: String, contacts: List<T>, limit: Int, name: (T) -> String, starred: (T) -> Boolean): List<T> =
        contacts.mapIndexed { index, contact -> Triple(tier(query, name(contact)), index, contact) }
            .sortedWith(compareBy({ it.first }, { if (starred(it.third)) 0 else 1 }, { it.second }))
            .take(limit)
            .map { it.third }

    private val MARKS = Regex("\\p{Mn}+")
    private val NOT_WORD = Regex("[^\\p{L}\\p{Nd}]+")
}

internal fun guessMime(name: String): String = when (name.substringAfterLast('.', "").lowercase(Locale.ROOT)) {
    "pdf" -> "application/pdf"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "heic" -> "image/heic"
    "mp4", "mkv", "webm", "mov" -> "video/*"
    "mp3", "m4a", "flac", "ogg", "wav", "opus" -> "audio/*"
    "txt", "md", "log", "csv" -> "text/plain"
    "html", "htm" -> "text/html"
    "json" -> "application/json"
    "zip", "tar", "gz", "7z" -> "application/zip"
    "apk" -> "application/vnd.android.package-archive"
    "doc", "docx" -> "application/msword"
    "xls", "xlsx" -> "application/vnd.ms-excel"
    "ppt", "pptx" -> "application/vnd.ms-powerpoint"
    else -> "*/*"
}

internal fun fileKindLabel(mimeType: String?, name: String): String {
    val ext = name.substringAfterLast('.', "").uppercase(Locale.ROOT)
    val mime = mimeType.orEmpty().lowercase(Locale.ROOT)
    return when {
        mime == "application/pdf" || ext == "PDF" -> "PDF"
        mime.startsWith("image/") -> "IMG"
        mime.startsWith("video/") -> "VID"
        mime.startsWith("audio/") -> "AUD"
        ext in setOf("ZIP", "7Z", "TAR", "GZ", "RAR") -> "ZIP"
        ext == "APK" -> "APK"
        ext in setOf("DOC", "DOCX", "TXT", "MD", "RTF", "ODT") || mime.startsWith("text/") -> "DOC"
        ext in setOf("XLS", "XLSX", "CSV") -> "XLS"
        ext.length in 2..4 -> ext
        else -> "FILE"
    }
}

internal fun formatFileSize(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    else -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
}

/**
 * Safe recursive-descent arithmetic evaluator for Spotlight math (e.g., `24 * 18`, `(150 + 45) / 3`,
 * `20% of 85`, `2^10`). Returns null for plain numbers or non-math text.
 */
object SpotlightCalculator {
    private val percentOfRegex = Regex("""^\s*([+-]?\d+(?:\.\d+)?)\s*%\s+of\s+([+-]?\d+(?:\.\d+)?)\s*$""", RegexOption.IGNORE_CASE)

    /** A date written with dashes or dots, or with slashes and a four-digit year: not a sum. */
    private val dateRegex = Regex("""^(\d{4}[-.]\d{1,2}[-.]\d{1,2}|\d{1,2}[-.]\d{1,2}[-.]\d{2,4}|\d{1,2}/\d{1,2}/\d{4})$""")

    /** Digits in groups joined by dashes, dots, spaces or brackets, as phone numbers are written. */
    private val phoneRegex = Regex("""^\+?\(?\d+\)?([-. ]\(?\d+\)?)+$""")

    /**
     * The value of [raw] if it is arithmetic, or null. [decimal] is the user's decimal mark: with
     * ".", "1,000" is a thousand; with ",", "1,5" is one and a half.
     */
    fun evaluate(raw: String, decimal: Char = '.'): CalcResult? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (dateRegex.matches(trimmed)) return null
        // 555-1234 is someone to call, not -679. A spaced " - " still means subtract.
        if (phoneRegex.matches(trimmed) && trimmed.count { it.isDigit() } >= 7 && " - " !in trimmed) return null

        val marks = if (decimal == ',') {
            trimmed.replace(Regex("""(?<=\d)\.(?=\d{3}(?!\d))"""), "").replace(',', '.')
        } else {
            trimmed.replace(Regex("""(?<=\d),(?=\d{3}(?!\d))"""), "").replace(',', '.')
        }

        percentOfRegex.matchEntire(marks)?.let { m ->
            val pct = m.groupValues[1].toDoubleOrNull() ?: return null
            val base = m.groupValues[2].toDoubleOrNull() ?: return null
            return format(trimmed, (pct / 100.0) * base)
        }

        val normalized = marks
            .replace('×', '*')
            .replace('÷', '/')
            .replace('−', '-')
            .replace(Regex("""(?<=\d|\))\s*[xX]\s*(?=\d|\()"""), "*")

        // Must contain at least one operator (not just a single number like "2026" or phone digits).
        if (normalized.none { it in "+-*/^%" }) return null
        if (normalized.any { !it.isDigit() && it !in "+-*/^%(). \t" }) return null

        val parser = Parser(normalized)
        val value = parser.parse() ?: return null
        if (!value.isFinite()) return null
        // Avoid triggering on pure unary signed numbers like "-5".
        if (!parser.usedBinaryOrPercent) return null
        return format(trimmed, value)
    }

    private fun format(expr: String, value: Double): CalcResult? {
        if (value.isNaN() || value.isInfinite() || abs(value) > 1e15) return null
        val bd = BigDecimal.valueOf(value)
            .setScale(8, RoundingMode.HALF_UP)
            .stripTrailingZeros()
        val plain = if (bd.compareTo(BigDecimal.ZERO) == 0) "0" else bd.toPlainString()
        val pretty = addThousandsSeparators(plain)
        return CalcResult(expr, pretty, plain)
    }

    private fun addThousandsSeparators(plain: String): String {
        val negative = plain.startsWith("-")
        val body = if (negative) plain.substring(1) else plain
        val dot = body.indexOf('.')
        val whole = if (dot >= 0) body.substring(0, dot) else body
        val frac = if (dot >= 0) body.substring(dot) else ""
        val grouped = buildString {
            whole.forEachIndexed { idx, ch ->
                if (idx > 0 && (whole.length - idx) % 3 == 0) append(',')
                append(ch)
            }
        }
        return (if (negative) "-" else "") + grouped + frac
    }

    private class Parser(private val s: String) {
        private var pos = 0
        var usedBinaryOrPercent = false

        fun parse(): Double? {
            val v = parseAddSub() ?: return null
            skipWs()
            return if (pos == s.length) v else null
        }

        private fun skipWs() {
            while (pos < s.length && s[pos].isWhitespace()) pos++
        }

        private fun parseAddSub(): Double? {
            var left = parseMulDiv() ?: return null
            while (true) {
                skipWs()
                val op = s.getOrNull(pos) ?: break
                if (op != '+' && op != '-') break
                pos++
                usedBinaryOrPercent = true
                val right = parseMulDiv() ?: return null
                left = if (op == '+') left + right else left - right
            }
            return left
        }

        private fun parseMulDiv(): Double? {
            var left = parsePower() ?: return null
            while (true) {
                skipWs()
                val op = s.getOrNull(pos) ?: break
                if (op != '*' && op != '/') break
                pos++
                usedBinaryOrPercent = true
                val right = parsePower() ?: return null
                if (op == '/' && right == 0.0) return null
                left = if (op == '*') left * right else left / right
            }
            return left
        }

        private fun parsePower(): Double? {
            var base = parseUnary() ?: return null
            skipWs()
            if (s.getOrNull(pos) == '^') {
                pos++
                usedBinaryOrPercent = true
                val exp = parsePower() ?: return null
                base = base.pow(exp)
            }
            return base
        }

        private fun parseUnary(): Double? {
            skipWs()
            return when (s.getOrNull(pos)) {
                '+' -> {
                    pos++
                    parseUnary()
                }
                '-' -> {
                    pos++
                    parseUnary()?.let { -it }
                }
                else -> parsePostfix()
            }
        }

        private fun parsePostfix(): Double? {
            var v = parsePrimary() ?: return null
            while (true) {
                skipWs()
                if (s.getOrNull(pos) == '%') {
                    pos++
                    usedBinaryOrPercent = true
                    v /= 100.0
                } else {
                    break
                }
            }
            return v
        }

        private fun parsePrimary(): Double? {
            skipWs()
            if (s.getOrNull(pos) == '(') {
                pos++
                val v = parseAddSub() ?: return null
                skipWs()
                if (s.getOrNull(pos) != ')') return null
                pos++
                return v
            }
            val start = pos
            var dotSeen = false
            while (pos < s.length) {
                val c = s[pos]
                when {
                    c.isDigit() -> pos++
                    c == '.' && !dotSeen -> {
                        dotSeen = true
                        pos++
                    }
                    else -> break
                }
            }
            if (pos == start) return null
            return s.substring(start, pos).toDoubleOrNull()
        }
    }
}

/** Curated index of Android system settings destinations searchable directly from Spotlight. */
object SpotlightSettings {
    val entries: List<SettingHit> = listOf(
        SettingHit("wifi", "Wi-Fi", "Internet & networks", Settings.ACTION_WIFI_SETTINGS, listOf("wifi", "wi-fi", "internet", "network", "wlan")),
        SettingHit("bluetooth", "Bluetooth", "Connected devices", Settings.ACTION_BLUETOOTH_SETTINGS, listOf("bluetooth", "bt", "headphones", "earbuds", "pair")),
        SettingHit("display", "Display", "Brightness, dark theme, screen timeout", Settings.ACTION_DISPLAY_SETTINGS, listOf("display", "screen", "brightness", "dark mode", "theme", "refresh rate", "font")),
        SettingHit("sound", "Sound & vibration", "Volume, ringtone, haptics", Settings.ACTION_SOUND_SETTINGS, listOf("sound", "volume", "ringtone", "vibration", "haptics", "audio", "do not disturb")),
        SettingHit("battery", "Battery", "Battery usage & saver", Intent.ACTION_POWER_USAGE_SUMMARY, listOf("battery", "power", "charging", "saver")),
        SettingHit("storage", "Storage", "Internal storage & free space", Settings.ACTION_INTERNAL_STORAGE_SETTINGS, listOf("storage", "space", "disk", "memory", "files")),
        SettingHit("apps", "Apps", "Installed apps & permissions", Settings.ACTION_APPLICATION_SETTINGS, listOf("apps", "applications", "uninstall", "permissions", "manage apps")),
        SettingHit("default_apps", "Default apps", "Home launcher, browser, phone", Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS, listOf("default", "launcher", "home app", "browser")),
        SettingHit("notifications", "Notifications", "App alerts & history", Settings.ACTION_ALL_APPS_NOTIFICATION_SETTINGS, listOf("notifications", "alerts", "badges", "silent")),
        SettingHit("security", "Security & privacy", "Screen lock, biometrics, encryption", Settings.ACTION_SECURITY_SETTINGS, listOf("security", "lock", "fingerprint", "biometric", "pin", "password")),
        SettingHit("privacy", "Privacy", "Permission manager & dashboard", Settings.ACTION_PRIVACY_SETTINGS, listOf("privacy", "permissions", "camera access", "microphone")),
        SettingHit("location", "Location", "GPS & location services", Settings.ACTION_LOCATION_SOURCE_SETTINGS, listOf("location", "gps", "maps")),
        SettingHit("vpn", "VPN", "Virtual private networks", Settings.ACTION_VPN_SETTINGS, listOf("vpn", "wireguard", "tunnel")),
        SettingHit("airplane", "Network & internet", "Airplane mode, SIM, mobile data", Settings.ACTION_WIRELESS_SETTINGS, listOf("airplane", "flight", "sim", "mobile", "cellular", "5g", "hotspot", "tethering")),
        SettingHit("nfc", "NFC", "Contactless payments & tags", Settings.ACTION_NFC_SETTINGS, listOf("nfc", "tap", "contactless")),
        SettingHit("cast", "Cast", "Wireless screen sharing", Settings.ACTION_CAST_SETTINGS, listOf("cast", "mirror", "screen share", "tv")),
        SettingHit("accessibility", "Accessibility", "Text size, contrast, captions", Settings.ACTION_ACCESSIBILITY_SETTINGS, listOf("accessibility", "a11y", "captions", "talkback", "magnification")),
        SettingHit("language", "Languages & input", "Keyboard & system language", Settings.ACTION_LOCALE_SETTINGS, listOf("language", "locale", "keyboard", "input")),
        SettingHit("datetime", "Date & time", "Clock & time zone", Settings.ACTION_DATE_SETTINGS, listOf("date", "time", "clock", "timezone")),
        SettingHit("developer", "Developer options", "USB debugging & animations", Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS, listOf("developer", "adb", "usb debugging", "wireless debugging", "animation")),
        SettingHit("about", "About phone", "Device model & OS version", Settings.ACTION_DEVICE_INFO_SETTINGS, listOf("about", "phone", "device", "model", "version", "build", "grapheneos")),
        SettingHit("accounts", "Passwords & accounts", "Signed-in accounts & sync", Settings.ACTION_SYNC_SETTINGS, listOf("accounts", "sync", "passwords", "autofill")),
        SettingHit("data_usage", "Data usage", "Mobile data & limits", Settings.ACTION_DATA_USAGE_SETTINGS, listOf("data", "usage", "cellular", "roaming")),
        SettingHit("settings", "Settings", "Open system settings", Settings.ACTION_SETTINGS, listOf("settings", "preferences", "system")),
    )

    fun search(query: String): List<SettingHit> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.length < 2) return emptyList()
        return entries
            .mapNotNull { hit ->
                val title = hit.title.lowercase(Locale.ROOT)
                val tier = when {
                    title.startsWith(q) -> 0
                    hit.keywords.any { it.startsWith(q) } -> 1
                    title.contains(q) -> 2
                    hit.keywords.any { it.contains(q) } -> 3
                    else -> return@mapNotNull null
                }
                hit to tier
            }
            .sortedBy { it.second }
            .map { it.first }
    }
}

/** Detects URLs, phone numbers, and provides a privacy-friendly web search fallback. */
object SpotlightQuickActions {
    private val urlRegex = Regex("""^(https?://)?([a-zA-Z0-9-]+\.)+[a-zA-Z]{2,}(/\S*)?$""")
    private val phoneRegex = Regex("""^\+?[\d][\d\s().-]{5,18}\d$""")

    fun forQuery(query: String): List<QuickActionHit> {
        val q = query.trim()
        if (q.isEmpty()) return emptyList()
        val out = ArrayList<QuickActionHit>(2)
        if (urlRegex.matches(q)) {
            val full = if (q.startsWith("http://", ignoreCase = true) || q.startsWith("https://", ignoreCase = true)) q else "https://$q"
            out.add(QuickActionHit.OpenUrl(display = q, url = full))
        }
        if (phoneRegex.matches(q) && q.count { it.isDigit() } >= 7) {
            out.add(QuickActionHit.CallOrText(q))
        }
        out.add(QuickActionHit.WebSearch(q))
        return out
    }
}
