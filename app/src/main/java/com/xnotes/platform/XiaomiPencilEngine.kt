package com.xnotes.platform

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import com.xiaomi.touchservice.pencilengine.IPencilEngine
import com.xiaomi.touchservice.pencilengine.IPencilEngineCallback

/**
 * A session with HyperOS's on-device Pencil Engine, held only so the Xiaomi
 * Focus Pen Pro's double-press and barrel slides are delivered at all.
 *
 * Without this, ordinary Android input carries the pinch (194) and nothing
 * else: HyperOS keeps a list of packages that enabled barrel gestures and
 * checks which package has focus before dispatching double-tap (195) or
 * slides (196/197), vibration included. Binding the engine service under our
 * own package name, registering a callback and sending the enable command is
 * what puts this app on that list. The keys themselves then arrive at the
 * focused Activity like any other key; the callback is part of the session
 * and its events are not used.
 *
 * Verified by a device report in upstream #378 (Xiaomi Pad 9 Pro Max,
 * HyperOS 4.0.16.0, Android 17, engine 0.3.2): no root, no Xiaomi AAR, no SDK
 * authentication and no internet permission, and the only things sent are
 * this app's package name and an enable/disable request — never note or
 * stroke data. It is a vendor interface, so every step here fails soft: a
 * non-Xiaomi device, a missing service, a refused bind or a dead binder all
 * leave ordinary pen input, pinch included, exactly as it was.
 *
 * One session per activity. [start] and [stop] are idempotent, and binding
 * and registration are tracked apart so a half-open session still cleans up.
 */
class XiaomiPencilEngine(context: Context) {

    // The application context only: a session may outlive the moment of its asking, and a
    // remote Binder holding our callback must never pin an activity by the back door.
    private val context: Context = context.applicationContext

    private var engine: IPencilEngine? = null
    /** This instance lit [sessionActive]; only the lighter may put it out, so an outgoing
     *  activity's teardown cannot darken a session its replacement already lit. */
    private var lit = false
    private var bound = false
    private var registered = false
    private var wanted = false

    private val callback = object : IPencilEngineCallback.Stub() {
        // Barrel keys arrive at the window; nothing here is needed to act on them.
        override fun onEvent(type: Int, arg1: Int, arg2: Int) = Unit
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            val service = runCatching { IPencilEngine.Stub.asInterface(binder) }.getOrNull()
            if (service == null || !wanted) {
                // Stopped while the bind was in flight, or not the interface we declared.
                release()
                return
            }
            engine = service
            val enabled = runCatching {
                service.registerCallbackWithPackage(callback, context.packageName)
                registered = true
                service.sendCommand(COMMAND_BARREL_GESTURES, ENABLE)
            }
            enabled.onSuccess { result ->
                lit = true
                noteLit()
                Log.i(TAG, "barrel gestures enabled (engine ${engineVersion()}, result $result)")
            }.onFailure {
                Log.i(TAG, "Pencil Engine refused the session; pen keys stay as they were", it)
                release()
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            // The service died; Android keeps the binding and may reconnect us.
            engine = null
            registered = false
            if (lit) { lit = false; noteUnlit() }
        }

        override fun onBindingDied(name: ComponentName?) {
            // The binding is dead and Android will not rebind it for us; without clearing
            // the want, no later start() could ever ask again.
            wanted = false
            release()
        }

        override fun onNullBinding(name: ComponentName?) {
            // The service is there but hands back nothing to talk to: no session is
            // possible, and holding the inert binding until onStop helps nobody.
            wanted = false
            release()
        }
    }

    /** Ask HyperOS for barrel gestures while the editor is on screen. Xiaomi devices only. */
    fun start() {
        if (wanted || !isXiaomi()) return
        wanted = true
        val intent = Intent().setClassName(SERVICE_PACKAGE, SERVICE_CLASS)
        // A service that is not there (or not visible to us) is the normal case
        // on anything but a HyperOS tablet, not an error worth surfacing.
        bound = runCatching { context.bindService(intent, connection, Context.BIND_AUTO_CREATE) }
            .getOrDefault(false)
        if (!bound) {
            wanted = false
            // A refused bind can still leave the connection registered with the activity;
            // unbinding anyway is what keeps that from surfacing as a leaked connection.
            runCatching { context.unbindService(connection) }
            Log.i(TAG, "no Pencil Engine service to bind; pen keys stay as they were")
        }
    }

    /** Give the gestures back: disable, unregister, unbind, in that order. */
    fun stop() {
        wanted = false
        release()
    }

    private fun release() {
        if (lit) { lit = false; noteUnlit() }
        val service = engine
        engine = null
        if (service != null && registered) {
            runCatching { service.sendCommand(COMMAND_BARREL_GESTURES, DISABLE) }
            runCatching { service.unregisterCallback() }
        }
        registered = false
        if (bound) {
            bound = false
            runCatching { context.unbindService(connection) }
        }
    }

    private fun engineVersion(): String =
        runCatching { Settings.System.getString(context.contentResolver, "stylus_pencil_engine_version") }
            .getOrNull() ?: "unknown"

    companion object {
        private const val TAG = "XiaomiPencilEngine"
        private const val SERVICE_PACKAGE = "com.xiaomi.touchservice"
        private const val SERVICE_CLASS = "com.xiaomi.touchservice.pencilengine.PencilEngineManagerService"

        /** `sendCommand` operation for the barrel gestures, on engine 0.3.2. */
        private const val COMMAND_BARREL_GESTURES = 2
        private const val ENABLE = 1
        private const val DISABLE = 0

        /**
         * Whether this app currently holds an enabled session. Read by the key
         * handler to tell the pen's generic button codes from a gamepad's; one
         * activity holds at most one session, so one flag is the whole state.
         */
        @Volatile
        var sessionActive: Boolean = false
            private set

        // How many live instances hold the session lit. One activity's teardown must
        // not darken a session its replacement already lit, so the flag follows the
        // count, not any single instance's word.
        private var litCount = 0

        @Synchronized
        private fun noteLit() {
            litCount++
            sessionActive = true
        }

        @Synchronized
        private fun noteUnlit() {
            if (litCount > 0) litCount--
            if (litCount == 0) sessionActive = false
        }

        internal fun isXiaomi(manufacturer: String = Build.MANUFACTURER, brand: String = Build.BRAND): Boolean =
            manufacturer.equals("Xiaomi", ignoreCase = true) || brand.equals("Xiaomi", ignoreCase = true)
    }
}
