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
    fun startAgainDropsEverythingBefore() {
        assertEquals("Hi Sam, are you free Monday?", SpokenCommands.apply("Hey so um, no, start again. Hi Sam, are you free Monday?"))
        assertEquals("Third try.", SpokenCommands.apply("One. Start over. Two. Let me start again, third try."))
    }

    @Test
    fun scratchThatRemovesThePreviousSentence() {
        assertEquals(
            "I'll be there at six. Bring snacks.",
            SpokenCommands.apply("I'll be there at six. I might be late. Scratch that. Bring snacks."),
        )
    }

    @Test
    fun scratchThatInOneSentenceRemovesTheLastClause() {
        assertEquals("Thanks for coming, see you soon.", SpokenCommands.apply("Thanks for coming, it was boring, delete that, see you soon."))
    }

    @Test
    fun scratchThatAtTheStartLeavesTheRest() {
        assertEquals("Hello there.", SpokenCommands.apply("Something wrong. Scratch that. Hello there."))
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
