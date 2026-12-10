package com.moj.voicekeyboard

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.StrikethroughSpan
import android.text.style.StyleSpan
import java.io.File

/**
 * Audio file → final text. Shared by the keyboard and the floating mic.
 * Blocking; run on a worker thread.
 */
class Dictation(private val api: SpeechApi = SpeechApi()) {

    /** Settings snapshot, taken on the main thread. */
    data class Config(
        val baseUrl: String,
        val apiKey: String,
        val mode: TranscriptionMode,
        val transcriptionModel: String,
        val cleanupModel: String,
        val language: String?,
        val cleanup: Boolean,
        val stylePrompt: String,
        val spokenCommands: Boolean,
    ) {
        companion object {
            fun from(prefs: Prefs): Config {
                val p = prefs.current
                return Config(
                    baseUrl = p.baseUrl,
                    apiKey = p.apiKey,
                    mode = p.mode,
                    transcriptionModel = p.transcriptionModel,
                    cleanupModel = p.cleanupModel,
                    language = prefs.language.ifBlank { null },
                    cleanup = prefs.cleanupEnabled,
                    stylePrompt = prefs.cleanupPrompt +
                        (if (prefs.rambleMode) "\n\n" + SpeechApi.RAMBLE_RULES else ""),
                    spokenCommands = prefs.spokenCommands,
                )
            }
        }
    }

    enum class Stage { TRANSCRIBING, CLEANING }

    sealed interface Result {
        data class Text(val text: String, val warning: String?) : Result
        data object Empty : Result
        data class Error(val message: String) : Result
    }

    fun process(context: Context, audio: File, c: Config, onStage: (Stage) -> Unit): Result = try {
        onStage(Stage.TRANSCRIBING)
        val singleCall = c.mode == TranscriptionMode.CHAT_AUDIO &&
            (c.cleanupModel.isBlank() || c.cleanupModel == c.transcriptionModel)
        if (c.cleanup && singleCall) {
            // The audio model transcribes, cleans up and applies commands in one request.
            val prompt = SpeechApi.audioTranscriptionPrompt(c.stylePrompt, c.language)
            textOrEmpty(api.transcribeWithChat(Endpoints.chat(c.baseUrl), c.apiKey, c.transcriptionModel, audio, prompt), null)
        } else {
            val raw = transcribeVerbatim(audio, c)
            val literal = if (c.spokenCommands) SpokenCommands.apply(raw) else raw
            when {
                raw.isBlank() -> Result.Empty
                !c.cleanup -> textOrEmpty(literal, null)
                c.cleanupModel.isBlank() -> textOrEmpty(literal, context.getString(R.string.status_no_cleanup_model))
                else -> {
                    onStage(Stage.CLEANING)
                    try {
                        val cleaned = api.cleanup(Endpoints.chat(c.baseUrl), c.apiKey, c.cleanupModel, raw, c.stylePrompt)
                        textOrEmpty(cleaned.ifBlank { literal }, null)
                    } catch (e: Exception) {
                        textOrEmpty(literal, context.getString(R.string.status_cleanup_failed))
                    }
                }
            }
        }
    } catch (e: Exception) {
        Result.Error(e.message ?: e.javaClass.simpleName)
    }

    private fun transcribeVerbatim(audio: File, c: Config): String =
        if (c.mode == TranscriptionMode.CHAT_AUDIO) {
            val prompt = SpeechApi.audioTranscriptionPrompt(null, c.language)
            api.transcribeWithChat(Endpoints.chat(c.baseUrl), c.apiKey, c.transcriptionModel, audio, prompt)
        } else {
            api.transcribe(Endpoints.transcriptions(c.baseUrl), c.apiKey, c.transcriptionModel, audio, "audio/wav", c.language)
        }

    private fun textOrEmpty(text: String, warning: String?): Result =
        if (text.isBlank()) Result.Empty else Result.Text(text, warning)

    companion object {
        /** Converts the LLM's markup into what the target app understands. */
        fun render(text: String, style: FormatStyle, packageName: String?): CharSequence =
            when (FormatStyle.resolve(style, packageName)) {
                FormatStyle.MARKDOWN -> Markup.toMarkdown(text)
                FormatStyle.WHATSAPP -> Markup.toWhatsApp(text)
                FormatStyle.PLAIN -> Markup.toPlain(text)
                else -> {
                    val parsed = Markup.parse(text)
                    if (parsed.spans.isEmpty()) {
                        parsed.text
                    } else {
                        SpannableString(parsed.text).apply {
                            for (s in parsed.spans) {
                                val span: Any = when (s.style) {
                                    Markup.Style.BOLD -> StyleSpan(Typeface.BOLD)
                                    Markup.Style.ITALIC -> StyleSpan(Typeface.ITALIC)
                                    Markup.Style.STRIKE -> StrikethroughSpan()
                                }
                                setSpan(span, s.start, s.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                            }
                        }
                    }
                }
            }

        /** Whether inserted text needs a leading space after [before]. */
        fun needsLeadingSpace(before: CharSequence?, insert: CharSequence): Boolean {
            if (before.isNullOrEmpty() || before.last().isWhitespace()) return false
            val first = insert.firstOrNull() ?: return false
            return !(first.isWhitespace() || first in ".,;:!?)]}")
        }
    }
}
