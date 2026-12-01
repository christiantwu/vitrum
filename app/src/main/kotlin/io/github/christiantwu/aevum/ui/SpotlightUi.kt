package io.github.christiantwu.aevum.ui

import android.content.pm.ShortcutInfo
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.christiantwu.aevum.data.SearchSource
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import io.github.christiantwu.aevum.LocalAevum
import io.github.christiantwu.aevum.data.CalcResult
import io.github.christiantwu.aevum.data.CalendarHit
import io.github.christiantwu.aevum.data.ContactHit
import io.github.christiantwu.aevum.data.FileHit
import io.github.christiantwu.aevum.data.QuickActionHit
import io.github.christiantwu.aevum.data.SettingHit
import io.github.christiantwu.aevum.data.ShortcutHit
import io.github.christiantwu.aevum.data.SpotlightPermissions
import io.github.christiantwu.aevum.data.SpotlightResults
import io.github.christiantwu.aevum.data.formatFileSize
import io.github.christiantwu.aevum.data.searchSourcesAnswered
import io.github.christiantwu.aevum.data.searchSourcesIn
import kotlinx.coroutines.delay

/**
 * Android's own prompt for the permissions of several sources in one go. A source is noted as
 * asked once Android has answered. Only a request cut short by Home or by a second request on top
 * comes back empty and notes nothing; backing out of a prompt comes back with everything refused.
 * A chip notes that all the same: a refusal Android makes on its own, without showing anything,
 * looks no different, and a chip left unmarked would then do nothing on every tap. A request for
 * several sources never asked before passes [answeredOnly], so one Back does not send every chip,
 * those whose prompt never came up included, to the page in Settings.
 */
@Composable
fun rememberSearchPermissionRequest(
    answeredOnly: Boolean = false,
    onResult: (answered: Boolean) -> Unit,
): (List<SearchSource>) -> Unit {
    val env = LocalAevum.current
    val activity = LocalActivity.current
    val latest = rememberUpdatedState(onResult)
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val noted = if (answeredOnly && activity != null) {
            searchSourcesAnswered(result) { activity.shouldShowRequestPermissionRationale(it) }
        } else {
            searchSourcesIn(result.keys)
        }
        noted.forEach { env.prefs.noteAskedFor(it.name) }
        latest.value(result.isNotEmpty())
    }
    return remember(launcher) {
        { sources ->
            val permissions = sources.flatMap { it.permissions.asList() }.toTypedArray()
            if (permissions.isNotEmpty()) launcher.launch(permissions)
        }
    }
}

/**
 * Asks for what a [SearchSource] needs: Android's own prompt for a permission, Settings for
 * All files, and Aevum's page in Settings once Android has stopped asking (after two no's).
 */
@Composable
fun rememberSearchSourceRequest(onChanged: () -> Unit): (SearchSource) -> Unit {
    val env = LocalAevum.current
    val activity = LocalActivity.current
    val changed = rememberUpdatedState(onChanged)
    val ask = rememberSearchPermissionRequest { changed.value() }
    return remember(env, activity, ask) {
        { source ->
            when {
                source == SearchSource.AllFiles -> env.spotlight.openAllFilesPermissionSettings()
                env.prefs.askedFor(source.name) && activity != null &&
                    source.permissions.none { activity.shouldShowRequestPermissionRationale(it) } ->
                    env.spotlight.openAppPermissionSettings()
                else -> ask(listOf(source))
            }
        }
    }
}

/** Calls [onResume] whenever Aevum comes back, as after granting something in Settings. */
@Composable
fun OnResume(onResume: () -> Unit) {
    val lifecycle = LocalLifecycleOwner.current
    val latest = rememberUpdatedState(onResume)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) latest.value() }
        lifecycle.lifecycle.addObserver(observer)
        onDispose { lifecycle.lifecycle.removeObserver(observer) }
    }
}

/**
 * Under search results, while something could be searched that is not yet allowed: one chip per
 * source, and a cross that puts them away for good (Home settings keeps them). The sources are
 * offered together once after setup ([SearchAccessSheet]); these are for whatever was left then.
 */
@Composable
fun SpotlightPermissionStrip(
    permissions: SpotlightPermissions,
    onRefreshPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val env = LocalAevum.current
    val current = skin
    OnResume(onRefreshPermissions)
    val request = rememberSearchSourceRequest(onRefreshPermissions)
    if (env.prefs.searchSourcesHintHidden) return
    // All files is asked for once after setup and lives in Home settings, not under every search.
    val missing = listOf(SearchSource.Contacts, SearchSource.Media, SearchSource.Calendar).filterNot(permissions::has)
    if (missing.isEmpty()) return

    Row(
        modifier.fillMaxWidth().padding(start = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier.weight(1f).horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Also search",
                color = current.onSurface.copy(alpha = 0.58f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
            missing.forEach { source ->
                SpotlightChip(if (source == SearchSource.Media) "Files" else source.label) { request(source) }
            }
        }
        Box(
            Modifier
                .size(40.dp)
                .clip(CircleShape)
                .clickable { env.prefs.searchSourcesHintHidden = true }
                .semantics { contentDescription = "Don't suggest these again" },
            contentAlignment = Alignment.Center,
        ) {
            val ink = current.onSurface.copy(alpha = 0.55f)
            Canvas(Modifier.size(10.dp)) {
                drawLine(ink, Offset.Zero, Offset(size.width, size.height), 1.6.dp.toPx(), StrokeCap.Round)
                drawLine(ink, Offset(size.width, 0f), Offset(0f, size.height), 1.6.dp.toPx(), StrokeCap.Round)
            }
        }
    }
}

/** Home settings: every source search can look through, and whether it may. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SearchSourcesSetting(pill: @Composable (label: String, selected: Boolean, onClick: () -> Unit) -> Unit) {
    val env = LocalAevum.current
    var version by remember { mutableIntStateOf(0) }
    val permissions = remember(version) { env.spotlight.permissions() }
    OnResume { version++ }
    val request = rememberSearchSourceRequest { version++ }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SearchSource.entries.forEach { source ->
            val on = permissions.has(source)
            pill(source.label, on) {
                // Turning one off is Android's to do, on Aevum's page in Settings.
                if (on) env.spotlight.openAppPermissionSettings() else request(source)
            }
        }
    }
}

@Composable
private fun SpotlightChip(label: String, onClick: () -> Unit) {
    val current = skin
    Box(
        Modifier
            .clip(CircleShape)
            .spotlightChipFill(current)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = current.onPill, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Renders every non-app Spotlight section (Calculator, App Shortcuts, Contacts, Files, Calendar,
 * System Settings, and Web/Quick Actions), in each app's own design (DesignSpotlight.kt).
 */
@Composable
fun SpotlightSections(
    results: SpotlightResults,
    onShortcut: (ShortcutInfo, Rect) -> Unit,
    onActionDone: () -> Unit,
    /** Where the first shortcut's icon is, for Go to open it from there. */
    onFirstShortcutBounds: (Rect) -> Unit = {},
) {
    val env = LocalAevum.current

    results.calculator?.let { calc ->
        CalculatorCard(calc) {
            env.spotlight.copyToClipboard("Calculation", calc.copyValue)
        }
    }

    if (results.contacts.isNotEmpty()) {
        SpotlightSectionHeader("Contacts")
        results.contacts.forEach { contact ->
            ContactRow(
                hit = contact,
                onOpen = {
                    env.spotlight.openContact(contact)
                    onActionDone()
                },
                onCall = contact.phone?.let { num ->
                    {
                        env.spotlight.dial(num)
                        onActionDone()
                    }
                },
                onMessage = contact.phone?.let { num ->
                    {
                        env.spotlight.message(num)
                        onActionDone()
                    }
                },
            )
        }
    }

    if (results.files.isNotEmpty()) {
        SpotlightSectionHeader("Files")
        results.files.forEach { file ->
            FileRow(file) {
                env.spotlight.openFile(file)
                onActionDone()
            }
        }
    }

    if (results.shortcuts.isNotEmpty()) {
        SpotlightSectionHeader("Shortcuts")
        results.shortcuts.forEachIndexed { index, hit ->
            ShortcutRow(hit, onBounds = if (index == 0) onFirstShortcutBounds else null) { bounds ->
                onShortcut(hit.shortcut, bounds)
                onActionDone()
            }
        }
    }

    if (results.calendar.isNotEmpty()) {
        SpotlightSectionHeader("Calendar")
        results.calendar.forEach { ev ->
            CalendarRow(ev) {
                env.spotlight.openCalendarEvent(ev)
                onActionDone()
            }
        }
    }

    if (results.settings.isNotEmpty()) {
        SpotlightSectionHeader("Settings")
        results.settings.forEach { setting ->
            SettingRow(setting) {
                env.spotlight.openSetting(setting)
                onActionDone()
            }
        }
    }

    if (results.quickActions.isNotEmpty()) {
        SpotlightSectionHeader("Actions")
        results.quickActions.forEach { action ->
            when (action) {
                is QuickActionHit.OpenUrl -> ActionRow("URL", "Open ${action.display}", action.url) {
                    env.spotlight.openUrl(action.url)
                    onActionDone()
                }
                is QuickActionHit.CallOrText -> PhoneQuickRow(
                    number = action.number,
                    onCall = {
                        env.spotlight.dial(action.number)
                        onActionDone()
                    },
                    onMessage = {
                        env.spotlight.message(action.number)
                        onActionDone()
                    },
                )
                is QuickActionHit.WebSearch -> ActionRow("WEB", "Search the web for “${action.query}”", env.spotlight.webSearchApp ?: "DuckDuckGo") {
                    env.spotlight.searchWeb(action.query)
                    onActionDone()
                }
            }
        }
    }
}

@Composable
private fun CalculatorCard(calc: CalcResult, onCopy: () -> Unit) {
    val current = skin
    var copied by remember(calc) { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1200)
            copied = false
        }
    }
    val shape = RoundedCornerShape(22.dp)
    val bg = spotlightCalculatorFill(current)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .clip(shape)
            .background(bg)
            .clickable {
                onCopy()
                copied = true
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePill("=", accent = true)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                calc.formatted,
                color = current.onSurface,
                fontSize = 24.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                calc.expression,
                color = current.onSurface.copy(alpha = 0.58f),
                fontSize = 13.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Text(
            if (copied) "Copied" else "Copy",
            color = spotlightCalculatorCopyInk(current),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

@Composable
private fun ContactRow(
    hit: ContactHit,
    onOpen: () -> Unit,
    onCall: (() -> Unit)?,
    onMessage: (() -> Unit)?,
) {
    val current = skin
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (hit.photoUri != null) {
            AsyncImage(
                model = hit.photoUri,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.size(38.dp).clip(CircleShape),
            )
        } else {
            val initial = hit.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            BadgePill(initial, accent = true)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.name, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val detail = hit.phone ?: hit.email
            if (detail != null) {
                Text(detail, color = current.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (onCall != null) {
            RowActionPill("Call", onCall)
        }
        if (onMessage != null) {
            Spacer(Modifier.width(6.dp))
            RowActionPill("Text", onMessage)
        }
    }
}

@Composable
private fun FileRow(hit: FileHit, onOpen: () -> Unit) {
    val current = skin
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePill(hit.kindBadge)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.name, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                "${hit.folder} · ${formatFileSize(hit.sizeBytes)}",
                color = current.onSurface.copy(alpha = 0.6f),
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ShortcutRow(hit: ShortcutHit, onBounds: ((Rect) -> Unit)?, onOpen: (Rect) -> Unit) {
    val current = skin
    var bounds by remember { mutableStateOf(Rect.Zero) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable { onOpen(bounds) }
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.onGloballyPositioned { bounds = it.boundsInWindow(); onBounds?.invoke(bounds) }) {
            IconImage(hit.app, 36.dp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.label, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hit.app.label, color = current.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun CalendarRow(hit: CalendarHit, onOpen: () -> Unit) {
    val current = skin
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePill("CAL")
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.title, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = if (hit.location != null) "${hit.timeLabel} · ${hit.location}" else hit.timeLabel
            Text(sub, color = current.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun SettingRow(hit: SettingHit, onOpen: () -> Unit) {
    val current = skin
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable(onClick = onOpen)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePill("SET")
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(hit.title, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(hit.subtitle, color = current.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ActionRow(badge: String, title: String, subtitle: String, onClick: () -> Unit) {
    val current = skin
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePill(badge)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, color = current.onSurface.copy(alpha = 0.6f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PhoneQuickRow(number: String, onCall: () -> Unit, onMessage: () -> Unit) {
    val current = skin
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 2.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(spotlightRowFill(current))
            .clickable(onClick = onCall)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BadgePill("TEL", accent = true)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(number, color = current.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Phone number", color = current.onSurface.copy(alpha = 0.6f), fontSize = 12.sp)
        }
        RowActionPill("Call", onCall)
        Spacer(Modifier.width(6.dp))
        RowActionPill("Text", onMessage)
    }
}

@Composable
private fun BadgePill(text: String, accent: Boolean = false) {
    val current = skin
    val bg = spotlightBadgeFill(current, accent)
    val fg = spotlightBadgeInk(current, accent)
    Box(
        Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(bg),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text.take(4),
            color = fg,
            fontSize = if (text.length <= 2) 15.sp else 10.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

@Composable
private fun RowActionPill(label: String, onClick: () -> Unit) {
    val current = skin
    val bg = current.pill
    val fg = current.onPill
    Box(
        Modifier
            .clip(CircleShape)
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}
