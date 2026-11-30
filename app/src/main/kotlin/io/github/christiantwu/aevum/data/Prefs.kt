package io.github.christiantwu.aevum.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.christiantwu.aevum.icons.IconShape
import android.os.Bundle

/** What sits to the left of the first home page. */
enum class LeftPage(val label: String) { Off("Off"), Widgets("Widgets"), Feed("Feed") }

/** How the launcher lists apps: A to Z, or in the user's own categories. */
enum class DrawerOrder(val label: String) { Alphabetical("Alphabetical"), Categories("Categories") }

val ICON_SIZE_RANGE = 44f..72f

/** Saved once this app has offered to copy the other Aevum app's setup: it offers once. */
internal const val SETUP_OFFER_DONE = "setup_offer_done"

class Prefs(context: Context) {
    private val prefs = context.getSharedPreferences("prefs", Context.MODE_PRIVATE)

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

    private var _themedIcons by mutableStateOf(prefs.getBoolean("themed_icons", true))
    /** Aevum (Material You) only: apps that offer one get a single-colour icon in its palette. */
    var themedIcons: Boolean
        get() = _themedIcons
        set(value) {
            _themedIcons = value
            prefs.edit().putBoolean("themed_icons", value).apply()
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

    /**
     * Takes the other Aevum app's settings (setup copy). The shared ones become what they are there,
     * a missing one its default; of the settings that belong to a design, only [designKeys] (this
     * app's own) are taken, and only those the other app has saved. All through the setters, which
     * the screen watches.
     */
    fun adopt(values: Bundle, designKeys: Set<String>) {
        iconShape = iconShapeOf(values.getString("icon_shape"))
        leftPage = leftPageOf(values.getString("left_page"))
        drawerOrder = drawerOrderOf(values.getString("drawer_order"))
        iconSize = values.getFloat("icon_size", DEFAULT_ICON_SIZE)
        saveIconSize()
        fun has(key: String) = key in designKeys && values.containsKey(key)
        if (has("themed_icons")) themedIcons = values.getBoolean("themed_icons")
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
