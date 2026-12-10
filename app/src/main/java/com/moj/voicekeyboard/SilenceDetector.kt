package com.moj.voicekeyboard

import kotlin.math.sqrt

/**
 * Decides when dictation has finished: after [stopAfterMs] of continuous non-speech that follows
 * real speech.
 *
 * Speech vs silence is judged against an adaptive noise floor rather than a fixed level, so quiet
 * speech in a quiet room isn't mistaken for silence (which cut dictation off mid-sentence), and
 * steady background noise (fan, traffic) is learned as "silence" instead of keeping the mic open
 * forever. Feed it consecutive PCM frames (≈100 ms each).
 */
class SilenceDetector(
    private val stopAfterMs: Long = 3_000,
    /** Speech must total at least this long before silence can end the recording (ignores clicks). */
    private val minSpeechMs: Long = 300,
) {
    private var floor = -1.0
    private var speechMs = 0L
    private var quietMs = 0L

    /** True once speech has been heard. */
    val heardSpeech: Boolean get() = speechMs >= minSpeechMs

    /** Returns true when the recording should stop. */
    fun feed(samples: ShortArray, count: Int, frameMs: Long): Boolean {
        if (count <= 0) return false
        val level = rms(samples, count)
        if (floor < 0) floor = level
        val speech = level > threshold()
        if (speech) {
            speechMs += frameMs
            quietMs = 0
            // Rise slowly, so constant loud noise eventually becomes the floor, but speech doesn't.
            floor += (level - floor) * RISE
        } else {
            quietMs += frameMs
            // Track downward quickly; upward a little faster than during speech.
            floor += (level - floor) * if (level < floor) FALL else SETTLE
        }
        return heardSpeech && quietMs >= stopAfterMs
    }

    /** Restarts the silence count, e.g. after a pause, so resuming doesn't stop at once. */
    fun resetQuiet() { quietMs = 0 }

    /** Current speech threshold (exposed for tests). */
    fun threshold(): Double = maxOf(floor * SPEECH_RATIO, MIN_SPEECH_RMS)

    companion object {
        /** Speech must be ~10 dB above the noise floor… */
        private const val SPEECH_RATIO = 3.0
        /** …and above an absolute minimum (of 32767), so a dead-silent room doesn't make hiss "speech". */
        private const val MIN_SPEECH_RMS = 150.0
        private const val FALL = 0.5
        private const val SETTLE = 0.1
        private const val RISE = 0.01

        fun rms(samples: ShortArray, count: Int): Double {
            var sum = 0.0
            for (i in 0 until count) {
                val s = samples[i].toDouble()
                sum += s * s
            }
            return sqrt(sum / count)
        }
    }
}
