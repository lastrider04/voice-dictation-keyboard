package com.moj.voicekeyboard

import android.content.Context
import android.content.SharedPreferences

/**
 * Settings, stored in app-private SharedPreferences (backups disabled in the manifest).
 * The API key is never logged anywhere in this app.
 */
class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var transcriptionUrl: String
        get() = sp.getString(K_TRANSCRIPTION_URL, null).orIfBlank(DEFAULT_TRANSCRIPTION_URL)
        set(v) = sp.edit().putString(K_TRANSCRIPTION_URL, v.trim()).apply()

    var apiKey: String
        get() = sp.getString(K_API_KEY, "")!!
        set(v) = sp.edit().putString(K_API_KEY, v.trim()).apply()

    var transcriptionModel: String
        get() = sp.getString(K_TRANSCRIPTION_MODEL, null).orIfBlank(DEFAULT_TRANSCRIPTION_MODEL)
        set(v) = sp.edit().putString(K_TRANSCRIPTION_MODEL, v.trim()).apply()

    /** ISO-639-1 hint like "en"; blank = auto-detect. */
    var language: String
        get() = sp.getString(K_LANGUAGE, "")!!
        set(v) = sp.edit().putString(K_LANGUAGE, v.trim()).apply()

    var cleanupEnabled: Boolean
        get() = sp.getBoolean(K_CLEANUP_ENABLED, true)
        set(v) = sp.edit().putBoolean(K_CLEANUP_ENABLED, v).apply()

    var cleanupUrl: String
        get() = sp.getString(K_CLEANUP_URL, null).orIfBlank(DEFAULT_CLEANUP_URL)
        set(v) = sp.edit().putString(K_CLEANUP_URL, v.trim()).apply()

    /** Optional separate key for the cleanup endpoint; blank = reuse [apiKey]. */
    var cleanupApiKey: String
        get() = sp.getString(K_CLEANUP_API_KEY, "")!!
        set(v) = sp.edit().putString(K_CLEANUP_API_KEY, v.trim()).apply()

    val effectiveCleanupApiKey: String get() = cleanupApiKey.ifBlank { apiKey }

    var cleanupModel: String
        get() = sp.getString(K_CLEANUP_MODEL, null).orIfBlank(DEFAULT_CLEANUP_MODEL)
        set(v) = sp.edit().putString(K_CLEANUP_MODEL, v.trim()).apply()

    var cleanupPrompt: String
        get() = sp.getString(K_CLEANUP_PROMPT, null).orIfBlank(SpeechApi.DEFAULT_CLEANUP_PROMPT)
        set(v) = sp.edit().putString(K_CLEANUP_PROMPT, v.trim()).apply()

    private fun String?.orIfBlank(default: String) = if (isNullOrBlank()) default else this

    companion object {
        const val DEFAULT_TRANSCRIPTION_URL = "https://api.groq.com/openai/v1/audio/transcriptions"
        const val DEFAULT_TRANSCRIPTION_MODEL = "whisper-large-v3-turbo"
        const val DEFAULT_CLEANUP_URL = "https://api.groq.com/openai/v1/chat/completions"
        const val DEFAULT_CLEANUP_MODEL = "llama-3.3-70b-versatile"

        private const val K_TRANSCRIPTION_URL = "transcription_url"
        private const val K_API_KEY = "api_key"
        private const val K_TRANSCRIPTION_MODEL = "transcription_model"
        private const val K_LANGUAGE = "language"
        private const val K_CLEANUP_ENABLED = "cleanup_enabled"
        private const val K_CLEANUP_URL = "cleanup_url"
        private const val K_CLEANUP_API_KEY = "cleanup_api_key"
        private const val K_CLEANUP_MODEL = "cleanup_model"
        private const val K_CLEANUP_PROMPT = "cleanup_prompt"
    }
}
