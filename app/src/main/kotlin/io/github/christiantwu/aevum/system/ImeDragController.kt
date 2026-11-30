package io.github.christiantwu.aevum.system

import android.graphics.Insets
import android.os.CancellationSignal
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimationControlListener
import android.view.WindowInsetsAnimationController
import android.view.animation.LinearInterpolator
import android.view.inputmethod.InputMethodManager

/**
 * Lets a gesture own the keyboard: while search is being pulled open the keyboard rises with the
 * finger, frame for frame, instead of playing its own animation after the fact.
 *
 * Call [update] with the reveal fraction on every frame and [finish] once the outcome is known.
 * If the system refuses control, or simply never answers (it can fail a request on its side
 * without calling back), the controller gives the request up and falls back to an ordinary show
 * or hide, so one lost request can never leave every later pull without a keyboard.
 */
class ImeDragController(private val view: View) {
    private var controller: WindowInsetsAnimationController? = null
    private var cancel: CancellationSignal? = null
    private var requestedAt = 0L
    private var fraction = 0f
    private var pendingFinish: Boolean? = null

    /** What was last asked for, so a controller that turns up too late is finished the same way. */
    private var wanted = false

    /** A request is out, answered or not. */
    val isActive: Boolean get() = cancel != null

    /** The system has handed the keyboard over and it is following [update]. */
    val isControlling: Boolean get() = controller.let { it != null && !it.isFinished && !it.isCancelled }

    val isImeVisible: Boolean
        get() = view.rootWindowInsets?.isVisible(WindowInsets.Type.ime()) == true

    fun begin() {
        val pending = cancel
        if (pending != null) {
            // Still waiting on an answer from long ago: the system has dropped it, so stop waiting.
            if (controller == null && SystemClock.uptimeMillis() - requestedAt > STALE_MS) abandon(pending) else return
        }
        val insetsController = view.windowInsetsController ?: return
        val signal = CancellationSignal()
        cancel = signal
        requestedAt = SystemClock.uptimeMillis()
        pendingFinish = null
        insetsController.controlWindowInsetsAnimation(
            WindowInsets.Type.ime(),
            -1,
            LinearInterpolator(),
            signal,
            object : WindowInsetsAnimationControlListener {
                override fun onReady(c: WindowInsetsAnimationController, types: Int) {
                    if (cancel !== signal) {
                        // Given up on already: settle it where the keyboard was last meant to be.
                        if (!c.isFinished && !c.isCancelled) c.finish(wanted)
                        return
                    }
                    controller = c
                    apply()
                    pendingFinish?.let { finish(it) }
                }

                override fun onFinished(c: WindowInsetsAnimationController) {
                    if (cancel === signal) reset()
                }

                override fun onCancelled(c: WindowInsetsAnimationController?) {
                    if (cancel !== signal) return
                    Log.d(TAG, "ime control cancelled, pendingFinish=$pendingFinish")
                    val wanted = pendingFinish
                    reset()
                    wanted?.let { fallback(it) }
                }
            },
        )
    }

    fun update(fraction: Float) {
        this.fraction = fraction.coerceIn(0f, 1f)
        apply()
    }

    /**
     * Ends the gesture with the keyboard [shown] or hidden. Under control, the keyboard settles
     * there itself; otherwise it is shown or hidden at once, without waiting for an answer the
     * system may never give.
     */
    fun finish(shown: Boolean) {
        wanted = shown
        val c = controller
        val pending = cancel
        when {
            c != null && !c.isFinished && !c.isCancelled -> c.finish(shown)
            c != null -> {
                reset()
                fallback(shown)
            }
            pending != null -> {
                // Asked for but never handed over. A just-made request still gets a moment.
                if (SystemClock.uptimeMillis() - requestedAt < GRACE_MS) {
                    pendingFinish = shown
                    view.postDelayed({ if (cancel === pending && controller == null) giveUp(pending) }, GRACE_MS)
                } else {
                    giveUp(pending)
                }
            }
            else -> fallback(shown)
        }
    }

    /** Shows the keyboard unless it is up or the system is moving it for us right now. */
    fun ensureShown() {
        if (isImeVisible || isControlling) return
        wanted = true
        cancel?.let { abandon(it) }
        fallback(shown = true)
    }

    private fun giveUp(pending: CancellationSignal) {
        Log.d(TAG, "ime control never arrived, showing=$wanted without it")
        abandon(pending)
        fallback(wanted)
    }

    private fun abandon(pending: CancellationSignal) {
        reset()
        runCatching { pending.cancel() }
    }

    private fun apply() {
        val c = controller ?: return
        if (c.isFinished || c.isCancelled) return
        val hidden = c.hiddenStateInsets.bottom
        val shown = c.shownStateInsets.bottom
        val bottom = (hidden + (shown - hidden) * fraction).toInt()
        c.setInsetsAndAlpha(Insets.of(0, 0, 0, bottom), 1f, fraction)
    }

    private fun fallback(shown: Boolean) {
        val insetsController = view.windowInsetsController ?: return
        if (!shown) {
            insetsController.hide(WindowInsets.Type.ime())
            return
        }
        insetsController.show(WindowInsets.Type.ime())
        // Right after focus moves, the show can land before the field's input connection exists
        // and be dropped; ask once more, the older way, if it has not started to rise by then.
        view.postDelayed({
            if (wanted && !isImeVisible && !isControlling) {
                view.windowInsetsController?.show(WindowInsets.Type.ime())
                view.context.getSystemService(InputMethodManager::class.java)?.showSoftInput(view, 0)
            }
        }, RETRY_MS)
    }

    private fun reset() {
        controller = null
        cancel = null
        pendingFinish = null
    }

    private companion object {
        const val TAG = "AevumIme"

        /** How long a release waits for a request the system has not answered yet. */
        const val GRACE_MS = 120L

        /** A request unanswered for this long is treated as lost. */
        const val STALE_MS = 600L

        /** When a plain show is checked on and, if nothing happened, made again. */
        const val RETRY_MS = 220L
    }
}
