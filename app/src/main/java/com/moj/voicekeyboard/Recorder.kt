package com.moj.voicekeyboard

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.io.File

/**
 * Records mic audio to an AAC/.m4a file (small uploads, accepted by Whisper endpoints).
 * Polls amplitude to auto-stop after a stretch of silence that follows speech,
 * and enforces a hard maximum length.
 */
class Recorder(private val context: Context) {

    private var recorder: MediaRecorder? = null
    private var file: File? = null
    private val handler = Handler(Looper.getMainLooper())
    private var heardSpeech = false
    private var quietSinceMs = 0L
    private var startedAtMs = 0L
    private var onAutoStop: (() -> Unit)? = null

    val isRecording: Boolean get() = recorder != null

    /** Starts recording. [onAutoStop] fires (on main thread) when silence/max-length is reached. */
    fun start(onAutoStop: () -> Unit) {
        check(recorder == null) { "Already recording" }
        val out = File(context.cacheDir, "dictation.m4a").also { it.delete() }
        val r = if (Build.VERSION.SDK_INT >= 31) MediaRecorder(context) else @Suppress("DEPRECATION") MediaRecorder()
        try {
            r.setAudioSource(MediaRecorder.AudioSource.VOICE_RECOGNITION)
            r.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            r.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            r.setAudioChannels(1)
            r.setAudioSamplingRate(16_000)
            r.setAudioEncodingBitRate(32_000)
            r.setOutputFile(out.absolutePath)
            r.prepare()
            r.start()
        } catch (e: Exception) {
            r.release()
            throw e
        }
        recorder = r
        file = out
        this.onAutoStop = onAutoStop
        heardSpeech = false
        startedAtMs = now()
        quietSinceMs = startedAtMs
        handler.postDelayed(poll, POLL_MS)
    }

    /** Stops recording and returns the audio file, or null if nothing usable was recorded. */
    fun stop(): File? {
        handler.removeCallbacks(poll)
        val r = recorder ?: return null
        recorder = null
        onAutoStop = null
        val ok = try {
            r.stop(); true
        } catch (e: RuntimeException) {
            false // stop() throws if no valid audio was captured (e.g. stopped instantly)
        } finally {
            r.release()
        }
        val f = file
        file = null
        return if (ok && f != null && f.length() > 0) f else null
    }

    /** Stops and discards. */
    fun cancel() {
        stop()?.delete()
    }

    private val poll = object : Runnable {
        override fun run() {
            val r = recorder ?: return
            val amp = try { r.maxAmplitude } catch (e: Exception) { 0 }
            val t = now()
            if (amp > SPEECH_AMPLITUDE) {
                heardSpeech = true
                quietSinceMs = t
            }
            val silenceDone = heardSpeech && t - quietSinceMs > SILENCE_STOP_MS
            val tooLong = t - startedAtMs > MAX_RECORDING_MS
            if (silenceDone || tooLong) {
                onAutoStop?.invoke()
            } else {
                handler.postDelayed(this, POLL_MS)
            }
        }
    }

    private fun now() = System.currentTimeMillis()

    companion object {
        private const val POLL_MS = 150L
        private const val SPEECH_AMPLITUDE = 2_000 // MediaRecorder.maxAmplitude range is 0..32767
        private const val SILENCE_STOP_MS = 2_500L
        private const val MAX_RECORDING_MS = 5 * 60_000L
    }
}
