package com.moj.voicekeyboard

/** Narrows a provider's `/models` listing to the models that make sense for each picker. */
object ModelCatalog {

    enum class Purpose { TRANSCRIPTION, CLEANUP }

    /** OpenRouter can filter server-side; everyone else returns the full list. */
    fun listUrl(provider: Provider, baseUrl: String, mode: TranscriptionMode, purpose: Purpose): String {
        val url = Endpoints.models(baseUrl)
        return if (provider == Provider.OPENROUTER && purpose == Purpose.TRANSCRIPTION && mode == TranscriptionMode.WHISPER) {
            "$url?output_modalities=transcription"
        } else {
            url
        }
    }

    fun filter(provider: Provider, mode: TranscriptionMode, ids: List<String>, purpose: Purpose): List<String> {
        val speechToText = ids.filter { it.isSpeechToText() }
        val filtered = when {
            provider == Provider.GOOGLE -> ids.filter { it.isGeminiChat() }
            purpose == Purpose.TRANSCRIPTION && mode == TranscriptionMode.WHISPER ->
                if (provider == Provider.OPENROUTER) ids else speechToText
            else -> ids.filterNot { it.isSpeechToText() || it.isNonChat() }
        }
        // Never leave the user with an empty list just because our guesses were wrong.
        return filtered.ifEmpty { ids }
    }

    private fun String.isSpeechToText() = contains("whisper", true) || contains("transcribe", true)

    private fun String.isNonChat() = NON_CHAT.any { contains(it, ignoreCase = true) }

    private fun String.isGeminiChat() = startsWith("gemini", true) && !isNonChat()

    private val NON_CHAT = listOf(
        "embedding", "tts", "-image", "imagen", "veo", "live", "native-audio", "guard", "moderation",
        "dall-e", "computer-use", "robotics", "aqa",
    )
}
