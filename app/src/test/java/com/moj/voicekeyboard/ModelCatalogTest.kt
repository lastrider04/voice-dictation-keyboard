package com.moj.voicekeyboard

import com.moj.voicekeyboard.ModelCatalog.Purpose
import org.junit.Assert.assertEquals
import org.junit.Test

class ModelCatalogTest {

    @Test
    fun endpointsAreDerivedFromBaseUrl() {
        assertEquals("https://openrouter.ai/api/v1/audio/transcriptions", Endpoints.transcriptions("https://openrouter.ai/api/v1/"))
        assertEquals(
            "https://generativelanguage.googleapis.com/v1beta/openai/chat/completions",
            Endpoints.chat(Provider.GOOGLE.baseUrl),
        )
    }

    @Test
    fun openRouterTranscriptionListIsFilteredServerSide() {
        assertEquals(
            "https://openrouter.ai/api/v1/models?output_modalities=transcription",
            ModelCatalog.listUrl(Provider.OPENROUTER, Provider.OPENROUTER.baseUrl, TranscriptionMode.WHISPER, Purpose.TRANSCRIPTION),
        )
        assertEquals(
            "https://openrouter.ai/api/v1/models",
            ModelCatalog.listUrl(Provider.OPENROUTER, Provider.OPENROUTER.baseUrl, TranscriptionMode.WHISPER, Purpose.CLEANUP),
        )
    }

    @Test
    fun googleKeepsOnlyGeminiChatModels() {
        val ids = listOf("embedding-001", "gemini-2.5-flash", "gemini-2.5-flash-preview-tts", "gemini-2.5-pro", "imagen-4.0", "gemini-live-2.5-flash")
        assertEquals(
            listOf("gemini-2.5-flash", "gemini-2.5-pro"),
            ModelCatalog.filter(Provider.GOOGLE, TranscriptionMode.CHAT_AUDIO, ids, Purpose.TRANSCRIPTION),
        )
    }

    @Test
    fun groqSplitsWhisperFromChatModels() {
        val ids = listOf("llama-3.3-70b-versatile", "whisper-large-v3", "whisper-large-v3-turbo", "llama-guard-4-12b")
        assertEquals(
            listOf("whisper-large-v3", "whisper-large-v3-turbo"),
            ModelCatalog.filter(Provider.GROQ, TranscriptionMode.WHISPER, ids, Purpose.TRANSCRIPTION),
        )
        assertEquals(
            listOf("llama-3.3-70b-versatile"),
            ModelCatalog.filter(Provider.GROQ, TranscriptionMode.WHISPER, ids, Purpose.CLEANUP),
        )
    }

    @Test
    fun emptyFilterResultFallsBackToEverything() {
        val ids = listOf("my-local-model")
        assertEquals(ids, ModelCatalog.filter(Provider.CUSTOM, TranscriptionMode.WHISPER, ids, Purpose.TRANSCRIPTION))
    }
}
