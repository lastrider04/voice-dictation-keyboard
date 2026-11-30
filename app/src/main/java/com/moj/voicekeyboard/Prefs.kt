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

        var cleanupModel: String
            get() = str("cleanup_model", provider.cleanupModel.ifBlank { provider.transcriptionModel })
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

    private fun String?.orIfBlank(default: String) = if (isNullOrBlank()) default else this

    companion object {
        private const val K_PROVIDER = "provider"
        private const val K_LANGUAGE = "language"
        private const val K_CLEANUP_ENABLED = "cleanup_enabled"
        private const val K_CLEANUP_PROMPT = "cleanup_prompt"
    }
}
