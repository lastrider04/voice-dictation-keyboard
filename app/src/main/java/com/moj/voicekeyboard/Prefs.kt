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

    /** Rambling mode: the cleanup LLM organises long, unstructured talk, and auto-stop waits longer. */
    var rambleMode: Boolean
        get() = sp.getBoolean(K_RAMBLE, true)
        set(v) = sp.edit().putBoolean(K_RAMBLE, v).apply()

    /** Silence (ms) after speech that ends a recording. */
    val silenceStopMs: Long
        get() = if (rambleMode && cleanupEnabled) 6_000L else 3_000L

    var formatStyle: FormatStyle
        get() = FormatStyle.fromName(sp.getString(K_FORMAT_STYLE, null))
        set(v) = sp.edit().putString(K_FORMAT_STYLE, v.name).apply()

    // --- Floating mic -----------------------------------------------------------------------------

    /** In-app switch for the floating mic (the accessibility service must also be on). */
    var overlayEnabled: Boolean
        get() = sp.getBoolean(K_OVERLAY_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_OVERLAY_ENABLED, v).apply()

    /** Idle opacity, 20–100 %. */
    var overlayOpacity: Int
        get() = sp.getInt(K_OVERLAY_OPACITY, 90).coerceIn(20, 100)
        set(v) = sp.edit().putInt(K_OVERLAY_OPACITY, v.coerceIn(20, 100)).apply()

    /** Idle colour (ARGB). Recording is always red. */
    var overlayColor: Int
        get() = sp.getInt(K_OVERLAY_COLOR, DEFAULT_OVERLAY_COLOR)
        set(v) = sp.edit().putInt(K_OVERLAY_COLOR, v).apply()

    var overlaySizeDp: Int
        get() = sp.getInt(K_OVERLAY_SIZE, 52).coerceIn(36, 80)
        set(v) = sp.edit().putInt(K_OVERLAY_SIZE, v.coerceIn(36, 80)).apply()

    /** Distance from the right screen edge, dp. */
    var overlayRightDp: Int
        get() = sp.getInt(K_OVERLAY_RIGHT, 12)
        set(v) = sp.edit().putInt(K_OVERLAY_RIGHT, v).apply()

    /** Gap between the bubble and the top of the keyboard, dp. */
    var overlayLiftDp: Int
        get() = sp.getInt(K_OVERLAY_LIFT, 8)
        set(v) = sp.edit().putInt(K_OVERLAY_LIFT, v).apply()

    fun resetOverlayPosition() = sp.edit().remove(K_OVERLAY_RIGHT).remove(K_OVERLAY_LIFT).apply()

    /** Caller must keep a strong reference to [listener]. */
    fun registerListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.registerOnSharedPreferenceChangeListener(listener)

    fun unregisterListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) =
        sp.unregisterOnSharedPreferenceChangeListener(listener)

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
        private const val K_RAMBLE = "ramble_mode"
        private const val K_OVERLAY_ENABLED = "overlay_enabled"
        private const val K_OVERLAY_OPACITY = "overlay_opacity"
        private const val K_OVERLAY_COLOR = "overlay_color"
        private const val K_OVERLAY_SIZE = "overlay_size_dp"
        private const val K_OVERLAY_RIGHT = "overlay_right_dp"
        private const val K_OVERLAY_LIFT = "overlay_lift_dp"
        const val DEFAULT_OVERLAY_COLOR = 0xFF3D7BF7.toInt()

        /** Swatches offered in settings. */
        val OVERLAY_COLORS = listOf(
            0xFF3D7BF7, 0xFF8E5CF7, 0xFF12A594, 0xFF30A46C, 0xFFF76B15,
            0xFFE93D82, 0xFF4A4F57, 0xFF111111, 0xFFF2F2F2,
        ).map { it.toInt() }
        private const val K_SCHEMA = "schema"
    }
}
