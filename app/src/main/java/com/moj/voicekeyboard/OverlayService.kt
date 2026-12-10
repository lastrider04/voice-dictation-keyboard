package com.moj.voicekeyboard

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.annotation.TargetApi
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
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
import android.widget.LinearLayout
import android.widget.Toast
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Floating mic ("bubble") that sits just above the on-screen keyboard whenever one is open, in any
 * app, so you can dictate without switching keyboards. Drag to move it (position is remembered
 * relative to the keyboard). If a field refuses the text, long-press the mic to retry.
 *
 * Tapping the mic expands it into recording controls, growing leftwards so the accept button sits
 * where the mic was:  [ ■ pause | waveform | 🗑 discard | ✓ accept ].  While paused the left
 * button shows ⏸; tap it to carry on recording. Stopping talking for ~3 s also accepts.
 *
 * Visibility follows the keyboard window rather than "a field is focused": some apps keep a focused
 * field with no keyboard (e.g. launcher search), and some editors (WebView, Flutter…) don't report
 * their fields as editable. Hidden on password fields and while our own keyboard is active.
 * Position only changes once the keyboard has settled, so it doesn't jump around while you type.
 */
class OverlayService : AccessibilityService() {

    private enum class State { IDLE, RECORDING, PAUSED, WORKING }

    private lateinit var prefs: Prefs
    private lateinit var recorder: Recorder
    private lateinit var wm: WindowManager
    private val dictation = Dictation()
    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    private var root: LinearLayout? = null
    private lateinit var micBtn: ImageView
    private lateinit var pauseBtn: ImageView
    private lateinit var binBtn: ImageView
    private lateinit var wave: WaveformView

    private val params = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT, 0,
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

    /** Top edge of the keyboard window (screen coordinates) that the bubble is placed against. */
    private var keyboardTop = -1
    /** A different keyboard top seen once; adopted only if the next check agrees (debounce). */
    private var candidateTop = -1
    /** Consecutive checks that found no keyboard; hide only after two, to ride out flicker. */
    private var missingChecks = 0

    /** Field the current dictation will go into (may be null for editors that hide their nodes). */
    private var target: AccessibilityNodeInfo? = null
    private var targetPackage: String? = null
    /** Last dictation that couldn't be inserted; long-press the mic to retry. */
    private var pendingText: String? = null

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key != null && key.startsWith("overlay_")) main.post { applyStyle(); updateVisibility() }
    }

    private fun dp(v: Number) = (v.toFloat() * resources.displayMetrics.density).roundToInt()

    override fun onServiceConnected() {
        super.onServiceConnected()
        prefs = Prefs(this)
        recorder = Recorder(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        prefs.registerListener(prefListener)
        createViews()
        scheduleCheck()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Typing inside the keyboard fires clicks/updates from the keyboard's own window; those
        // never change whether or where the bubble belongs, and re-checking on every key is what
        // made it jitter. Window changes from the keyboard still count (it opened/closed/resized).
        if (event != null && event.eventType != AccessibilityEvent.TYPE_WINDOWS_CHANGED &&
            event.packageName?.toString() == currentImePackage()
        ) return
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
        root?.let { if (shown) runCatching { wm.removeView(it) } }
        shown = false
        root = null
    }

    // --- Showing / hiding / placing ---------------------------------------------------------------

    private val check = Runnable { updateVisibility() }
    private val settleCheck = Runnable { updateVisibility() }

    private fun scheduleCheck() {
        main.removeCallbacks(check)
        main.removeCallbacks(settleCheck)
        main.postDelayed(check, 120)
        main.postDelayed(settleCheck, 500) // again once the keyboard's slide-in animation settles
    }

    private fun updateVisibility() {
        if (dragging) return
        val kb = keyboardBounds()
        if (kb == null) missingChecks++ else missingChecks = 0
        if (kb != null) trackKeyboardTop(kb.top)
        if (state != State.IDLE) {
            // Busy: stay put and visible even if the keyboard closed, so the user can finish.
            show(true)
            return
        }
        val keyboardUp = kb != null || (shown && missingChecks < 2)
        val visible = prefs.overlayEnabled && keyboardUp && !ourKeyboardActive() && !focusIsPassword()
        if (visible) place()
        show(visible)
    }

    /**
     * Moves to a new keyboard top only when two checks in a row agree and it changed by more than
     * a few dp. Keyboards briefly report odd bounds while animating or showing key popups.
     */
    private fun trackKeyboardTop(top: Int) {
        if (keyboardTop < 0) { keyboardTop = top; candidateTop = -1; return }
        if (abs(top - keyboardTop) <= dp(6)) { candidateTop = -1; return }
        if (candidateTop >= 0 && abs(top - candidateTop) <= dp(6)) {
            keyboardTop = top
            candidateTop = -1
        } else {
            candidateTop = top
            main.removeCallbacks(settleCheck)
            main.postDelayed(settleCheck, 300)
        }
    }

    /** Bounds of the on-screen keyboard (its largest window), or null if none is showing. */
    private fun keyboardBounds(): Rect? {
        val ws = try { windows } catch (e: Exception) { emptyList<AccessibilityWindowInfo>() }
        return ws.filter { it.type == AccessibilityWindowInfo.TYPE_INPUT_METHOD }
            .map { w -> Rect().also { w.getBoundsInScreen(it) } }
            .filter { it.height() > dp(80) } // a collapsed keyboard window can linger, tiny
            .maxByOrNull { it.width() * it.height() }
    }

    private fun focusedInput(): AccessibilityNodeInfo? =
        try { findFocus(AccessibilityNodeInfo.FOCUS_INPUT) } catch (e: Exception) { null }

    private fun focusIsPassword() = focusedInput()?.isPassword == true

    private fun currentImeId(): String? =
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)

    private fun currentImePackage(): String? = currentImeId()?.substringBefore('/')

    private fun ourKeyboardActive(): Boolean = currentImePackage() == packageName

    private fun size() = dp(prefs.overlaySizeDp)
    private fun gap() = (size() * 0.16f).roundToInt()
    private fun waveWidth() = (size() * 2.3f).roundToInt()

    /** Width of the window: one button when idle, the whole control row while recording. */
    private fun currentWidth(): Int =
        if (expanded()) 3 * size() + waveWidth() + 3 * gap() else size()

    private fun expanded() = state == State.RECORDING || state == State.PAUSED

    /** Positions the bubble just above the keyboard, using the remembered offsets. */
    private fun place() {
        val size = size()
        val dm = resources.displayMetrics
        val top = if (keyboardTop > 0) keyboardTop else dm.heightPixels / 2
        val y = (top - size - dp(prefs.overlayLiftDp)).coerceAtLeast(0)
        // Gravity END: x is the gap to the right edge. Keep the whole (possibly expanded) row on screen.
        val x = dp(prefs.overlayRightDp).coerceIn(0, (dm.widthPixels - currentWidth()).coerceAtLeast(0))
        if (params.x != x || params.y != y || params.height != size) {
            params.x = x; params.y = y; params.height = size
            if (shown) runCatching { wm.updateViewLayout(root, params) }
        }
    }

    private fun show(visible: Boolean) {
        val r = root ?: return
        if (visible == shown) return
        if (visible) {
            if (params.height == 0) place()
            runCatching { wm.addView(r, params) }.onSuccess { shown = true }
        } else {
            runCatching { wm.removeView(r) }
            shown = false
        }
    }

    private fun circleButton(icon: Int, desc: Int) = ImageView(this).apply {
        setImageResource(icon)
        scaleType = ImageView.ScaleType.FIT_CENTER
        elevation = dp(4).toFloat()
        contentDescription = getString(desc)
    }

    private fun createViews() {
        pauseBtn = circleButton(R.drawable.ic_stop, R.string.overlay_pause).apply { setOnClickListener { togglePause() } }
        wave = WaveformView(this).apply {
            elevation = dp(4).toFloat()
            contentDescription = getString(R.string.overlay_waveform)
        }
        binBtn = circleButton(R.drawable.ic_delete, R.string.overlay_discard).apply { setOnClickListener { discard() } }
        micBtn = circleButton(R.drawable.ic_mic, R.string.dictate).apply { setOnTouchListener(DragOrTap()) }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            // Room for the buttons' shadows; the window itself stays transparent.
            clipChildren = false
            clipToPadding = false
            addView(pauseBtn); addView(wave); addView(binBtn); addView(micBtn)
        }
        applyStyle()
    }

    /** Colours, opacity, sizes and which controls show, from settings and the current state. */
    private fun applyStyle() {
        val r = root ?: return
        val size = size()
        val gap = gap()
        val color = prefs.overlayColor
        val onColor = iconColorFor(color)
        fun LinearLayout.LayoutParams.withGap() = apply { marginEnd = gap }

        val oval = { c: Int -> GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(c) } }
        val pad = (size * 0.27f).roundToInt()
        listOf(pauseBtn, binBtn, micBtn).forEach { it.setPadding(pad, pad, pad, pad) }

        pauseBtn.layoutParams = LinearLayout.LayoutParams(size, size).withGap()
        pauseBtn.background = oval(color)
        pauseBtn.imageTintList = ColorStateList.valueOf(onColor)
        // Recording: ■ (tap to pause). Paused: ⏸ (tap to carry on).
        pauseBtn.setImageResource(if (state == State.PAUSED) R.drawable.ic_pause else R.drawable.ic_stop)
        pauseBtn.contentDescription = getString(if (state == State.PAUSED) R.string.overlay_resume else R.string.overlay_pause)

        wave.layoutParams = LinearLayout.LayoutParams(waveWidth(), size).withGap()
        wave.background = GradientDrawable().apply { cornerRadius = size / 2f; setColor(color) }
        wave.barColor = onColor
        wave.dimmed = state == State.PAUSED

        binBtn.layoutParams = LinearLayout.LayoutParams(size, size).withGap()
        binBtn.background = oval(color)
        binBtn.imageTintList = ColorStateList.valueOf(onColor)

        micBtn.layoutParams = LinearLayout.LayoutParams(size, size)
        if (expanded()) {
            // The mic becomes the accept button: white with a dark tick, like a "send".
            micBtn.background = oval(ACCEPT_COLOR)
            micBtn.imageTintList = ColorStateList.valueOf(iconColorFor(ACCEPT_COLOR))
            micBtn.setImageResource(R.drawable.ic_check)
            micBtn.contentDescription = getString(R.string.overlay_accept)
        } else {
            micBtn.background = oval(color)
            micBtn.imageTintList = ColorStateList.valueOf(onColor)
            micBtn.setImageResource(R.drawable.ic_mic)
            micBtn.contentDescription = getString(R.string.dictate)
        }

        val extras = if (expanded()) View.VISIBLE else View.GONE
        pauseBtn.visibility = extras; wave.visibility = extras; binBtn.visibility = extras
        r.alpha = when (state) {
            State.IDLE -> prefs.overlayOpacity / 100f
            State.RECORDING, State.PAUSED -> 1f
            State.WORKING -> 0.55f
        }
        r.requestLayout()
        if (shown) place()
    }

    /** Drag moves the bubble (remembered relative to the keyboard); a tap starts or accepts. */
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
                    if (state == State.IDLE) main.postDelayed(longPress, ViewConfiguration.getLongPressTimeout().toLong())
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX
                    val dy = e.rawY - downY
                    // Only the idle bubble can be dragged; while recording a wobble is still a tap.
                    if (!dragging && !longPressed && state == State.IDLE && (abs(dx) > slop || abs(dy) > slop)) {
                        dragging = true
                        main.removeCallbacks(longPress)
                    }
                    if (dragging) {
                        val dm = resources.displayMetrics
                        params.x = (startX - dx).toInt().coerceIn(0, dm.widthPixels - v.width) // gravity END
                        params.y = (startY + dy).toInt().coerceIn(0, dm.heightPixels - v.height)
                        runCatching { wm.updateViewLayout(root, params) }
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
                        onMicTapped()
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

    private fun onMicTapped() {
        when (state) {
            State.IDLE -> startRecording()
            State.RECORDING, State.PAUSED -> accept()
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
        wave.clear()
        val gen = generation
        try {
            recorder.start(
                onAutoStop = { if (state == State.RECORDING) accept() },
                onLevel = { lvl -> if (gen == generation && expanded()) wave.push(lvl) },
            )
        } catch (e: Exception) {
            toast(getString(R.string.status_mic_error)); return
        }
        setState(State.RECORDING)
    }

    private fun togglePause() {
        when (state) {
            State.RECORDING -> { recorder.paused = true; setState(State.PAUSED) }
            State.PAUSED -> { recorder.paused = false; setState(State.RECORDING) }
            else -> Unit
        }
    }

    /** Bin: throw the recording away. */
    private fun discard() {
        if (!expanded()) return
        recorder.cancel()
        generation++
        target = null
        setState(State.IDLE)
        toast(getString(R.string.overlay_discarded))
        updateVisibility()
    }

    /** Tick (or silence): stop, transcribe and insert. */
    private fun accept() {
        recorder.paused = false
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
        private const val ACCEPT_COLOR = 0xFFF5F3EA.toInt()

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
