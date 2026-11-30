package io.github.christiantwu.aevum.data

import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Context
import android.content.pm.LauncherApps
import android.os.UserManager
import kotlin.math.ceil

/** One widget an installed app offers, ready to show in the picker. */
class WidgetProvider(
    val info: AppWidgetProviderInfo,
    val label: String,
    val appLabel: String,
    val packageName: String,
    val userSerial: Long,
)

/** How far a widget may be resized, in cells. */
class SpanLimits(val minX: Int, val maxX: Int, val minY: Int, val maxY: Int) {
    val resizable: Boolean get() = minX < maxX || minY < maxY
}

/**
 * Aevum's side of the system's widget machinery. The host hands out widget ids, receives the
 * widgets' content, and builds their views; binding a provider to an id needs the user's consent
 * the first time, which is why adding a widget is driven from the activity.
 */
class Widgets(private val context: Context) {
    val manager: AppWidgetManager = AppWidgetManager.getInstance(context)
    val host = AppWidgetHost(context, HOST_ID)
    private val launcherApps = context.getSystemService(LauncherApps::class.java)
    private val userManager = context.getSystemService(UserManager::class.java)

    fun startListening() {
        runCatching { host.startListening() }
    }

    fun stopListening() {
        runCatching { host.stopListening() }
    }

    fun info(appWidgetId: Int): AppWidgetProviderInfo? = runCatching { manager.getAppWidgetInfo(appWidgetId) }.getOrNull()

    /** Whether the widget has a settings screen of its own that supports reopening after placement. */
    fun canEdit(appWidgetId: Int): Boolean {
        val info = info(appWidgetId) ?: return false
        return info.configure != null && info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
    }

    fun serial(info: AppWidgetProviderInfo): Long = userManager.getSerialNumberForUser(info.profile)

    fun delete(appWidgetId: Int) {
        if (appWidgetId <= PLACEHOLDER_WIDGET_ID) return
        runCatching { host.deleteAppWidgetId(appWidgetId) }
    }

    /** Every widget on offer, across the personal and work profiles. */
    fun providers(): List<WidgetProvider> {
        val pm = context.packageManager
        return launcherApps.profiles.flatMap { user ->
            val serial = userManager.getSerialNumberForUser(user)
            runCatching { manager.getInstalledProvidersForProfile(user) }.getOrDefault(emptyList()).map { info ->
                val packageName = info.provider.packageName
                val appLabel = runCatching {
                    launcherApps.getApplicationInfo(packageName, 0, user)?.loadLabel(pm)?.toString()
                }.getOrNull() ?: packageName
                WidgetProvider(info, info.loadLabel(pm) ?: appLabel, appLabel, packageName, serial)
            }
        }.sortedWith(compareBy({ it.appLabel.lowercase() }, { it.label.lowercase() }))
    }

    companion object {
        private const val HOST_ID = 0x4145 // "AE"

        /** The size a widget asks for, in cells of [cellWidth] × [cellHeight] pixels. */
        fun defaultSpans(info: AppWidgetProviderInfo, cellWidth: Float, cellHeight: Float, columns: Int, rows: Int): Pair<Int, Int> {
            val x = if (info.targetCellWidth > 0) info.targetCellWidth else cells(info.minWidth, cellWidth)
            val y = if (info.targetCellHeight > 0) info.targetCellHeight else cells(info.minHeight, cellHeight)
            return x.coerceIn(1, columns) to y.coerceIn(1, rows)
        }

        fun limits(info: AppWidgetProviderInfo?, spanX: Int, spanY: Int, cellWidth: Float, cellHeight: Float, columns: Int, rows: Int): SpanLimits {
            val mode = info?.resizeMode ?: AppWidgetProviderInfo.RESIZE_NONE
            fun range(flag: Int, current: Int, min: Int, max: Int, cell: Float, cap: Int): Pair<Int, Int> {
                if (mode and flag == 0) return current to current
                val low = if (min > 0) cells(min, cell) else 1
                val high = if (max > 0) (max / cell).toInt().coerceAtLeast(low) else cap
                return low.coerceIn(1, cap) to high.coerceIn(1, cap)
            }
            val (minX, maxX) = range(AppWidgetProviderInfo.RESIZE_HORIZONTAL, spanX, info?.minResizeWidth ?: 0, info?.maxResizeWidth ?: 0, cellWidth, columns)
            val (minY, maxY) = range(AppWidgetProviderInfo.RESIZE_VERTICAL, spanY, info?.minResizeHeight ?: 0, info?.maxResizeHeight ?: 0, cellHeight, rows)
            return SpanLimits(minX, maxX, minY, maxY)
        }

        /**
         * How small and large a widget may be made, in quarter cells, from what it declares. A
         * direction it cannot be resized in stays at [current]'s size.
         */
        fun quarterLimits(info: AppWidgetProviderInfo?, current: QuarterRect, cellWidth: Float, cellHeight: Float, columns: Int, rows: Int): SpanLimits {
            val mode = info?.resizeMode ?: AppWidgetProviderInfo.RESIZE_NONE
            fun range(flag: Int, now: Int, min: Int, max: Int, cell: Float, cap: Int): Pair<Int, Int> {
                if (mode and flag == 0) return now to now
                val quarter = cell / QUARTERS
                val low = if (min > 0 && quarter > 0f) ceil(min / quarter).toInt() else QUARTERS / 2
                val high = if (max > 0 && quarter > 0f) (max / quarter).toInt().coerceAtLeast(low) else cap
                return low.coerceIn(QUARTERS / 2, cap) to high.coerceIn(QUARTERS / 2, cap)
            }
            val (minX, maxX) = range(AppWidgetProviderInfo.RESIZE_HORIZONTAL, current.w, info?.minResizeWidth ?: 0, info?.maxResizeWidth ?: 0, cellWidth, columns * QUARTERS)
            val (minY, maxY) = range(AppWidgetProviderInfo.RESIZE_VERTICAL, current.h, info?.minResizeHeight ?: 0, info?.maxResizeHeight ?: 0, cellHeight, rows * QUARTERS)
            return SpanLimits(minX, maxX, minY, maxY)
        }

        private fun cells(pixels: Int, cell: Float): Int = if (cell <= 0f) 1 else ceil(pixels / cell).toInt().coerceAtLeast(1)
    }
}
