package com.xnotes.platform

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import androidx.core.content.ContextCompat

/**
 * Hears the barrel double-tap of a OnePlus or OPPO pen (seen on the OnePlus Stylo 2 with a Pad 3).
 *
 * Such a pen sends its double-tap over Bluetooth to the system's pen service, which announces it as
 * a broadcast; no key or motion event ever reaches the window. Receiving it takes [PERMISSION], a
 * normal permission the system grants to any app that asks for it in its manifest. The pen service
 * holds it too, so it is also asked of the sender. On other devices nothing sends the broadcast.
 */
class OplusPenTaps(private val onDoubleTap: () -> Unit) {

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action == ACTION_DOUBLE_TAP) onDoubleTap()
        }
    }
    private var listening = false

    fun start(context: Context) {
        if (listening) return
        // Exported, since the sender is another app.
        ContextCompat.registerReceiver(
            context, receiver, IntentFilter(ACTION_DOUBLE_TAP), PERMISSION, null, ContextCompat.RECEIVER_EXPORTED,
        )
        listening = true
    }

    fun stop(context: Context) {
        if (!listening) return
        context.unregisterReceiver(receiver)
        listening = false
    }

    private companion object {
        const val ACTION_DOUBLE_TAP = "com.oplus.ipemanager.action.PENCIL_DOUBLE_CLICK"
        const val PERMISSION = "com.oplus.ipemanager.permission.receiver.DOUBLE_CLICK"
    }
}
