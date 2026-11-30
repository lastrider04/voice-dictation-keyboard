package com.moj.voicekeyboard

/** How audio is turned into text. */
enum class TranscriptionMode {
    /** Multipart upload to `{base}/audio/transcriptions` (Whisper-style). */
    WHISPER,

    /** Base64 WAV sent as `input_audio` to `{base}/chat/completions` with a "transcribe" prompt (Gemini-style). */
    CHAT_AUDIO,
}

/** Presets for OpenAI-compatible providers. Everything is still editable in settings. */
enum class Provider(
    val label: String,
    val baseUrl: String,
    val mode: TranscriptionMode,
    val transcriptionModel: String,
    val cleanupModel: String,
    val keyHint: String,
) {
    GOOGLE(
        "Google AI Studio (Gemini)",
        "https://generativelanguage.googleapis.com/v1beta/openai",
        TranscriptionMode.CHAT_AUDIO,
        "gemini-3.5-transcribe",
        "", // blank = the transcription model also cleans up, in one request
        "AIza… from aistudio.google.com/apikey",
    ),
    OPENROUTER(
        "OpenRouter",
        "https://openrouter.ai/api/v1",
        TranscriptionMode.WHISPER,
        "openai/whisper-large-v3",
        "", // pick a chat model with Choose…
        "sk-or-… from openrouter.ai/keys",
    ),
    GROQ(
        "Groq",
        "https://api.groq.com/openai/v1",
        TranscriptionMode.WHISPER,
        "whisper-large-v3-turbo",
        "llama-3.3-70b-versatile",
        "gsk_… from console.groq.com/keys",
    ),
    OPENAI(
        "OpenAI",
        "https://api.openai.com/v1",
        TranscriptionMode.WHISPER,
        "whisper-1",
        "gpt-4o-mini",
        "sk-… from platform.openai.com",
    ),
    CUSTOM(
        "Custom (OpenAI-compatible)",
        "http://192.168.1.10:8000/v1",
        TranscriptionMode.WHISPER,
        "whisper-1",
        "",
        "Leave blank if your server needs no key",
    ),
    ;

    companion object {
        fun fromName(name: String?): Provider = entries.firstOrNull { it.name == name } ?: GOOGLE
    }
}

/** Endpoint URLs derived from a base URL such as `https://openrouter.ai/api/v1`. */
object Endpoints {
    private fun base(url: String) = url.trim().trimEnd('/')
    fun transcriptions(baseUrl: String) = base(baseUrl) + "/audio/transcriptions"
    fun chat(baseUrl: String) = base(baseUrl) + "/chat/completions"
    fun models(baseUrl: String) = base(baseUrl) + "/models"
}
