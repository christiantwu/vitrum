package io.github.christiantwu.aevum.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.christiantwu.aevum.icons.IconShape
import io.github.christiantwu.aevum.icons.IconTheme
import io.github.christiantwu.aevum.share.HAD_THEMED_ICONS
import android.os.Bundle
import java.io.File

/** What sits to the left of the first home page. */
enum class LeftPage(val label: String) { Off("Off"), Widgets("Widgets"), Feed("Feed") }

/** How the launcher lists apps: A to Z, or in the user's own categories. */
enum class DrawerOrder(val label: String) { Alphabetical("Alphabetical"), Categories("Categories") }

val ICON_SIZE_RANGE = 44f..72f

/** Saved once this app has offered to copy the other Aevum app's setup: it offers once. */
internal const val SETUP_OFFER_DONE = "setup_offer_done"

/** Saved once this app has offered search's permissions together, after setup: it offers once. */
internal const val SEARCH_ACCESS_OFFERED = "search_access_offered"

/** The icon theme saved under [name], or null when there is none or it names no theme this build knows. */
internal fun iconThemeOrNull(name: String?): IconTheme? = IconTheme.entries.firstOrNull { it.name == name }

/**
 * The icon theme to start with: the one [saved], or for an install from before there was one,
 * what it showed then. Only an app that [hadThemedIcons] (Aevum's "Themed icons", on unless
 * switched off) showed glyphs, and it keeps them, now on every icon. A [fresh] install, with no
 * home screen saved yet, starts with the icons as their apps drew them.
 */
internal fun startingIconTheme(saved: String?, themedIcons: Boolean?, fresh: Boolean, hadThemedIcons: Boolean): IconTheme =
    iconThemeOrNull(saved) ?: when {
        fresh || !hadThemedIcons -> IconTheme.Off
        themedIcons != false -> IconTheme.Wallpaper
        else -> IconTheme.Off
    }

class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

    // Made before the home screen's store, so a home screen saved here means an install from
    // before Icon theme, not one this process has just begun.
    private var _iconTheme by mutableStateOf(
        startingIconTheme(
            saved = prefs.getString("icon_theme", null),
            themedIcons = if (prefs.contains("themed_icons")) prefs.getBoolean("themed_icons", true) else null,
            fresh = !File(context.filesDir, "home.json").exists(),
            hadThemedIcons = HAD_THEMED_ICONS,
        ),
    )

    /**
     * What every icon becomes: its own artwork, that artwork in grey, or a glyph in the wallpaper's
     * palette. Shared by both apps and carried by setup copy.
     */
    var iconTheme: IconTheme
        get() = _iconTheme
        set(value) {
            _iconTheme = value
            prefs.edit().putString("icon_theme", value.name).apply()
        }

    init {
        // Decided once and saved, so later builds see the theme this install actually shows.
        if (prefs.getString("icon_theme", null) != _iconTheme.name) iconTheme = _iconTheme
    }

    private var _iconShape by mutableStateOf(
        iconShapeOf(prefs.getString("icon_shape", null)),
    )
    var iconShape: IconShape
        get() = _iconShape
        set(value) {
            _iconShape = value
            prefs.edit().putString("icon_shape", value.name).apply()
        }

    private var _leftPage by mutableStateOf(
        leftPageOf(prefs.getString("left_page", null)),
    )
    var leftPage: LeftPage
        get() = _leftPage
        set(value) {
            _leftPage = value
            prefs.edit().putString("left_page", value.name).apply()
        }

    private var _drawerOrder by mutableStateOf(
        drawerOrderOf(prefs.getString("drawer_order", null)),
    )
    var drawerOrder: DrawerOrder
        get() = _drawerOrder
        set(value) {
            _drawerOrder = value
            prefs.edit().putString("drawer_order", value.name).apply()
        }

    private var _iconSize by mutableFloatStateOf(prefs.getFloat("icon_size", DEFAULT_ICON_SIZE))

    /** Icon size on the home screen, dock and launcher, in dp. Saved by [saveIconSize]. */
    var iconSize: Float
        get() = _iconSize
        set(value) {
            _iconSize = value.coerceIn(ICON_SIZE_RANGE.start, ICON_SIZE_RANGE.endInclusive)
        }

    fun saveIconSize() {
        prefs.edit().putFloat("icon_size", _iconSize).apply()
    }

    private var _glassIcons by mutableStateOf(prefs.getBoolean("glass_icons", true))

    /**
     * Vitrum only: icons catch light on their rim and carry a gloss, like the iPhone's. Aevum
     * never reads it but keeps what is saved, which Vitrum takes when it copies Aevum's setup.
     */
    var glassIcons: Boolean
        get() = _glassIcons
        set(value) {
            _glassIcons = value
            prefs.edit().putBoolean("glass_icons", value).apply()
        }

    private var _searchAsPanel by mutableStateOf(prefs.getBoolean("search_as_panel", false))

    /**
     * Vitrum only: search comes down as one panel, the field and its suggestions together, where
     * it otherwise grows out of the camera. Aevum never reads it.
     */
    var searchAsPanel: Boolean
        get() = _searchAsPanel
        set(value) {
            _searchAsPanel = value
            prefs.edit().putBoolean("search_as_panel", value).apply()
        }

    private var _glassClarity by mutableFloatStateOf(prefs.getFloat("glass_clarity", 0.5f))

    /**
     * Vitrum only: how see-through the glass is: 0 frosted, 0.5 the standard look, 1 clear.
     * Setting it updates the screen at once; [saveGlassClarity] writes it down, so a slider can drag
     * freely. Aevum keeps what is saved, as for [glassIcons].
     */
    var glassClarity: Float
        get() = _glassClarity
        set(value) {
            _glassClarity = value.coerceIn(0f, 1f)
        }

    fun saveGlassClarity() {
        prefs.edit().putFloat("glass_clarity", _glassClarity).apply()
    }

    private var _searchSourcesHintHidden by mutableStateOf(prefs.getBoolean("search_sources_hint_hidden", false))

    /** The "Also search" chips under search results were closed; Home settings still has them. */
    var searchSourcesHintHidden: Boolean
        get() = _searchSourcesHintHidden
        set(value) {
            _searchSourcesHintHidden = value
            prefs.edit().putBoolean("search_sources_hint_hidden", value).apply()
        }

    /** Whether Android has been asked for [source]'s permission before (it stops asking after two no's). */
    fun askedFor(source: String): Boolean = prefs.getBoolean("asked_$source", false)

    fun noteAskedFor(source: String) {
        prefs.edit().putBoolean("asked_$source", true).apply()
    }

    /** Whether this app has offered to copy the other Aevum app's setup; it offers once. */
    var setupOfferDone: Boolean
        get() = prefs.getBoolean(SETUP_OFFER_DONE, false)
        set(value) {
            prefs.edit().putBoolean(SETUP_OFFER_DONE, value).apply()
        }

    /** Whether the sheet that asks for search's permissions together has been offered; it offers once. */
    var searchAccessOffered: Boolean
        get() = prefs.getBoolean(SEARCH_ACCESS_OFFERED, false)
        set(value) {
            prefs.edit().putBoolean(SEARCH_ACCESS_OFFERED, value).apply()
        }

    /**
     * Takes the other Aevum app's settings (setup copy). The shared ones become what they are there,
     * a missing one its default, except the icon theme, which an app from before it existed does
     * not have: this one keeps its own rather than being reset. Of the settings that belong to a
     * design, only [designKeys] (this app's own) are taken, and only those the other app has saved.
     * All through the setters, which the screen watches.
     */
    fun adopt(values: Bundle, designKeys: Set<String>) {
        iconShape = iconShapeOf(values.getString("icon_shape"))
        iconThemeOrNull(values.getString("icon_theme"))?.let { iconTheme = it }
        leftPage = leftPageOf(values.getString("left_page"))
        drawerOrder = drawerOrderOf(values.getString("drawer_order"))
        iconSize = values.getFloat("icon_size", DEFAULT_ICON_SIZE)
        saveIconSize()
        fun has(key: String) = key in designKeys && values.containsKey(key)
        if (has("glass_icons")) glassIcons = values.getBoolean("glass_icons")
        if (has("glass_clarity")) {
            glassClarity = values.getFloat("glass_clarity")
            saveGlassClarity()
        }
    }

    private companion object {
        const val DEFAULT_ICON_SIZE = 56f

        fun iconShapeOf(name: String?): IconShape = runCatching { IconShape.valueOf(name ?: "") }.getOrDefault(IconShape.Circle)

        fun leftPageOf(name: String?): LeftPage = runCatching { LeftPage.valueOf(name ?: "") }.getOrDefault(LeftPage.Off)

        fun drawerOrderOf(name: String?): DrawerOrder =
            runCatching { DrawerOrder.valueOf(name ?: "") }.getOrDefault(DrawerOrder.Alphabetical)
    }
}
