package com.xnotes.platform.sync

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.ServiceCompat

/**
 * Keeps the process alive while [SyncEngine] sends what was let go as xnotes left the screen, which
 * Android allows only a foreground service, showing itself: the Syncing notes notification.
 */
class SyncService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        SyncEngine.init(this)
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        // Once asked to start in the foreground it has to, even with nothing left to do.
        val shown = runCatching { ServiceCompat.startForeground(this, NOTIFICATION_ID, SyncEngine.notification(this), type) }.isSuccess
        if (shown) SyncEngine.attached(this) else finish()
        return START_NOT_STICKY
    }

    /** Android's daily allowance for this kind of service has run out: the rest waits for the next launch. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        finish()
    }

    override fun onDestroy() {
        SyncEngine.detached(this)
        super.onDestroy()
    }

    internal fun finish() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private companion object {
        const val NOTIFICATION_ID = 43
    }
}
