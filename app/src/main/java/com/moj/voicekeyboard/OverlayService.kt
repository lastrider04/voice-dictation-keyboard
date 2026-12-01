package com.moj.voicekeyboard

import android.Manifest
import android.annotation.TargetApi
import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.os.Build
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
import android.view.accessibility.AccessibilityWindowInfo
import android.widget.ImageView
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating mic ("bubble") that sits just above the on-screen keyboard whenever one is open, in any
 * app, so you can dictate without switching keyboards. Tap to record, tap again (or stay silent)
 * to insert at the cursor. Drag to move it (position is remembered relative to the keyboard).
 * If a field refuses the text, long-press the bubble to retry. The clipboard is never used.
 *
 * Visibility follows the keyboard window rather than "a field is focused": some apps keep a focused
 * field with no keyboard (e.g. launcher search), and some editors (WebView, Flutter…) don't report
 * their fields as editable. Hidden on password fields and while our own keyboard is active.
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
    private val params = WindowManager.LayoutParams(
        0, 0,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        // Not focusable: tapping the bubble must not steal focus from the text field.
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.TOP or Gravity.END }
    private var shown = false
    private var state = State.IDLE
    private var generation = 0
    private var dragging = false
    /** Top edge of the keyboard window in screen coordinates, when known. */
    private var keyboardTop = -1

    /** Field the current dictation will go into (may be null for editors that hide their nodes). */
    private var target: AccessibilityNodeInfo? = null
    private var targetPackage: String? = null
    /** Last dictation that couldn't be inserted; long-press the bubble to retry. */
    private var pendingText: String? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key.startsWith("overlay_")) main.post { applyStyle(); updateVisibility() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).roundToInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        recorder = Recorder(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs.registerListener(prefListener)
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
        if (::prefs.isInitialized) prefs.unregisterListener(prefListener)
        if (::recorder.isInitialized) recorder.cancel()
        generation++
        bubble?.let { if (shown) runCatching { wm.removeView(it) } }
        shown = false
        bubble = null
    }

    // --- Showing / hiding ---------------------------------------------------------------------

    private val check = Runnable { updateVisibility() }
    private val settleCheck = Runnable { updateVisibility() }

    private fun scheduleCheck() {
        main.removeCallbacks(check)
        main.removeCallbacks(settleCheck)
        main.postDelayed(check, 100)
        main.postDelayed(settleCheck, 450) // again once the keyboard's slide-in animation settles
    }

    private fun updateVisibility() {
        if (dragging) return
        val kb = keyboardBounds()
        if (kb != null) keyboardTop = kb.top
        if (state != State.IDLE) {
            // Busy: stay visible even if the keyboard closed, so the user can stop/see progress.
            show(true)
            return
        }
        val visible = prefs.overlayEnabled && kb != null && !ourKeyboardActive() && !focusIsPassword()
        if (visible) place()
        show(visible)
    }

    /** Bounds of the on-screen keyboard window, or null if no keyboard is showing. */
    private fun keyboardBounds(): Rect? {
        val ws = try { windows } catch (e: Exception) { emptyList<AccessibilityWindowInfo>() }
        val ime = ws.firstOrNull { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD } ?: return null
        val r = Rect().also { ime.getBoundsInScreen(it) }
        // A collapsed/hidden keyboard window can linger with a tiny height.
        return r.takeIf { it.height() > dp(80) }
    }

    private fun focusedInput(): AccessibilityNodeInfo? =
        try { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (e: Exception) { null }

    private fun focusIsPassword() = focusedInput()?.isPassword == true

    private fun ourKeyboardActive(): Boolean =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.startsWith("$packageName/") == true

    /** Positions the bubble just above the keyboard, using the remembered offsets. */
    private fun place() {
        val size = dp(prefs.overlaySizeDp)
        val top = if (keyboardTop > 0) keyboardTop else resources.displayMetrics.heightPixels / 2
        val y = (top - size - dp(prefs.overlayLiftDp)).coerceAtLeast(0)
        val x = dp(prefs.overlayRightDp).coerceIn(0, (resources.displayMetrics.widthPixels - size).coerceAtLeast(0))
        if (params.x != x || params.y != y || params.width != size) {
            params.x = x; params.y = y; params.width = size; params.height = size
            if (shown) runCatching { wm.updateViewLayout(bubble, params) }
        }
    }

    private fun show(visible: Boolean) {
        val b = bubble ?: return
        if (visible == shown) return
        if (visible) {
            if (params.width == 0) place()
            runCatching { wm.addView(b, params) }.onSuccess { shown = true }
        } else {
            runCatching { wm.removeView(b) }
            shown = false
        }
    }

    private fun createBubble() {
        val b = ImageView(this).apply {
            setImageResource(R.drawable.ic_mic)
            scaleType = ImageView.ScaleType.FIT_CENTER
            elevation = dp(4).toFloat()
            contentDescription = getString(R.string.dictate)
        }
        b.setOnTouchListener(DragOrTap())
        bubble = b
        applyStyle()
    }

    /** Colour, opacity and size from settings; red while recording. */
    private fun applyStyle() {
        val b = bubble ?: return
        val color = if (state == State.RECORDING) RECORDING_COLOR else prefs.overlayColor
        b.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        b.imageTintList = android.content.res.ColorStateList.valueOf(iconColorFor(color))
        b.alpha = when (state) {
            State.IDLE -> prefs.overlayOpacity / 100f
            State.RECORDING -> 1f
            State.WORKING -> 0.55f
        }
        val pad = (dp(prefs.overlaySizeDp) * 0.27f).roundToInt()
        b.setPadding(pad, pad, pad, pad)
        b.setImageResource(if (state == State.RECORDING) R.drawable.ic_stop else R.drawable.ic_mic)
        b.contentDescription = getString(if (state == State.RECORDING) R.string.stop else R.string.dictate)
        if (shown) place()
    }

    /** Drag moves the bubble (remembered relative to the keyboard); a tap toggles recording. */
    private inner class DragOrTap : View.OnTouchListener {
        private val slop = ViewConfiguration.get(this@OverlayService).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f
        private var startX = 0
        private var startY = 0
        private var longPressed = false
        private val longPress = Runnable { longPressed = true; onLongPressed() }

        override fun onTouch(v: View, e: MotionEvent): Boolean {
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; startX = params.x; startY = params.y; dragging = false
                    longPressed = false
                    main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    if (!dragging && !longPressed && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        main.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        val dm = resources.displayMetrics
                        params.x = (startX - dx).toInt().coerceIn(0, dm.widthPixels - v.width) // gravity END
                        params.y = (startY + dy).toInt().coerceIn(0, dm.heightPixels - v.height)
                        runCatching { wm.updateViewLayout(v, params) }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    main.removeCallbacks(longPress)
                    if (longPressed) {
                        longPressed = false
                    } else if (dragging) {
                        dragging = false
                        val d = resources.displayMetrics.density
                        prefs.overlayRightDp = (params.x / d).roundToInt()
                        if (keyboardTop > 0) {
                            prefs.overlayLiftDp = ((keyboardTop - params.y - v.height) / d).roundToInt()
                        }
                    } else {
                        v.performClick()
                        onTapped()
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    main.removeCallbacks(longPress)
                    dragging = false
                }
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

    /** Long-press retries the last dictation that a field refused. */
    private fun onLongPressed() {
        val text = pendingText ?: return
        if (state != State.IDLE) return
        if (insert(text)) pendingText = null else toast(getString(R.string.overlay_insert_failed))
    }

    private fun setState(s: State) {
        state = s
        applyStyle()
    }

    private fun startRecording() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            toast(getString(R.string.status_need_permission)); openSettings(); return
        }
        if (prefs.provider != Provider.CUSTOM && prefs.current.apiKey.isBlank()) {
            toast(getString(R.string.status_no_key)); openSettings(); return
        }
        target = focusedInput()
        targetPackage = target?.packageName?.toString()
        try {
            recorder.start(onAutoStop = { if (state == State.RECORDING) stopAndTranscribe() })
        } catch (e: Exception) {
            toast(getString(R.string.status_mic_error)); return
        }
        setState(State.RECORDING)
    }

    private fun stopAndTranscribe() {
        val audio = recorder.stop()
        if (audio == null) {
            setState(State.IDLE); updateVisibility()
            toast(getString(R.string.status_nothing_recorded))
            return
        }
        setState(State.WORKING)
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
        setState(State.IDLE)
        when (result) {
            is Dictation.Result.Text -> {
                if (insert(result.text)) {
                    pendingText = null
                    result.warning?.let { toast(it) }
                } else {
                    pendingText = result.text
                    toast(getString(R.string.overlay_insert_failed))
                }
            }
            Dictation.Result.Empty -> toast(getString(R.string.status_nothing_heard))
            is Dictation.Result.Error -> toast(result.message)
        }
        target = null
        updateVisibility()
    }

    /**
     * Inserts at the cursor, like a keyboard would, without touching the clipboard.
     * Android 13+: types through the accessibility input connection (works alongside whatever
     * keyboard is open, including in web and Flutter editors). Older Android, or no connection:
     * accessibility set-text on the focused editable field. Returns false if neither worked.
     */
    private fun insert(text: String): Boolean {
        if (Build.VERSION.SDK_INT >= 33 && commitViaInputMethod(text)) return true
        val node = target?.takeIf { it.refresh() } ?: focusedInput()
        val pkg = node?.packageName?.toString() ?: targetPackage
        val rendered = Dictation.render(text, prefs.formatStyle, pkg)
        return node != null && node.isEditable && setText(node, rendered)
    }

    @TargetApi(33)
    private fun commitViaInputMethod(text: String): Boolean {
        val im = inputMethod ?: return false
        if (!im.currentInputStarted) return false
        val ic = im.currentInputConnection ?: return false
        val pkg = im.currentInputEditorInfo?.packageName ?: targetPackage
        val rendered = Dictation.render(text, prefs.formatStyle, pkg)
        val before = runCatching {
            ic.getSurroundingText(1, 0, 0)?.let { st -> st.text.subSequence(0, st.selectionStart.coerceIn(0, st.text.length)) }
        }.getOrNull()
        val insertion = if (Dictation.needsLeadingSpace(before, rendered)) SpannableStringBuilder(" ").append(rendered) else rendered
        return runCatching { ic.commitText(insertion, 1, null) }.isSuccess
    }

    private fun setText(node: AccessibilityNodeInfo, rendered: CharSequence): Boolean {
        val current: CharSequence = (if (node.isShowingHintText) "" else node.text) ?: return false
        val len = current.length
        var start = node.textSelectionStart
        var end = node.textSelectionEnd
        if (start !in 0..len || end !in 0..len) { start = len; end = len }
        if (start > end) start = end.also { end = start }
        val before = current.subSequence(0, start)
        val insertion = if (Dictation.needsLeadingSpace(before, rendered)) SpannableStringBuilder(" ").append(rendered) else rendered
        val updated = SpannableStringBuilder(before).append(insertion).append(current.subSequence(end, len))
        val args = Bundle().apply { putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, updated) }
        if (!node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return false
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

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    companion object {
        private const val RECORDING_COLOR = 0xFFE5484D.toInt()

        /** White icon on dark colours, dark icon on light ones. */
        fun iconColorFor(color: Int): Int {
            val r = (color shr 16 and 0xFF) / 255.0
            val g = (color shr 8 and 0xFF) / 255.0
            val b = (color and 0xFF) / 255.0
            val luminance = 0.2126 * r + 0.7152 * g + 0.0722 * b
            return if (luminance > 0.6) 0xFF1F2328.toInt() else 0xFFFFFFFF.toInt()
        }
    }
}
