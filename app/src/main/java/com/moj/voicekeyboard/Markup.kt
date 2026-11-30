package com.moj.voicekeyboard

/**
 * The small markup vocabulary the cleanup LLM may emit for spoken formatting commands:
 * `**bold**`, `_italic_` (or `*italic*`), `~~strike~~`, and `- ` bullet lines.
 * Converted per target app: real rich text, Markdown, WhatsApp markers, or plain text.
 */
enum class FormatStyle(val label: String) {
    AUTO("Auto (per app)"),
    RICH("Rich text (bold/italic where the app supports it)"),
    MARKDOWN("Markdown (**bold**, _italic_)"),
    WHATSAPP("WhatsApp style (*bold*, _italic_, ~strike~)"),
    PLAIN("Plain text (drop formatting)"),
    ;

    companion object {
        fun fromName(name: String?) = entries.firstOrNull { it.name == name } ?: AUTO

        private val WHATSAPP_LIKE = setOf("com.whatsapp", "com.whatsapp.w4b", "org.thoughtcrime.securesms")
        private val MARKDOWN_LIKE = setOf(
            "org.telegram.messenger", "org.telegram.messenger.web", "com.discord", "com.Slack",
            "md.obsidian", "net.gsantner.markor", "com.github.android",
        )

        /** What [AUTO] means for an app. */
        fun resolve(style: FormatStyle, packageName: String?): FormatStyle = when {
            style != AUTO -> style
            packageName in WHATSAPP_LIKE -> WHATSAPP
            packageName in MARKDOWN_LIKE -> MARKDOWN
            else -> RICH
        }
    }
}

object Markup {
    enum class Style { BOLD, ITALIC, STRIKE }

    data class Span(val start: Int, val end: Int, val style: Style)
    data class Parsed(val text: String, val spans: List<Span>)

    private class Pattern(val regex: Regex, val open: Int, val close: Int, val style: Style)

    private val patterns = listOf(
        Pattern(Regex("""\*\*(?=\S)(.+?)(?<=\S)\*\*"""), 2, 2, Style.BOLD),
        Pattern(Regex("""~~(?=\S)(.+?)(?<=\S)~~"""), 2, 2, Style.STRIKE),
        Pattern(Regex("""(?<![\w_])_(?=\S)(.+?)(?<=\S)_(?![\w_])"""), 1, 1, Style.ITALIC),
        Pattern(Regex("""(?<![\w*])\*(?=[^\s*])(.+?)(?<=[^\s*])\*(?![\w*])"""), 1, 1, Style.ITALIC),
    )

    private val bulletLine = Regex("""(?m)^([ \t]*)[-*] (?=\S)""")

    /** Strips markers, returning plain text plus style ranges. `- ` bullets become `• `. */
    fun parse(input: String): Parsed {
        var text = bulletLine.replace(input) { it.groupValues[1] + "• " }
        val spans = mutableListOf<Span>()
        while (true) {
            // Earliest match first, so outer markers are handled before inner ones.
            val (p, m) = patterns.mapNotNull { p -> p.regex.find(text)?.let { p to it } }
                .minByOrNull { it.second.range.first } ?: break
            val start = m.range.first
            val endExcl = m.range.last + 1
            val inner = m.groupValues[1]
            fun map(pos: Int): Int = when {
                pos <= start -> pos
                pos >= endExcl -> pos - p.open - p.close
                pos <= start + p.open -> start
                pos >= endExcl - p.close -> start + inner.length
                else -> pos - p.open
            }
            for (i in spans.indices) spans[i] = spans[i].copy(start = map(spans[i].start), end = map(spans[i].end))
            text = text.substring(0, start) + inner + text.substring(endExcl)
            spans += Span(start, start + inner.length, p.style)
        }
        return Parsed(text, spans.filter { it.end > it.start })
    }

    /** Converts to WhatsApp markers: *bold*, _italic_, ~strike~. */
    fun toWhatsApp(input: String): String {
        val parsed = parse(protectBullets(input))
        return render(unprotectBullets(parsed.text), parsed.spans) { style ->
            when (style) { Style.BOLD -> "*"; Style.ITALIC -> "_"; Style.STRIKE -> "~" }
        }
    }

    /** Normalizes to Markdown: **bold**, _italic_, ~~strike~~ (bullets stay as `- `). */
    fun toMarkdown(input: String): String {
        val parsed = parse(protectBullets(input))
        return render(unprotectBullets(parsed.text), parsed.spans) { style ->
            when (style) { Style.BOLD -> "**"; Style.ITALIC -> "_"; Style.STRIKE -> "~~" }
        }
    }

    fun toPlain(input: String): String = parse(input).text

    // Keep "- " list markers out of the bullet→• conversion for marker-based outputs.
    private const val BULLET_PLACEHOLDER = '\u0001'
    private fun protectBullets(s: String) = bulletLine.replace(s) { it.groupValues[1] + BULLET_PLACEHOLDER }
    private fun unprotectBullets(s: String) = s.replace(BULLET_PLACEHOLDER.toString(), "- ")

    private fun render(text: String, spans: List<Span>, marker: (Style) -> String): String {
        // Insert markers from the end so offsets stay valid. At equal positions the marker inserted
        // last ends up leftmost: openings go in before closings, outer openings last, inner closings last.
        data class Ins(val pos: Int, val s: String, val closing: Boolean, val order: Int)
        val ins = spans.flatMapIndexed { i, sp ->
            listOf(Ins(sp.start, marker(sp.style), false, i), Ins(sp.end, marker(sp.style), true, i))
        }.sortedWith(
            compareByDescending<Ins> { it.pos }.thenBy { it.closing }.thenBy { if (it.closing) it.order else -it.order },
        )
        val sb = StringBuilder(text)
        for (i in ins) sb.insert(i.pos, i.s)
        return sb.toString()
    }
}
