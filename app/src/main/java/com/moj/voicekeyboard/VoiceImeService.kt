package com.moj.voicekeyboard

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.inputmethodservice.InputMethodService
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.InputMethodManager
import android.widget.CompoundButton
import android.widget.ImageButton
import android.widget.TextView
import java.io.File
import java.util.concurrent.Executors

/**
 * The dictation keyboard. Tap mic → record; tap again (or stay silent) → transcribe,
 * optionally clean up, and commit the text at the cursor of whatever field has focus.
 */
class VoiceImeService : InputMethodService() {

    private enum class State { IDLE, RECORDING, WORKING }

    private lateinit var prefs: Prefs
    private lateinit var recorder: Recorder
    private val api = SpeechApi()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var state = State.IDLE
    /** Incremented to invalidate in-flight work (e.g. when the keyboard is hidden). */
    private var generation = 0

    private var micButton: ImageButton? = null
    private var statusText: TextView? = null
    private var cleanupToggle: CompoundButton? = null

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs(this)
        recorder = Recorder(this)
    }

    override fun onCreateInputView(): View {
        val v = layoutInflater.inflate(R.layout.keyboard_view, null)
        micButton = v.findViewById<ImageButton>(R.id.mic).apply { setOnClickListener { onMicTapped() } }
        statusText = v.findViewById(R.id.status)
        cleanupToggle = v.findViewById<CompoundButton>(R.id.cleanup_toggle).apply {
            setOnCheckedChangeListener { _, checked -> prefs.cleanupEnabled = checked }
        }
        v.findViewById<View>(R.id.switch_keyboard).apply {
            setOnClickListener { switchKeyboard() }
            setOnLongClickListener { showPicker(); true }
        }
        v.findViewById<View>(R.id.backspace).setOnClickListener { sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL) }
        v.findViewById<View>(R.id.enter).setOnClickListener { sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER) }
        v.findViewById<View>(R.id.settings).setOnClickListener { openSettings() }
        if (Build.VERSION.SDK_INT >= 35) {
            // Edge-to-edge (targetSdk 35): keep keys clear of the navigation bar.
            val basePadding = v.paddingBottom
            v.setOnApplyWindowInsetsListener { view, insets ->
                val nav = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, basePadding + nav)
                insets
            }
        }
        render()
        return v
    }

    override fun onStartInputView(info: android.view.inputmethod.EditorInfo?, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        cleanupToggle?.isChecked = prefs.cleanupEnabled
        if (state == State.IDLE) setStatus(if (missingKey()) getString(R.string.status_no_key) else getString(R.string.status_idle))
        render()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // Keyboard hidden: don't keep the mic open.
        if (state == State.RECORDING) {
            recorder.cancel()
            state = State.IDLE
            generation++
            render()
        }
    }

    override fun onDestroy() {
        recorder.cancel()
        generation++
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun onMicTapped() {
        when (state) {
            State.IDLE -> startRecording()
            State.RECORDING -> stopAndTranscribe()
            State.WORKING -> Unit
        }
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            setStatus(getString(R.string.status_need_permission))
            openSettings()
            return
        }
        if (missingKey()) {
            setStatus(getString(R.string.status_no_key))
            openSettings()
            return
        }
        try {
            recorder.start(onAutoStop = { if (state == State.RECORDING) stopAndTranscribe() })
        } catch (e: Exception) {
            setStatus(getString(R.string.status_mic_error))
            return
        }
        state = State.RECORDING
        setStatus(getString(R.string.status_listening))
        render()
    }

    private fun stopAndTranscribe() {
        val audio = recorder.stop()
        if (audio == null) {
            state = State.IDLE
            setStatus(getString(R.string.status_nothing_recorded))
            render()
            return
        }
        state = State.WORKING
        setStatus(getString(R.string.status_transcribing))
        render()

        val gen = ++generation
        // Snapshot settings on the main thread.
        val p = prefs.current
        val baseUrl = p.baseUrl
        val key = p.apiKey
        val mode = p.mode
        val model = p.transcriptionModel
        val cleanupModel = p.cleanupModel
        val lang = prefs.language.ifBlank { null }
        val cleanup = prefs.cleanupEnabled
        val cleanupPrompt = prefs.cleanupPrompt

        worker.execute {
            val result: Result = try {
                if (mode == TranscriptionMode.CHAT_AUDIO) {
                    // One call does transcription (+ cleanup when enabled).
                    val prompt = SpeechApi.audioTranscriptionPrompt(if (cleanup) cleanupPrompt else null, lang)
                    val text = api.transcribeWithChat(Endpoints.chat(baseUrl), key, model, audio, prompt)
                    if (text.isBlank()) Result.Empty else Result.Text(text, null)
                } else {
                    val raw = api.transcribe(Endpoints.transcriptions(baseUrl), key, model, audio, "audio/wav", lang)
                    if (raw.isBlank()) {
                        Result.Empty
                    } else if (!cleanup) {
                        Result.Text(raw, null)
                    } else {
                        post(gen) { setStatus(getString(R.string.status_cleaning)) }
                        try {
                            val cleaned = api.cleanup(Endpoints.chat(baseUrl), key, cleanupModel, raw, cleanupPrompt)
                            Result.Text(cleaned.ifBlank { raw }, null)
                        } catch (e: Exception) {
                            Result.Text(raw, getString(R.string.status_cleanup_failed))
                        }
                    }
                }
            } catch (e: Exception) {
                Result.Error(e.message ?: e.javaClass.simpleName)
            } finally {
                deleteQuietly(audio)
            }
            post(gen) { finish(result) }
        }
    }

    private sealed interface Result {
        data class Text(val text: String, val warning: String?) : Result
        data object Empty : Result
        data class Error(val message: String) : Result
    }

    private fun finish(result: Result) {
        state = State.IDLE
        when (result) {
            is Result.Text -> {
                insert(result.text)
                setStatus(result.warning ?: getString(R.string.status_idle))
            }
            Result.Empty -> setStatus(getString(R.string.status_nothing_heard))
            is Result.Error -> setStatus(result.message)
        }
        render()
    }

    /** Commits [text] at the cursor, adding a separating space if needed. */
    private fun insert(text: String) {
        val ic = currentInputConnection ?: return
        val before = ic.getTextBeforeCursor(1, 0)
        val needsSpace = !before.isNullOrEmpty() && !before.last().isWhitespace()
        ic.commitText(if (needsSpace) " $text" else text, 1)
    }

    /** Custom (self-hosted) servers may not need a key; hosted providers always do. */
    private fun missingKey() = prefs.provider != Provider.CUSTOM && prefs.current.apiKey.isBlank()

    private fun post(gen: Int, block: () -> Unit) {
        main.post { if (gen == generation) block() }
    }

    private fun switchKeyboard() {
        val switched = if (Build.VERSION.SDK_INT >= 28) switchToPreviousInputMethod() else false
        if (!switched) showPicker()
    }

    private fun showPicker() {
        (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    private fun setStatus(text: String) {
        statusText?.text = text
    }

    private fun render() {
        val mic = micButton ?: return
        mic.isActivated = state == State.RECORDING
        mic.isEnabled = state != State.WORKING
        mic.alpha = if (state == State.WORKING) 0.5f else 1f
        mic.setImageResource(if (state == State.RECORDING) R.drawable.ic_stop else R.drawable.ic_mic)
        mic.contentDescription = getString(if (state == State.RECORDING) R.string.stop else R.string.dictate)
    }

    private fun deleteQuietly(f: File) {
        try { f.delete() } catch (_: Exception) {}
    }
}
