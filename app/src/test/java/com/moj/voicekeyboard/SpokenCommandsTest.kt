package com.moj.voicekeyboard

import org.junit.Assert.assertEquals
import org.junit.Test

class SpokenCommandsTest {

    @Test
    fun basicPunctuation() {
        assertEquals(
            "Hello world. How are you?",
            SpokenCommands.apply("hello world full stop how are you question mark"),
        )
    }

    @Test
    fun absorbsWhisperPunctuationAroundCommands() {
        assertEquals("Hello.\nThanks, Moj.", SpokenCommands.apply("Hello, full stop. New line. Thanks comma Moj."))
    }

    @Test
    fun newParagraphKeepsPrecedingPunctuation() {
        assertEquals("First point.\n\nSecond point", SpokenCommands.apply("First point. New paragraph second point"))
    }

    @Test
    fun semicolonIsNotAColon() {
        assertEquals("One; two: three", SpokenCommands.apply("one semicolon two colon three"))
    }

    @Test
    fun exclamationAndCapitalization() {
        assertEquals("Wow! That works", SpokenCommands.apply("wow exclamation mark that works"))
    }

    @Test
    fun leavesTextWithoutCommandsUntouched() {
        val s = "e.g. this stays exactly as it is"
        assertEquals(s, SpokenCommands.apply(s))
    }

    @Test
    fun doesNotMatchInsideWords() {
        assertEquals("Commas and colonoscopy", SpokenCommands.apply("Commas and colonoscopy"))
    }
}
