package io.github.christiantwu.aevum

import android.graphics.Color
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.lifecycle.lifecycleScope
import io.github.christiantwu.aevum.data.PendingPin
import io.github.christiantwu.aevum.data.ProfileKind
import io.github.christiantwu.aevum.ui.AevumTheme
import io.github.christiantwu.aevum.ui.PIN_PROMPT_ICON
import io.github.christiantwu.aevum.ui.PinPrompt
import io.github.christiantwu.aevum.ui.skin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Where Android sends another app's request to put something on the home screen: a browser's "Add
 * to Home screen" for a website, a contact from a dialler. Only the default home app is asked. It
 * comes up over the app that asked, says what would be added, and adds it only on a tap: an app
 * must not be able to fill the home screen by itself.
 *
 * Its own activity, not the home screen's: Android starts it in a task it clears first, which
 * would throw the home screen away and build it again.
 */
class PinActivity : ComponentActivity() {
    private val env get() = (application as AevumApp).env

    /**
     * Add was tapped and Android is answering: a second tap must not add it twice, and nothing may
     * close the panel until the answer is in and the shortcut placed.
     */
    private var answering by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
        )
        super.onCreate(savedInstanceState)
        // Any app can send a request here, and reading it means waiting on that app, so it is read
        // away from the main thread. Nothing is shown until it has been: a request that is not one
        // closes this without a word. One that could not be read because others are stuck says so,
        // or a real request would seem to be ignored.
        lifecycleScope.launch {
            val pin = env.repo.pinRequest(intent)
            if (pin == null && env.repo.pinRequestsJammed) {
                Toast.makeText(this@PinActivity, "Could not add to home screen", Toast.LENGTH_SHORT).show()
            }
            // Nothing from Private Space goes on the home screen, which is in view while it is locked.
            if (pin == null || pin.preview.profile == ProfileKind.Private) {
                finish()
                return@launch
            }
            val source = withContext(Dispatchers.IO) { env.repo.appLabel(pin.preview.component.packageName, pin.preview.user) }
            show(pin, source)
        }
    }

    private fun show(pin: PendingPin, source: String?) {
        val info = pin.info
        // The app that asked stays in view behind, dimmed and out of focus, so the panel reads
        // over whatever page it is on. Where the system has window blur off, the dimming alone.
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND or WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
        window.setDimAmount(0.6f)
        window.attributes = window.attributes.apply { blurBehindRadius = (24 * resources.displayMetrics.density).toInt() }

        setContent {
            AevumTheme(env.prefs) {
                CompositionLocalProvider(LocalAevum provides env) {
                    val sizePx = with(LocalDensity.current) { PIN_PROMPT_ICON.roundToPx() }
                    val style = skin.iconAccent
                    val shape = env.prefs.iconShape
                    val icon by produceState<ImageBitmap?>(null, shape, sizePx, style) {
                        val drawable = withContext(Dispatchers.IO) { env.repo.shortcutIcon(info, resources.displayMetrics.densityDpi) }
                        value = drawable?.let { env.icons.renderDrawable(it, info.`package`, shape, sizePx, style) }
                    }
                    BackHandler(enabled = answering) {}
                    PinPrompt(
                        name = pin.preview.label,
                        source = source,
                        icon = icon,
                        onAdd = { add(pin) },
                        onCancel = { if (!answering) finish() },
                    )
                }
            }
        }
    }

    private fun add(pin: PendingPin) {
        if (answering) return
        answering = true
        lifecycleScope.launch {
            val placed = env.home.addPinned(pin)
            Toast.makeText(
                this@PinActivity,
                if (placed) "Added to home screen" else "Could not add to home screen",
                Toast.LENGTH_SHORT,
            ).show()
            finish()
        }
    }
}
