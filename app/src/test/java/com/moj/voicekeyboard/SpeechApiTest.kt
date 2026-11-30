package com.moj.voicekeyboard

import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test
import java.io.File

class SpeechApiTest {

    private lateinit var server: MockWebServer
    private lateinit var audio: File
    private val api = SpeechApi()

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        audio = File.createTempFile("dictation", ".wav").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    }

    @After
    fun tearDown() {
        server.shutdown()
        audio.delete()
    }

    @Test
    fun transcribe_sendsMultipartAndParsesText() {
        server.enqueue(MockResponse().setBody("""{"text":"  hello world  ","x_groq":{"id":"req_1"}}"""))

        val text = api.transcribe(
            url = server.url("/openai/v1/audio/transcriptions").toString(),
            apiKey = "sk-test",
            model = "whisper-large-v3",
            audio = audio,
            language = "en",
        )

        assertEquals("hello world", text)
        val req = server.takeRequest()
        assertEquals("POST", req.method)
        assertEquals("/openai/v1/audio/transcriptions", req.path)
        assertEquals("Bearer sk-test", req.getHeader("Authorization"))
        assertTrue(req.getHeader("Content-Type")!!.startsWith("multipart/form-data"))
        val body = req.body.readUtf8()
        assertTrue(body.contains("name=\"model\""))
        assertTrue(body.contains("whisper-large-v3"))
        assertTrue(body.contains("name=\"language\""))
        assertTrue(body.contains("name=\"file\"; filename=\"${audio.name}\""))
        assertTrue(body.contains("Content-Type: audio/wav"))
    }

    @Test
    fun transcribe_omitsBlankLanguage() {
        server.enqueue(MockResponse().setBody("""{"text":"hi"}"""))
        api.transcribe(server.url("/t").toString(), "k", "m", audio, language = " ")
        assertFalse(server.takeRequest().body.readUtf8().contains("name=\"language\""))
    }

    @Test
    fun transcribe_httpErrorSurfacesMessageButNotKey() {
        server.enqueue(
            MockResponse().setResponseCode(401)
                .setBody("""{"error":{"message":"Invalid API Key","type":"invalid_request_error"}}"""),
        )
        try {
            api.transcribe(server.url("/t").toString(), "sk-secret-123", "m", audio)
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("401"))
            assertTrue(e.message!!.contains("Invalid API Key"))
            assertFalse(e.message!!.contains("sk-secret-123"))
        }
    }

    @Test
    fun parseTranscription_rejectsMalformedBody() {
        try {
            SpeechApi.parseTranscription("""{"nope":1}""")
            fail("expected ApiException")
        } catch (e: ApiException) {
            // expected
        }
    }

    @Test
    fun cleanup_sendsChatRequestAndParsesContent() {
        server.enqueue(
            MockResponse().setBody(
                """{"id":"c1","choices":[{"index":0,"message":{"role":"assistant","content":"Hello, world.\n"}}]}""",
            ),
        )

        val out = api.cleanup(server.url("/v1/chat/completions").toString(), "k2", "llama", "um hello world", "PROMPT")

        assertEquals("Hello, world.", out)
        val req = server.takeRequest()
        assertEquals("Bearer k2", req.getHeader("Authorization"))
        val json = JSONObject(req.body.readUtf8())
        assertEquals("llama", json.getString("model"))
        val messages = json.getJSONArray("messages")
        assertEquals("system", messages.getJSONObject(0).getString("role"))
        val system = messages.getJSONObject(0).getString("content")
        assertTrue(system.contains("PROMPT"))
        assertTrue(system.contains("full stop")) // dictation rules always appended
        assertEquals("user", messages.getJSONObject(1).getString("role"))
        assertEquals("<dictation>\num hello world\n</dictation>", messages.getJSONObject(1).getString("content"))
    }

    @Test
    fun parseChatCompletion_rejectsEmptyChoices() {
        try {
            SpeechApi.parseChatCompletion("""{"choices":[]}""")
            fail("expected ApiException")
        } catch (e: ApiException) {
            // expected
        }
    }

    @Test
    fun transcribeWithChat_sendsBase64WavAndPrompt() {
        server.enqueue(MockResponse().setBody("""{"choices":[{"message":{"role":"assistant","content":"Hi there."}}]}"""))

        val prompt = SpeechApi.audioTranscriptionPrompt(cleanupStylePrompt = "CLEAN", language = "en")
        val out = api.transcribeWithChat(server.url("/v1beta/openai/chat/completions").toString(), "AIza-k", "gemini-2.5-flash", audio, prompt)

        assertEquals("Hi there.", out)
        val req = server.takeRequest()
        assertEquals("/v1beta/openai/chat/completions", req.path)
        assertEquals("Bearer AIza-k", req.getHeader("Authorization"))
        val json = JSONObject(req.body.readUtf8())
        assertEquals("gemini-2.5-flash", json.getString("model"))
        val parts = json.getJSONArray("messages").getJSONObject(0).getJSONArray("content")
        assertEquals("text", parts.getJSONObject(0).getString("type"))
        assertTrue(parts.getJSONObject(0).getString("text").contains("CLEAN"))
        assertTrue(parts.getJSONObject(0).getString("text").contains("'en'"))
        assertTrue(parts.getJSONObject(0).getString("text").contains("**bold**"))
        val audioPart = parts.getJSONObject(1).getJSONObject("input_audio")
        assertEquals("wav", audioPart.getString("format"))
        assertEquals("AQIDBA==", audioPart.getString("data")) // bytes 1,2,3,4
    }

    @Test
    fun audioTranscriptionPrompt_withoutCleanupAsksForVerbatim() {
        val p = SpeechApi.audioTranscriptionPrompt(null, null)
        assertTrue(p.contains("verbatim"))
        assertFalse(p.contains("bold"))
        assertFalse(p.contains("language is likely"))
    }

    @Test
    fun parseChatCompletion_nullContentIsEmpty() {
        assertEquals("", SpeechApi.parseChatCompletion("""{"choices":[{"message":{"role":"assistant","content":null}}]}"""))
    }

    @Test
    fun googleErrorListBodyIsSurfaced() {
        server.enqueue(MockResponse().setResponseCode(400).setBody("""[{"error":{"code":400,"message":"API key not valid."}}]"""))
        try {
            api.cleanup(server.url("/c").toString(), "k", "m", "t")
            fail("expected ApiException")
        } catch (e: ApiException) {
            assertTrue(e.message!!.contains("API key not valid."))
        }
    }

    @Test
    fun listModels_parsesAndStripsGooglePrefix() {
        server.enqueue(MockResponse().setBody("""{"object":"list","data":[{"id":"models/gemini-2.5-flash"},{"id":"models/embedding-001"},{"id":"models/gemini-2.5-flash"}]}"""))
        val ids = api.listModels(server.url("/models").toString(), "k")
        assertEquals(listOf("embedding-001", "gemini-2.5-flash"), ids)
    }
}
