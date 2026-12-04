package io.github.christiantwu.aevum

import androidx.activity.OnBackPressedCallback
import android.app.ActivityOptions
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.content.pm.ShortcutInfo
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.RectF
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import android.window.SplashScreen
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import io.github.christiantwu.aevum.data.AppEntry
import io.github.christiantwu.aevum.data.WidgetProvider
import io.github.christiantwu.aevum.system.GestureNavContract
import io.github.christiantwu.aevum.ui.AevumTheme
import io.github.christiantwu.aevum.ui.HomeScreen
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val env get() = (application as AevumApp).env

    /** Home pressed while already on the home screen: close whatever is open. */
    private var homePresses by mutableIntStateOf(0)

    /** Home pressed from somewhere else: leave the feed page if that was where the user left. */
    private var homeArrivals by mutableIntStateOf(0)

    /** The [AppEntry.key] of what was opened last, so an app closing goes back into that icon. */
    private var lastLaunched: String? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Back with nothing open on the home screen has nowhere to go. Left to Android's default it
        // finishes the activity, and the system starts Aevum afresh in a new task: pages, drawer
        // picture and glass all rebuilt. Added before the screen's own back handler, so that one
        // always comes first whenever it has something to close.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = Unit
        })
        noteScreen()
        answerGestureContract(intent)
        setContent {
            AevumTheme(env.prefs) {
                CompositionLocalProvider(LocalAevum provides env) {
                    HomeScreen(
                        homePresses = homePresses,
                        homeArrivals = homeArrivals,
                        onLaunch = ::launch,
                        onAppInfo = { entry, bounds -> env.repo.showDetails(entry, bounds.toAndroidRect()) },
                        onUninstall = ::uninstall,
                        onAddWidget = { provider, spanX, spanY, fromPage -> addWidget(provider, spanX, spanY, fromPage, toStack = false) },
                        onAddStackWidget = { provider -> addWidget(provider, 0, 0, 0, toStack = true) },
                        onOpenLink = ::openLink,
                        onWindowBlur = { radius -> window.setBackgroundBlurRadius(radius) },
                        onLightSurface = { light ->
                            WindowCompat.getInsetsController(window, window.decorView).apply {
                                isAppearanceLightStatusBars = light
                                isAppearanceLightNavigationBars = light
                            }
                        },
                        onShortcut = ::launchShortcut,
                        onEditWidget = ::editWidget,
                        onRequestHomeRole = ::requestHomeRole,
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action != Intent.ACTION_MAIN || !intent.hasCategory(Intent.CATEGORY_HOME)) return
        answerGestureContract(intent)
        // Quickstep temporarily takes window focus during gesture nav, so lifecycle STARTED (not
        // hasWindowFocus) plus "not brought forward from behind another task" distinguishes a
        // home gesture while already on the home screen from returning from another app.
        val broughtToFront = intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT != 0
        if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED) && !broughtToFront) homePresses++ else homeArrivals++
    }

    override fun onStart() {
        super.onStart()
        env.widgets.startListening()
    }

    override fun onResume() {
        super.onResume()
        // Pinned shortcuts can be read only by the default home app, which Aevum may have become
        // since it last looked.
        env.repo.refreshPinned()
        centerWallpaper()
        // Changed in Settings or another app while Aevum was away: its copy no longer matches.
        env.wallpaper.checkStillOurs()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        centerWallpaper()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        centerWallpaper()
        noteScreen()
    }

    /** Folding, unfolding and turning change the window; the wallpaper copy is cut to match. */
    private fun noteScreen() {
        val bounds = windowManager.currentWindowMetrics.bounds
        env.wallpaper.noteScreen(bounds.width(), bounds.height())
    }

    override fun onStop() {
        super.onStop()
        env.widgets.stopListening()
    }

    /**
     * Keep Android's system wallpaper centred, as Aevum's glass copy is. On a foldable Android
     * already centres the inner screen's share of the picture on the cover screen at offset 0, and
     * pans past that for anything higher (0.5 put it 300 px off centre); elsewhere 0.5 is the
     * middle. Aevum gives Android a picture cut to the inner screen's shape (see
     * [io.github.christiantwu.aevum.data.WallpaperStore]), so there is nothing beyond that share.
     */
    private fun centerWallpaper() {
        val token = window?.decorView?.windowToken ?: return
        runCatching {
            val wm = WallpaperManager.getInstance(this)
            val foldable = packageManager.hasSystemFeature(PackageManager.FEATURE_SENSOR_HINGE_ANGLE)
            wm.setWallpaperOffsetSteps(0f, 0f)
            wm.setWallpaperOffsets(token, if (foldable) 0f else 0.5f, 0.5f)
        }
    }

    // -----------------------------------------------------------------------------------------
    // Adding a widget: reserve an id, bind the provider to it (the system asks the user the first
    // time), run the widget's own setup screen if it has one, and only then put it on the grid.
    // -----------------------------------------------------------------------------------------

    private class PendingWidget(
        val appWidgetId: Int,
        val provider: WidgetProvider,
        val spanX: Int,
        val spanY: Int,
        val fromPage: Int,
        /** Destined for the left page's stack rather than the home grid. */
        val toStack: Boolean,
    )

    private var pendingWidget: PendingWidget? = null

    private fun addWidget(provider: WidgetProvider, spanX: Int, spanY: Int, fromPage: Int, toStack: Boolean) {
        abandonWidget()
        val widgets = env.widgets
        val id = widgets.host.allocateAppWidgetId()
        pendingWidget = PendingWidget(id, provider, spanX, spanY, fromPage, toStack)
        val info = provider.info
        val bound = runCatching { widgets.manager.bindAppWidgetIdIfAllowed(id, info.profile, info.provider, null) }.getOrDefault(false)
        if (bound) {
            configureWidget()
            return
        }
        val ask = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER_PROFILE, info.profile)
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(ask, REQUEST_BIND_WIDGET) }.onFailure { abandonWidget() }
    }

    private fun configureWidget() {
        val pending = pendingWidget ?: return
        val info = env.widgets.info(pending.appWidgetId) ?: pending.provider.info
        val skippable = info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_CONFIGURATION_OPTIONAL != 0 &&
            info.widgetFeatures and AppWidgetProviderInfo.WIDGET_FEATURE_RECONFIGURABLE != 0
        if (info.configure == null || skippable) {
            placeWidget()
            return
        }
        runCatching {
            env.widgets.host.startAppWidgetConfigureActivityForResult(this, pending.appWidgetId, 0, REQUEST_CONFIGURE_WIDGET, null)
        }.onFailure { abandonWidget() }
    }

    private fun placeWidget() {
        val pending = pendingWidget ?: return
        pendingWidget = null
        if (pending.toStack) {
            val info = pending.provider.info
            val height = (maxOf(info.minHeight, info.minResizeHeight) / resources.displayMetrics.density).roundToInt()
            env.feed.addStackWidget(
                pending.appWidgetId,
                info.provider.flattenToShortString(),
                pending.provider.userSerial,
                height.coerceIn(140, 360),
            )
            return
        }
        var placed = false
        env.home.update { layout ->
            val cell = layout.firstFit(pending.spanX, pending.spanY, pending.fromPage) ?: return@update layout
            val (next, id) = layout.withWidget(
                pending.appWidgetId,
                pending.provider.info.provider.flattenToShortString(),
                pending.provider.userSerial,
                pending.spanX,
                pending.spanY,
                cell,
            )
            placed = id != null
            next
        }
        if (!placed) env.widgets.delete(pending.appWidgetId)
    }

    private fun abandonWidget() {
        pendingWidget?.let { env.widgets.delete(it.appWidgetId) }
        pendingWidget = null
    }

    @Deprecated("The widget host can only start a configuration screen through this result path.")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQUEST_BIND_WIDGET -> if (resultCode == RESULT_OK) configureWidget() else abandonWidget()
            REQUEST_CONFIGURE_WIDGET -> if (resultCode == RESULT_OK) placeWidget() else abandonWidget()
        }
    }

    private fun answerGestureContract(intent: Intent) {
        GestureNavContract.answer(intent) { component, user ->
            val display = windowManager.currentWindowMetrics.bounds
            env.homeIcons.values
                .filter { (entry, _) -> entry.component.packageName == component.packageName && entry.user == user }
                // A browser may be on the home screen several times over, as itself and as each
                // website pinned from it: the app goes back into the icon it was opened from, and
                // failing that into its own before a website's.
                .sortedBy { (entry, _) -> if (entry.key == lastLaunched) 0 else if (entry.pinned == null) 1 else 2 }
                .map { (_, position) -> position.bounds() }
                .firstOrNull { rect ->
                    !rect.isEmpty &&
                        rect.right > 0 && rect.left < display.width() && rect.bottom > 0 && rect.top < display.height()
                }
                ?.let { RectF(it.left, it.top, it.right, it.bottom) }
        }
    }

    private fun launchOptions(bounds: Rect): Pair<android.graphics.Rect?, Bundle> {
        val valid = !bounds.isEmpty && bounds.width > 0f && bounds.height > 0f
        if (!valid) {
            val options = ActivityOptions.makeBasic().apply {
                splashScreenStyle = SplashScreen.SPLASH_SCREEN_STYLE_ICON
            }
            return null to options.toBundle()
        }
        val left = bounds.left.roundToInt()
        val top = bounds.top.roundToInt()
        val width = bounds.width.roundToInt().coerceAtLeast(1)
        val height = bounds.height.roundToInt().coerceAtLeast(1)
        // Scale-up expands the opening window smoothly out of the icon's exact bounds, unlike
        // clip-reveal which clips a 1:1 full-screen window so the splash pops in at screen center.
        val options = ActivityOptions.makeScaleUpAnimation(window.decorView, left, top, width, height).apply {
            splashScreenStyle = SplashScreen.SPLASH_SCREEN_STYLE_ICON
        }
        return android.graphics.Rect(left, top, left + width, top + height) to options.toBundle()
    }

    private fun launch(entry: AppEntry, bounds: Rect, source: String) {
        val (sourceBounds, options) = launchOptions(bounds)
        val opened = env.repo.launch(entry, sourceBounds, options)
        lastLaunched = entry.key
        if (entry.pinned == null) {
            env.usage.record(entry, source)
        } else if (!opened) {
            // Its app has withdrawn it, or was told to forget its sites. Said, so a tap is not met with nothing.
            Toast.makeText(this, "${entry.label} is no longer available", Toast.LENGTH_SHORT).show()
        }
    }

    /** Stories open in whatever the user's browser is. */
    private fun openLink(link: String) {
        val uri = Uri.parse(link).takeIf { it.scheme == "https" || it.scheme == "http" } ?: return
        runCatching { startActivity(Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE)) }
    }

    /** Hands off to the system's uninstall confirmation; nothing is removed without the user agreeing there. */
    private fun uninstall(entry: AppEntry) {
        val intent = Intent(Intent.ACTION_DELETE, Uri.fromParts("package", entry.component.packageName, null))
            .putExtra(Intent.EXTRA_USER, entry.user)
        runCatching { startActivity(intent) }
    }

    private fun Rect.toAndroidRect() =
        android.graphics.Rect(left.roundToInt(), top.roundToInt(), right.roundToInt(), bottom.roundToInt())

    private companion object {
        const val REQUEST_BIND_WIDGET = 11
        const val REQUEST_CONFIGURE_WIDGET = 12
        const val REQUEST_EDIT_WIDGET = 13
    }

    private fun launchShortcut(shortcut: ShortcutInfo, bounds: Rect) {
        val (sourceBounds, options) = launchOptions(bounds)
        env.repo.startShortcut(shortcut, sourceBounds, options)
    }

    /** Open a placed widget's own settings again. Whatever the user does there, the widget stays. */
    private fun editWidget(appWidgetId: Int) {
        runCatching {
            env.widgets.host.startAppWidgetConfigureActivityForResult(this, appWidgetId, 0, REQUEST_EDIT_WIDGET, null)
        }.onFailure { android.util.Log.w("Aevum", "could not open the widget's settings", it) }
    }

    private fun requestHomeRole() {
        val roles = getSystemService(RoleManager::class.java)
        val intent = if (roles.isRoleAvailable(RoleManager.ROLE_HOME) && !roles.isRoleHeld(RoleManager.ROLE_HOME)) {
            roles.createRequestRoleIntent(RoleManager.ROLE_HOME)
        } else {
            Intent(Settings.ACTION_HOME_SETTINGS)
        }
        @Suppress("DEPRECATION")
        runCatching { startActivityForResult(intent, 1) }
    }
}
