package com.moj.voicekeyboard

import android.content.Context
import android.content.SharedPreferences

/**
 * Settings, stored in app-private SharedPreferences (backups disabled in the manifest).
 * Endpoint, key and models are kept per provider, so switching providers doesn't lose anything.
 * The API key is never logged anywhere in this app.
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var provider: Provider
        get() = Provider.fromName(sp.getString(K_PROVIDER, null))
        set(v) = sp.edit().putString(K_PROVIDER, v.name).apply()

    /** Per-provider settings. */
    inner class ProviderSettings(val provider: Provider) {
        private fun k(field: String) = "p.${provider.name}.$field"
        private fun str(field: String, default: String) = sp.getString(k(field), null).orIfBlank(default)
        private fun put(field: String, v: String) = sp.edit().putString(k(field), v.trim()).apply()

        var baseUrl: String
            get() = str("base_url", provider.baseUrl)
            set(v) = put("base_url", v)

        var apiKey: String
            get() = sp.getString(k("api_key"), "")!!
            set(v) = put("api_key", v)

        var mode: TranscriptionMode
            get() = runCatching { TranscriptionMode.valueOf(sp.getString(k("mode"), "")!!) }.getOrDefault(provider.mode)
            set(v) = sp.edit().putString(k("mode"), v.name).apply()

        var transcriptionModel: String
            get() = str("transcription_model", provider.transcriptionModel)
            set(v) = put("transcription_model", v)

        /** Blank is allowed: in chat-audio mode it means "the transcription model also cleans up". */
        var cleanupModel: String
            get() = sp.getString(k("cleanup_model"), null) ?: provider.cleanupModel
            set(v) = put("cleanup_model", v)
    }

    fun settingsFor(p: Provider) = ProviderSettings(p)

    /** Settings of the currently selected provider. */
    val current: ProviderSettings get() = settingsFor(provider)

    /** ISO-639-1 hint like "en"; blank = auto-detect. */
    var language: String
        get() = sp.getString(K_LANGUAGE, "")!!
        set(v) = sp.edit().putString(K_LANGUAGE, v.trim()).apply()

    var cleanupEnabled: Boolean
        get() = sp.getBoolean(K_CLEANUP_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_CLEANUP_ENABLED, v).apply()

    var cleanupPrompt: String
        get() = sp.getString(K_CLEANUP_PROMPT, null).orIfBlank(SpeechApi.DEFAULT_CLEANUP_PROMPT)
        set(v) = sp.edit().putString(K_CLEANUP_PROMPT, v.trim()).apply()

    /** Turn "full stop", "new line"… into punctuation when cleanup is off. */
    var spokenCommands: Boolean
        get() = sp.getBoolean(K_SPOKEN_COMMANDS, true)
        set(v) = sp.edit().putBoolean(K_SPOKEN_COMMANDS, v).apply()

    var formatStyle: FormatStyle
        get() = FormatStyle.fromName(sp.getString(K_FORMAT_STYLE, null))
        set(v) = sp.edit().putString(K_FORMAT_STYLE, v.name).apply()

    /** Floating mic vertical position in px from the top; -1 = default. */
    var bubbleY: Int
        get() = sp.getInt(K_BUBBLE_Y, -1)
        set(v) = sp.edit().putInt(K_BUBBLE_Y, v).apply()

    init {
        migrate()
    }

    private fun migrate() {
        if (sp.getInt(K_SCHEMA, 1) >= 2) return
        val e = sp.edit()
        // Gemini 2.x models were retired; fall back to current defaults.
        for ((key, value) in sp.all) {
            if (key.startsWith("p.") && key.endsWith("_model") && value is String && Regex("gemini-2\\.").containsMatchIn(value)) {
                e.remove(key)
            }
        }
        // The prompt became a style prompt with fixed dictation rules appended.
        if (sp.getString(K_CLEANUP_PROMPT, null) == SpeechApi.LEGACY_CLEANUP_PROMPT) e.remove(K_CLEANUP_PROMPT)
        e.putInt(K_SCHEMA, 2).apply()
    }

    private fun String?.orIfBlank(default: String) = if (isNullOrBlank()) default else this

    companion object {
        private const val K_PROVIDER = "provider"
        private const val K_LANGUAGE = "language"
        private const val K_CLEANUP_ENABLED = "cleanup_enabled"
        private const val K_CLEANUP_PROMPT = "cleanup_prompt"
        private const val K_SPOKEN_COMMANDS = "spoken_commands"
        private const val K_FORMAT_STYLE = "format_style"
        private const val K_BUBBLE_Y = "bubble_y"
        private const val K_SCHEMA = "schema"
    }
}
