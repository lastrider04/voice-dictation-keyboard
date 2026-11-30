package com.moj.voicekeyboard

import com.moj.voicekeyboard.Markup.Span
import com.moj.voicekeyboard.Markup.Style
import org.junit.Assert.assertEquals
import org.junit.Test

class MarkupTest {

    @Test
    fun parsesBoldItalicStrike() {
        val p = Markup.parse("Please **call me** _now_ ~~maybe~~")
        assertEquals("Please call me now maybe", p.text)
        assertEquals(
            listOf(Span(7, 14, Style.BOLD), Span(15, 18, Style.ITALIC), Span(19, 24, Style.STRIKE)),
            p.spans,
        )
    }

    @Test
    fun parsesNested() {
        val p = Markup.parse("**very _important_ thing**")
        assertEquals("very important thing", p.text)
        assertEquals(listOf(Span(0, 20, Style.BOLD), Span(5, 14, Style.ITALIC)), p.spans)
    }

    @Test
    fun leavesSnakeCaseAndLoneStarsAlone() {
        val p = Markup.parse("use my_var_name and 5 * 3 = 15")
        assertEquals("use my_var_name and 5 * 3 = 15", p.text)
        assertEquals(emptyList<Span>(), p.spans)
    }

    @Test
    fun bulletsBecomeDotsInRichAndPlain() {
        assertEquals("Shopping:\n• milk\n• eggs", Markup.toPlain("Shopping:\n- milk\n- **eggs**"))
    }

    @Test
    fun whatsAppMarkers() {
        assertEquals(
            "*urgent* _soon_ ~old~\n- item",
            Markup.toWhatsApp("**urgent** *soon* ~~old~~\n- item"),
        )
    }

    @Test
    fun markdownNormalizesItalicAndNests() {
        assertEquals("**a _b_**\n- x", Markup.toMarkdown("**a *b***\n- x"))
    }

    @Test
    fun autoStylePerApp() {
        assertEquals(FormatStyle.WHATSAPP, FormatStyle.resolve(FormatStyle.AUTO, "com.whatsapp"))
        assertEquals(FormatStyle.MARKDOWN, FormatStyle.resolve(FormatStyle.AUTO, "org.telegram.messenger"))
        assertEquals(FormatStyle.RICH, FormatStyle.resolve(FormatStyle.AUTO, "com.google.android.gm"))
        assertEquals(FormatStyle.PLAIN, FormatStyle.resolve(FormatStyle.PLAIN, "com.whatsapp"))
    }

    @Test
    fun leadingSpaceRules() {
        assertEquals(true, Dictation.needsLeadingSpace("Hi", "there"))
        assertEquals(false, Dictation.needsLeadingSpace("Hi", ". Next"))
        assertEquals(false, Dictation.needsLeadingSpace("Hi ", "there"))
        assertEquals(false, Dictation.needsLeadingSpace("", "there"))
        assertEquals(false, Dictation.needsLeadingSpace("Hi", "\nthere"))
    }
}
