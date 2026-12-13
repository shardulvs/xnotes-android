package com.xnotes.platform

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File
import java.io.FileOutputStream

class AudioRecorder(private val context: Context, val file: File) {

    private var recorder: MediaRecorder? = null
    private var out: FileOutputStream? = null

    fun start(): Boolean {
        release()
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        return try {
            val stream = FileOutputStream(file, true)
            out = stream
            r.setAudioSource(MediaRecorder.AudioSource.MIC)
            r.setOutputFormat(MediaRecorder.OutputFormat.AAC_ADTS)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(SAMPLE_RATE)
            r.setAudioEncodingBitRate(BIT_RATE)
            r.setOutputFile(stream.fd)
            r.prepare()
            r.start()
            recorder = r
            true
        } catch (_: Exception) {
            runCatching { r.release() }
            runCatching { out?.close() }
            out = null
            false
        }
    }

    fun pause(): Boolean {
        val r = recorder ?: return false
        return try {
            r.pause()
            true
        } catch (_: Exception) {
            release()
            false
        }
    }

    fun resume(): Boolean {
        val r = recorder ?: return start()
        return try {
            r.resume()
            true
        } catch (_: Exception) {
            start()
        }
    }

    fun level(): Float = runCatching { (recorder?.maxAmplitude ?: 0) / 32767f }.getOrDefault(0f).coerceIn(0f, 1f)

    fun stop() = release()

    private fun release() {
        recorder?.let { r ->
            runCatching { r.stop() }
            runCatching { r.release() }
        }
        recorder = null
        runCatching { out?.close() }
        out = null
    }

    companion object {
        const val SAMPLE_RATE = 44_100
        const val BIT_RATE = 64_000
    }
}
