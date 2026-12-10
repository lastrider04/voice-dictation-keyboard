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
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.CompoundButton
import android.widget.ImageButton
import android.widget.TextView
import java.util.concurrent.Executors

/**
 * The dictation keyboard. Tap mic → record; tap again (or stay silent) → transcribe,
 * optionally clean up, and commit the text at the cursor of whatever field has focus.
 */
class VoiceImeService : InputMethodService() {

    private enum class State { IDLE, RECORDING, WORKING }

    private lateinit var prefs: Prefs
    private lateinit var recorder: Recorder
    private val dictation = Dictation()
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
            // Edge-to-edge (targetSdk 35): keep keys clear of the navigation bar and the
            // system's IME buttons (hide-keyboard chevron, keyboard switcher) drawn in it.
            val basePadding = v.paddingBottom
            v.setOnApplyWindowInsetsListener { view, insets ->
                val bottom = maxOf(
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom,
                    insets.getInsets(WindowInsets.Type.tappableElement()).bottom,
                )
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, basePadding + bottom)
                insets
            }
        }
        render()
        return v
    }

    override fun onStartInputView(info: EditorInfo?, restarting: Boolean) {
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
            recorder.start(onAutoStop = { if (state == State.RECORDING) stopAndTranscribe() }, silenceStopMs = prefs.silenceStopMs)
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
        render()

        val gen = ++generation
        val config = Dictation.Config.from(prefs) // snapshot on the main thread
        worker.execute {
            val result = try {
                dictation.process(this, audio, config) { stage ->
                    post(gen) {
                        setStatus(getString(if (stage == Dictation.Stage.CLEANING) R.string.status_cleaning else R.string.status_transcribing))
                    }
                }
            } finally {
                audio.delete()
            }
            post(gen) { finish(result) }
        }
    }

    private fun finish(result: Dictation.Result) {
        state = State.IDLE
        when (result) {
            is Dictation.Result.Text -> {
                insert(result.text)
                setStatus(result.warning ?: getString(R.string.status_idle))
            }
            Dictation.Result.Empty -> setStatus(getString(R.string.status_nothing_heard))
            is Dictation.Result.Error -> setStatus(result.message)
        }
        render()
    }

    /** Commits [text] at the cursor, formatted for the target app, adding a separating space if needed. */
    private fun insert(text: String) {
        val ic = currentInputConnection ?: return
        val rendered = Dictation.render(text, prefs.formatStyle, currentInputEditorInfo?.packageName)
        val before = ic.getTextBeforeCursor(1, 0)
        ic.commitText(if (Dictation.needsLeadingSpace(before, rendered)) android.text.TextUtils.concat(" ", rendered) else rendered, 1)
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
}
