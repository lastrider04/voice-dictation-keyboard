package com.moj.voicekeyboard

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.SpannableStringBuilder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.ImageView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Floating mic ("bubble") that appears whenever a text field is focused in any app, so you can
 * dictate without switching keyboards. Tap to record, tap again (or stay silent) to insert.
 * Drag it up or down to move it.
 *
 * Uses an AccessibilityService: it needs to see which field is focused and to insert text into it.
 * It reads only the focused editable field (to insert at the cursor) and ignores password fields.
 */
class OverlayService : AccessibilityService() {

    private enum class State { IDLE, RECORDING, WORKING }

    private lateinit var prefs: Prefs
    private lateinit var recorder: Recorder
    private lateinit var wm: WindowManager
    private val dictation = Dictation()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var bubble: ImageView? = null
    private var params: WindowManager.LayoutParams? = null
    private var shown = false
    private var state = State.IDLE
    private var generation = 0

    /** Field the current dictation will go into. */
    private var target: AccessibilityNodeInfo? = null
    private var targetPackage: String? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        recorder = Recorder(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        createBubble()
        scheduleCheck()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        scheduleCheck()
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        teardown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        teardown()
        worker.shutdownNow()
        super.onDestroy()
    }

    private fun teardown() {
        main.removeCallbacksAndMessages(null)
        if (::recorder.isInitialized) recorder.cancel()
        generation++
        bubble?.let { if (shown) runCatching { wm.removeView(it) } }
        shown = false
        bubble = null
    }

    // --- Showing / hiding ---------------------------------------------------------------------

    private val check = Runnable { updateVisibility() }

    private fun scheduleCheck() {
        main.removeCallbacks(check)
        main.postDelayed(check, 120)
    }

    private fun updateVisibility() {
        if (state != State.IDLE) return show(true) // keep visible while busy
        show(focusedEditable() != null && !ourKeyboardActive())
    }

    /** The focused, editable, non-password field in any window, or null. */
    private fun focusedEditable(): AccessibilityNodeInfo? {
        val node = try { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (e: Exception) { null } ?: return null
        return node.takeIf { it.isEditable && !it.isPassword }
    }

    private fun ourKeyboardActive(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true

    private fun show(visible: Boolean) {
        val b = bubble ?: return
        if (visible == shown) return
        if (visible) runCatching { wm.addView(b, params) }.onSuccess { shown = true }
        else runCatching { wm.removeView(b) }.also { shown = false }
    }

    private fun createBubble() {
        val d = resources.displayMetrics.density
        val size = (56 * d).toInt()
        val b = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic)
            setBackgroundResource(R.drawable.bg_mic)
            val pad = (15 * d).toInt()
            setPadding(pad, pad, pad, pad)
            elevation = 6 * d
            contentDescription = getString(R.string.dictate)
        }
        params = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            // Not focusable: tapping the bubble must not steal focus from the text field.
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.END
            x = (8 * d).toInt()
            y = prefs.bubbleY.takeIf { it >= 0 } ?: (resources.displayMetrics.heightPixels * 0.35f).toInt()
        }
        b.setOnTouchListener(DragOrTap())
        bubble = b
        render()
    }

    /** Vertical drag moves the bubble; a tap without movement toggles recording. */
    private inner class DragOrTap : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@OverlayService).scaledTouchSlop
        private var downY = 0f
        private var startY = 0
        private var dragging = false

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            val p = params ?: return false
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; startY = p.y; dragging = false }
                MotionEvent.ACTION_MOVE -> {
                    val dy = e.rawY - downY
                    if (!dragging && abs(dy) > slop) dragging = true
                    if (dragging) {
                        p.y = (startY + dy).toInt().coerceIn(0, resources.displayMetrics.heightPixels - v.height)
                        runCatching { wm.updateViewLayout(v, p) }
                    }
                }
                MotionEvent.ACTION_UP -> if (dragging) prefs.bubbleY = p.y else { v.performClick(); onTapped() }
            }
            return true
        }
    }

    // --- Dictation ------------------------------------------------------------------------------

    private fun onTapped() {
        when (state) {
            State.IDLE -> startRecording()
            State.RECORDING -> stopAndTranscribe()
            State.WORKING -> Unit
        }
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast(getString(R.string.status_need_permission)); openSettings(); return
        }
        if (prefs.provider != Provider.CUSTOM && prefs.current.apiKey.isBlank()) {
            toast(getString(R.string.status_no_key)); openSettings(); return
        }
        val node = focusedEditable() ?: run { toast(getString(R.string.overlay_no_field)); return }
        target = node
        targetPackage = node.packageName?.toString()
        try {
            recorder.start(onAutoStop = { if (state == State.RECORDING) stopAndTranscribe() })
        } catch (e: Exception) {
            toast(getString(R.string.status_mic_error)); return
        }
        state = State.RECORDING
        render()
    }

    private fun stopAndTranscribe() {
        val audio = recorder.stop()
        if (audio == null) {
            state = State.IDLE; render(); updateVisibility()
            toast(getString(R.string.status_nothing_recorded))
            return
        }
        state = State.WORKING
        render()
        val gen = ++generation
        val config = Dictation.Config.from(prefs)
        worker.execute {
            val result = try {
                dictation.process(this, audio, config) {}
            } finally {
                audio.delete()
            }
            main.post { if (gen == generation) finish(result) }
        }
    }

    private fun finish(result: Dictation.Result) {
        state = State.IDLE
        render()
        when (result) {
            is Dictation.Result.Text -> {
                if (!insert(result.text)) toast(getString(R.string.overlay_insert_failed))
                result.warning?.let { toast(it) }
            }
            Dictation.Result.Empty -> toast(getString(R.string.status_nothing_heard))
            is Dictation.Result.Error -> toast(result.message)
        }
        target = null
        updateVisibility()
    }

    /** Inserts at the cursor of the target field: set-text first, clipboard paste as fallback. */
    private fun insert(text: String): Boolean {
        val node = target?.takeIf { it.refresh() } ?: focusedEditable() ?: return false
        val pkg = node.packageName?.toString() ?: targetPackage
        val rendered = Dictation.render(text, prefs.formatStyle, pkg)

        val current: CharSequence? = if (node.isShowingHintText) "" else node.text
        if (current != null) {
            val len = current.length
            var start = node.textSelectionStart
            var end = node.textSelectionEnd
            if (start !in 0..len || end !in 0..len) { start = len; end = len }
            if (start > end) start = end.also { end = start }
            val before = current.subSequence(0, start)
            val insertion = if (Dictation.needsLeadingSpace(before, rendered)) SpannableStringBuilder(" ").append(rendered) else rendered
            val updated = SpannableStringBuilder(before).append(insertion).append(current.subSequence(end, len))
            val args = Bundle().apply {
                putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated)
            }
            if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) {
                val cursor = start + insertion.length
                node.performAction(
                    AccessibilityNodeInfo.ACTION_SET_SELECTION,
                    Bundle().apply {
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, cursor)
                        putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, cursor)
                    },
                )
                return true
            }
        }
        return paste(node, rendered)
    }

    /** Fallback for editors that don't support set-text (e.g. some web editors). Restores the clipboard. */
    private fun paste(node: AccessibilityNodeInfo, text: CharSequence): Boolean {
        val cm = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
        val previous = runCatching { cm.primaryClip }.getOrNull()
        cm.setPrimaryClip(ClipData.newPlainText("dictation", text))
        val ok = node.performAction(AccessibilityNodeInfo.ACTION_PASTE)
        main.postDelayed({
            runCatching {
                when {
                    previous != null -> cm.setPrimaryClip(previous)
                    android.os.Build.VERSION.SDK_INT >= 28 -> cm.clearPrimaryClip()
                    else -> cm.setPrimaryClip(ClipData.newPlainText("", ""))
                }
            }
        }, 600)
        return ok
    }

    private fun render() {
        val b = bubble ?: return
        b.isActivated = state == State.RECORDING
        b.alpha = if (state == State.WORKING) 0.55f else 1f
        b.setImageResource(if (state == State.RECORDING) R.drawable.ic_stop else R.drawable.ic_mic)
        b.contentDescription = getString(if (state == State.RECORDING) R.string.stop else R.string.dictate)
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
