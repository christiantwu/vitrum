package io.github.christiantwu.aevum.system

import android.content.ComponentName
import android.content.Intent
import android.graphics.RectF
import android.os.Bundle
import android.os.Message
import android.os.UserHandle
import android.util.Log

/**
 * The one hook the system launcher offers a third-party home app during the swipe-to-home
 * gesture. The home intent carries a callback; answering it with the on-screen bounds of the
 * closing app's icon makes the system shrink the app window into that icon instead of playing
 * its generic fade. Keys mirror AOSP Launcher3's GestureNavContract.
 */
object GestureNavContract {
    private const val TAG = "AevumNav"
    private const val EXTRA_GESTURE_CONTRACT = "gesture_nav_contract_v1"
    private const val EXTRA_ICON_POSITION = "gesture_nav_contract_icon_position"
    private const val EXTRA_ICON_SURFACE = "gesture_nav_contract_surface_control"
    private const val EXTRA_REMOTE_CALLBACK = "android.intent.extra.REMOTE_CALLBACK"

    /** @return true when the system asked for an icon position and got one. */
    fun answer(intent: Intent, iconBounds: (ComponentName, UserHandle) -> RectF?): Boolean {
        val extras = intent.getBundleExtra(EXTRA_GESTURE_CONTRACT)
        if (extras == null) {
            Log.d(TAG, "home intent without gesture contract")
            return false
        }
        intent.removeExtra(EXTRA_GESTURE_CONTRACT)
        val component = extras.getParcelable(Intent.EXTRA_COMPONENT_NAME, ComponentName::class.java)
        val user = extras.getParcelable(Intent.EXTRA_USER, UserHandle::class.java)
        val callback = extras.getParcelable(EXTRA_REMOTE_CALLBACK, Message::class.java)
        if (component == null || user == null || callback?.replyTo == null) {
            Log.d(TAG, "gesture contract incomplete: component=$component user=$user callback=$callback")
            return false
        }
        val bounds = iconBounds(component, user)
        if (bounds == null) {
            Log.d(TAG, "gesture contract for $component: no icon on screen")
            return false
        }
        val reply = Message.obtain().apply {
            copyFrom(callback)
            data = Bundle().apply {
                putParcelable(EXTRA_ICON_POSITION, bounds)
                putParcelable(EXTRA_ICON_SURFACE, null)
            }
        }
        val sent = runCatching { callback.replyTo.send(reply) }.isSuccess
        Log.d(TAG, "gesture contract for $component -> $bounds sent=$sent")
        return sent
    }
}
