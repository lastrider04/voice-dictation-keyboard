package com.moj.voicekeyboard

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

class SilenceDetectorTest {

    private val frame = 1_600 // 100 ms at 16 kHz
    private val rnd = Random(1)

    private fun noise(level: Int) = ShortArray(frame) { (rnd.nextInt(-level, level + 1)).toShort() }
    private fun tone(amplitude: Int) = ShortArray(frame) { (amplitude * sin(2 * PI * 220 * it / 16_000.0)).toInt().toShort() }

    /** Feeds [frames] copies of the generator; returns the index of the frame that triggered a stop, or -1. */
    private fun SilenceDetector.run(frames: Int, gen: () -> ShortArray): Int {
        repeat(frames) { if (feed(gen(), frame, 100)) return it }
        return -1
    }

    @Test fun `never stops before any speech`() {
        val d = SilenceDetector()
        assertTrue(d.run(100) { noise(40) } == -1)
        assertFalse(d.heardSpeech)
    }

    @Test fun `quiet speech in a quiet room is not mistaken for silence`() {
        // The old fixed peak threshold (2000) treated this as silence and stopped mid-sentence.
        val d = SilenceDetector()
        d.run(10) { noise(30) }
        assertTrue(d.run(60) { tone(700) } == -1)
        assertTrue(d.heardSpeech)
    }

    @Test fun `short pauses between words keep recording`() {
        val d = SilenceDetector()
        d.run(5) { noise(30) }
        repeat(5) {
            assertTrue(d.run(15) { tone(3_000) } == -1)
            assertTrue(d.run(20) { noise(30) } == -1) // 2 s pause
        }
    }

    @Test fun `stops after three seconds of silence following speech`() {
        val d = SilenceDetector()
        d.run(5) { noise(30) }
        d.run(20) { tone(3_000) }
        val stopAt = d.run(50) { noise(30) }
        assertTrue("stopped at frame $stopAt", stopAt in 29..30)
    }

    @Test fun `steady background noise is learned and still lets it stop`() {
        val d = SilenceDetector()
        d.run(10) { noise(30) }
        d.run(20) { tone(4_000) }
        // A loud fan starts after speaking: it must not keep the mic open forever.
        val stopAt = d.run(400) { noise(2_500) }
        assertTrue("stopped at frame $stopAt", stopAt in 0..300)
    }

    @Test fun `a minute of talking without pauses never stops`() {
        val d = SilenceDetector()
        d.run(5) { noise(30) }
        var i = 0
        // Syllables: three loud frames, then one softer frame (no real pause).
        assertTrue(d.run(600) { if (i++ % 4 == 3) tone(500) else tone(3_000) } == -1)
    }

    @Test fun `a single click is not speech`() {
        val d = SilenceDetector()
        d.run(10) { noise(30) }
        d.feed(tone(20_000), frame, 100)
        assertTrue(d.run(60) { noise(30) } == -1)
    }
}
