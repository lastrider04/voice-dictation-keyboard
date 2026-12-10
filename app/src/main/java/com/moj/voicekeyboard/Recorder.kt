package com.moj.voicekeyboard

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.os.Handler
import android.os.Looper
import java.io.File
import java.io.RandomAccessFile

/**
 * Records 16 kHz mono 16-bit PCM to a .wav file. WAV is accepted by every Whisper-style endpoint
 * and by Gemini's `input_audio` (≈1.9 MB per minute).
 * Auto-stops after ~3 s of silence that follows speech (see [SilenceDetector]), and enforces a
 * hard maximum length.
 */
class Recorder(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())

    @Volatile private var running = false
    /** While paused the mic stays open, but nothing is recorded and silence doesn't end the recording. */
    @Volatile var paused = false
    private var thread: Thread? = null
    private var file: File? = null
    private var dataBytes = 0L
    private var failed = false

    val isRecording: Boolean get() = thread != null

    /**
     * Starts recording. [onAutoStop] fires on the main thread when silence/max-length is reached;
     * the caller should then call [stop]. [onLevel] (optional) gets the input level, 0..1, on the
     * main thread about 20 times a second, for a live waveform.
     */
    @SuppressLint("MissingPermission") // checked by the caller before starting
    fun start(onAutoStop: () -> Unit, onLevel: ((Float) -> Unit)? = null, silenceStopMs: Long = 3_000L) {
        check(thread == null) { "Already recording" }
        val minBuf = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        if (minBuf <= 0) throw IllegalStateException("Unsupported audio format")
        val bufSize = maxOf(minBuf, SAMPLE_RATE / 5 * 2) // ≥200 ms
        val record = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, bufSize,
        )
        if (record.state != AudioRecord.STATE_INITIALIZED) {
            record.release()
            throw IllegalStateException("Microphone unavailable")
        }
        val out = File(context.cacheDir, "dictation.wav").also { it.delete() }
        val raf = RandomAccessFile(out, "rw")
        raf.write(ByteArray(WAV_HEADER_SIZE)) // placeholder, filled in on stop
        try {
            record.startRecording()
        } catch (e: Exception) {
            raf.close(); record.release()
            throw e
        }

        file = out
        dataBytes = 0
        failed = false
        paused = false
        running = true
        thread = Thread({ loop(record, raf, onAutoStop, onLevel, silenceStopMs) }, "recorder").apply { start() }
    }

    private fun loop(record: AudioRecord, raf: RandomAccessFile, onAutoStop: () -> Unit, onLevel: ((Float) -> Unit)?, silenceStopMs: Long) {
        val buf = ShortArray(SAMPLE_RATE / 20) // 50 ms
        val bytes = ByteArray(buf.size * 2)
        val silence = SilenceDetector(stopAfterMs = silenceStopMs)
        var totalMs = 0L
        var autoStopSent = false
        var wasPaused = false
        try {
            while (running) {
                val n = record.read(buf, 0, buf.size)
                if (n < 0) { failed = true; break }
                if (n == 0) continue
                if (paused) {
                    // Keep the mic open (instant resume) but record nothing and don't auto-stop.
                    wasPaused = true
                    onLevel?.let { cb -> main.post { cb(0f) } }
                    continue
                }
                if (wasPaused) { silence.resetQuiet(); wasPaused = false }
                onLevel?.let { cb -> val lvl = level(SilenceDetector.rms(buf, n)); main.post { cb(lvl) } }
                for (i in 0 until n) {
                    val s = buf[i].toInt()
                    bytes[2 * i] = (s and 0xFF).toByte()
                    bytes[2 * i + 1] = (s shr 8 and 0xFF).toByte()
                }
                raf.write(bytes, 0, n * 2)
                dataBytes += n * 2

                val chunkMs = n * 1000L / SAMPLE_RATE
                totalMs += chunkMs
                val silent = silence.feed(buf, n, chunkMs)
                if (!autoStopSent && (silent || totalMs > MAX_RECORDING_MS)) {
                    autoStopSent = true
                    main.post(onAutoStop)
                }
            }
        } catch (e: Exception) {
            failed = true
        } finally {
            try { record.stop() } catch (_: Exception) {}
            record.release()
            try { writeHeader(raf, dataBytes) } catch (_: Exception) { failed = true }
            raf.close()
        }
    }

    /** Stops recording and returns the WAV file, or null if nothing usable was recorded. */
    fun stop(): File? {
        val t = thread ?: return null
        running = false
        t.join(2_000)
        thread = null
        val f = file
        file = null
        val minBytes = SAMPLE_RATE * 2 * MIN_RECORDING_MS / 1000
        return if (!failed && f != null && dataBytes >= minBytes) f else { f?.delete(); null }
    }

    /** Maps RMS to 0..1 on a log scale (about -55 dB to -10 dB of full scale). */
    private fun level(rms: Double): Float {
        val db = 20 * kotlin.math.log10((rms / 32767.0).coerceAtLeast(1e-6))
        return ((db + 55) / 45).toFloat().coerceIn(0f, 1f)
    }

    /** Stops and discards. */
    fun cancel() {
        stop()?.delete()
    }

    private fun writeHeader(raf: RandomAccessFile, dataLen: Long) {
        val byteRate = SAMPLE_RATE * 2
        val h = java.nio.ByteBuffer.allocate(WAV_HEADER_SIZE).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        h.put("RIFF".toByteArray()); h.putInt((36 + dataLen).toInt()); h.put("WAVE".toByteArray())
        h.put("fmt ".toByteArray()); h.putInt(16); h.putShort(1); h.putShort(1)
        h.putInt(SAMPLE_RATE); h.putInt(byteRate); h.putShort(2); h.putShort(16)
        h.put("data".toByteArray()); h.putInt(dataLen.toInt())
        raf.seek(0)
        raf.write(h.array())
    }

    companion object {
        private const val SAMPLE_RATE = 16_000
        private const val WAV_HEADER_SIZE = 44
        private const val MAX_RECORDING_MS = 5 * 60_000L
        private const val MIN_RECORDING_MS = 300
    }
}
