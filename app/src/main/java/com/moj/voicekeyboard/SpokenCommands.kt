package com.moj.voicekeyboard

/**
 * Turns spoken punctuation ("full stop", "comma", "new line", …) into the real thing.
 * Used on raw transcripts when LLM cleanup is off; with cleanup on, the LLM handles these
 * in context (see [SpeechApi.DICTATION_RULES]) so "came to a full stop" stays literal.
 *
 * Whisper often decorates the spoken command with its own punctuation ("Hello, full stop."),
 * so punctuation right around a command is absorbed.
 */
object SpokenCommands {

    private const val CAP = '\u0000' // marks "capitalize the next word"

    private class Rule(phrase: String, val replacement: String, absorbBefore: Boolean, val capitalizeNext: Boolean) {
        val regex = Regex(
            (if (absorbBefore) "[,.;:!?]*\\s*" else "[ \\t]*") + "\\b(?:$phrase)\\b[,.;:!?]*",
            RegexOption.IGNORE_CASE,
        )
    }

    private val rules = listOf(
        // Line breaks keep whatever punctuation preceded them.
        Rule("new paragraph", "\n\n", absorbBefore = false, capitalizeNext = true),
        Rule("new line|newline", "\n", absorbBefore = false, capitalizeNext = true),
        Rule("full stop", ".", absorbBefore = true, capitalizeNext = true),
        Rule("question mark", "?", absorbBefore = true, capitalizeNext = true),
        Rule("exclamation (?:mark|point)", "!", absorbBefore = true, capitalizeNext = true),
        Rule("semicolon|semi colon", ";", absorbBefore = true, capitalizeNext = false),
        Rule("colon", ":", absorbBefore = true, capitalizeNext = false),
        Rule("comma", ",", absorbBefore = true, capitalizeNext = false),
    )

    fun apply(text: String): String {
        var s = text
        for (rule in rules) {
            val rep = rule.replacement + (if (rule.capitalizeNext) CAP.toString() else "") +
                (if (rule.replacement.endsWith("\n")) "" else " ")
            s = rule.regex.replace(s) { rep }
        }
        if (s == text) return text
        // Capitalize the first lowercase letter after a sentence-ending command.
        s = Regex("$CAP[\\s$CAP]*(\\p{Ll})").replace(s) { m ->
            m.value.dropLast(1) + m.groupValues[1].uppercase()
        }
        s = s.replace(CAP.toString(), "")
        s = s.replace(Regex("[ \\t]+([.,;:!?])"), "$1") // no space before punctuation
        s = s.replace(Regex("[ \\t]*\n[ \\t]*"), "\n") // no spaces around line breaks
        s = s.replace(Regex("[ \\t]{2,}"), " ")
        s = s.trim(' ', '\t')
        // Sentence start of the whole text.
        return s.replaceFirstChar { it.uppercaseChar() }
    }
}
