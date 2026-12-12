package com.xnotes.platform

import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.ParcelFileDescriptor
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** The renderer runs without app permissions. Only the staged input and blank output cross Binder. */
class DocxService : Service() {
    private external fun convert(input: Int, output: Int): Boolean

    override fun onBind(intent: Intent): IBinder = Messenger(Handler(mainLooper) { request ->
        val reply = request.replyTo
        val data = request.data
        Thread(null, {
            val ok = runCatching {
                System.loadLibrary("xnotesdocx")
                @Suppress("DEPRECATION")
                val input = data.getParcelable<ParcelFileDescriptor>("input")!!
                @Suppress("DEPRECATION")
                val output = data.getParcelable<ParcelFileDescriptor>("output")!!
                convert(input.detachFd(), output.detachFd())
            }.getOrDefault(false)
            runCatching { reply.send(Message.obtain(null, if (ok) 1 else 0)) }
        }, "DOCX", 8L * 1024 * 1024).start()
        true
    }).binder
}

/** Called on the import IO worker. Unbinding also releases a stalled or cancelled isolated process. */
internal fun renderDocx(context: Context, source: File, pdf: File, cancelled: () -> Boolean): Boolean {
    val done = CountDownLatch(1)
    var success = false
    val reply = Messenger(Handler(Looper.getMainLooper()) {
        success = it.what == 1
        done.countDown()
        true
    })
    val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, service: IBinder) {
            runCatching {
                ParcelFileDescriptor.open(source, ParcelFileDescriptor.MODE_READ_ONLY).use { input ->
                    ParcelFileDescriptor.open(pdf, ParcelFileDescriptor.MODE_WRITE_ONLY).use { output ->
                        val request = Message.obtain()
                        request.replyTo = reply
                        request.data.putParcelable("input", input)
                        request.data.putParcelable("output", output)
                        Messenger(service).send(request)
                    }
                }
            }.onFailure { done.countDown() }
        }
        override fun onServiceDisconnected(name: ComponentName) = done.countDown()
        override fun onBindingDied(name: ComponentName) = done.countDown()
        override fun onNullBinding(name: ComponentName) = done.countDown()
    }
    if (!context.bindService(Intent(context, DocxService::class.java), connection, Context.BIND_AUTO_CREATE)) return false
    try {
        repeat(1200) {
            if (cancelled()) return false
            if (done.await(100, TimeUnit.MILLISECONDS)) return success
        }
        return false
    } finally {
        context.unbindService(connection)
    }
}
