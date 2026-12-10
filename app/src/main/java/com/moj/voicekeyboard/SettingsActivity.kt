package com.moj.voicekeyboard

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.inputmethod.InputMethodManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.StateListDrawable
import android.widget.AdapterView
import android.widget.ImageView
import android.widget.SeekBar
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast

/**
 * Setup + settings: enable/select the keyboard, grant mic permission, pick a provider, key and models.
 * Values are saved when you tap Save, when you switch provider, and whenever the screen is left.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private val api = SpeechApi()

    private lateinit var providerSpinner: Spinner
    private lateinit var apiKey: EditText
    private lateinit var baseUrl: EditText
    private lateinit var chatAudio: CompoundButton
    private lateinit var modeHelp: TextView
    private lateinit var transcriptionModel: EditText
    private lateinit var language: EditText
    private lateinit var cleanupEnabled: CompoundButton
    private lateinit var cleanupModelHelp: View
    private lateinit var spokenCommands: CompoundButton
    private lateinit var rambleMode: CompoundButton
    private lateinit var formatStyle: Spinner
    private lateinit var cleanupModel: EditText
    private lateinit var cleanupPrompt: EditText
    private lateinit var setupStatus: TextView

    /** Provider whose values are currently shown in the form. */
    private lateinit var shown: Provider

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)

        providerSpinner = findViewById(R.id.provider)
        apiKey = findViewById(R.id.api_key)
        baseUrl = findViewById(R.id.base_url)
        chatAudio = findViewById(R.id.chat_audio)
        modeHelp = findViewById(R.id.mode_help)
        transcriptionModel = findViewById(R.id.transcription_model)
        language = findViewById(R.id.language)
        cleanupEnabled = findViewById(R.id.cleanup_enabled)
        cleanupModelHelp = findViewById(R.id.cleanup_model_help)
        spokenCommands = findViewById(R.id.spoken_commands)
        rambleMode = findViewById(R.id.ramble_mode)
        formatStyle = findViewById(R.id.format_style)
        cleanupModel = findViewById(R.id.cleanup_model)
        cleanupPrompt = findViewById(R.id.cleanup_prompt)
        setupStatus = findViewById(R.id.setup_status)

        findViewById<Button>(R.id.btn_enable).setOnClickListener {
            startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
        }
        findViewById<Button>(R.id.btn_select).setOnClickListener {
            (getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager).showInputMethodPicker()
        }
        findViewById<Button>(R.id.btn_permission).setOnClickListener {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_AUDIO)
        }
        findViewById<Button>(R.id.btn_overlay).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }
        findViewById<Button>(R.id.btn_save).setOnClickListener {
            save()
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btn_reset_prompt).setOnClickListener {
            cleanupPrompt.setText(SpeechApi.DEFAULT_CLEANUP_PROMPT)
        }
        findViewById<Button>(R.id.btn_pick_transcription_model).setOnClickListener {
            pickModel(it as Button, transcriptionModel, ModelCatalog.Purpose.TRANSCRIPTION)
        }
        findViewById<Button>(R.id.btn_pick_cleanup_model).setOnClickListener {
            pickModel(it as Button, cleanupModel, ModelCatalog.Purpose.CLEANUP)
        }
        chatAudio.setOnCheckedChangeListener { _, _ -> updateModeViews() }

        providerSpinner.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, Provider.entries.map { it.label },
        )
        shown = prefs.provider
        providerSpinner.setSelection(shown.ordinal)
        providerSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val chosen = Provider.entries[position]
                if (chosen == shown) return
                saveProviderFields(shown)
                shown = chosen
                prefs.provider = chosen
                loadProviderFields(chosen)
                updateSetupStatus()
            }

            override fun onNothingSelected(parent: AdapterView<*>?) = Unit
        }

        loadProviderFields(shown)
        language.setText(prefs.language)
        cleanupEnabled.isChecked = prefs.cleanupEnabled
        cleanupPrompt.setText(prefs.cleanupPrompt)
        spokenCommands.isChecked = prefs.spokenCommands
        rambleMode.isChecked = prefs.rambleMode
        rambleMode.setOnCheckedChangeListener { _, checked -> prefs.rambleMode = checked }
        formatStyle.adapter = ArrayAdapter(
            this, android.R.layout.simple_spinner_dropdown_item, FormatStyle.entries.map { it.label },
        )
        formatStyle.setSelection(prefs.formatStyle.ordinal)
        setupOverlaySection()
    }

    /** Floating mic appearance. Changes save immediately so the live bubble updates as you go. */
    private fun setupOverlaySection() {
        val preview = findViewById<ImageView>(R.id.overlay_preview)
        val opacityLabel = findViewById<TextView>(R.id.overlay_opacity_label)
        val sizeLabel = findViewById<TextView>(R.id.overlay_size_label)
        val opacity = findViewById<SeekBar>(R.id.overlay_opacity)
        val size = findViewById<SeekBar>(R.id.overlay_size)
        val colors = findViewById<LinearLayout>(R.id.overlay_colors)
        val density = resources.displayMetrics.density

        fun refresh() {
            val color = prefs.overlayColor
            preview.background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
            preview.imageTintList = ColorStateList.valueOf(OverlayService.iconColorFor(color))
            preview.alpha = prefs.overlayOpacity / 100f
            val px = (prefs.overlaySizeDp * density).toInt()
            preview.layoutParams = preview.layoutParams.apply { width = px; height = px }
            val pad = (px * 0.27f).toInt()
            preview.setPadding(pad, pad, pad, pad)
            opacityLabel.text = getString(R.string.label_overlay_opacity, prefs.overlayOpacity)
            sizeLabel.text = getString(R.string.label_overlay_size, prefs.overlaySizeDp)
            for (i in 0 until colors.childCount) colors.getChildAt(i).isSelected = Prefs.OVERLAY_COLORS[i] == color
        }

        findViewById<CompoundButton>(R.id.overlay_enabled).apply {
            isChecked = prefs.overlayEnabled
            setOnCheckedChangeListener { _, checked -> prefs.overlayEnabled = checked }
        }
        opacity.progress = prefs.overlayOpacity - 20
        size.progress = prefs.overlaySizeDp - 36
        val listener = object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (bar === opacity) prefs.overlayOpacity = progress + 20 else prefs.overlaySizeDp = progress + 36
                refresh()
            }
            override fun onStartTrackingTouch(bar: SeekBar) = Unit
            override fun onStopTrackingTouch(bar: SeekBar) = Unit
        }
        opacity.setOnSeekBarChangeListener(listener)
        size.setOnSeekBarChangeListener(listener)

        val swatch = (36 * density).toInt()
        val margin = (6 * density).toInt()
        Prefs.OVERLAY_COLORS.forEachIndexed { i, color ->
            val v = View(this).apply {
                contentDescription = getString(R.string.overlay_color_desc, i + 1)
                background = swatchDrawable(color, density)
                setOnClickListener { prefs.overlayColor = color; refresh() }
            }
            colors.addView(v, LinearLayout.LayoutParams(swatch, swatch).apply { setMargins(margin, 0, margin, 0) })
        }
        findViewById<Button>(R.id.btn_overlay_reset).setOnClickListener {
            prefs.resetOverlayPosition()
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        }
        refresh()
    }

    /** Circle swatch with a ring when selected. */
    private fun swatchDrawable(color: Int, density: Float): StateListDrawable {
        fun circle(ring: Boolean) = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(color)
            setStroke((if (ring) 3 else 1) * density.toInt().coerceAtLeast(1), if (ring) 0xFF3D7BF7.toInt() else 0x33000000)
        }
        return StateListDrawable().apply {
            addState(intArrayOf(android.R.attr.state_selected), circle(true))
            addState(intArrayOf(), circle(false))
        }
    }

    override fun onResume() {
        super.onResume()
        updateSetupStatus()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) updateSetupStatus() // refresh after the keyboard picker closes
    }

    override fun onPause() {
        save()
        super.onPause()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        updateSetupStatus()
    }

    private fun loadProviderFields(p: Provider) {
        val s = prefs.settingsFor(p)
        apiKey.setText(s.apiKey)
        apiKey.hint = p.keyHint
        baseUrl.setText(s.baseUrl)
        chatAudio.isChecked = s.mode == TranscriptionMode.CHAT_AUDIO
        transcriptionModel.setText(s.transcriptionModel)
        cleanupModel.setText(s.cleanupModel)
        updateModeViews()
    }

    private fun saveProviderFields(p: Provider) {
        val s = prefs.settingsFor(p)
        s.apiKey = apiKey.text.toString()
        s.baseUrl = baseUrl.text.toString()
        s.mode = currentMode()
        s.transcriptionModel = transcriptionModel.text.toString()
        s.cleanupModel = cleanupModel.text.toString()
    }

    private fun save() {
        prefs.provider = shown
        saveProviderFields(shown)
        prefs.language = language.text.toString()
        prefs.cleanupEnabled = cleanupEnabled.isChecked
        prefs.cleanupPrompt = cleanupPrompt.text.toString()
        prefs.spokenCommands = spokenCommands.isChecked
        prefs.rambleMode = rambleMode.isChecked
        prefs.formatStyle = FormatStyle.entries[formatStyle.selectedItemPosition.coerceAtLeast(0)]
    }

    private fun currentMode() = if (chatAudio.isChecked) TranscriptionMode.CHAT_AUDIO else TranscriptionMode.WHISPER

    private fun updateModeViews() {
        val chat = chatAudio.isChecked
        modeHelp.setText(if (chat) R.string.mode_help_chat else R.string.mode_help_whisper)
        // In chat-audio mode a blank cleanup model means the transcription model also cleans up.
        cleanupModelHelp.visibility = if (chat) View.VISIBLE else View.GONE
    }

    /** Fetches the provider's model list in the background and shows a filterable picker. */
    private fun pickModel(button: Button, target: EditText, purpose: ModelCatalog.Purpose) {
        val key = apiKey.text.toString().trim()
        if (key.isEmpty() && shown != Provider.CUSTOM && shown != Provider.OPENROUTER) {
            Toast.makeText(this, R.string.need_key_for_models, Toast.LENGTH_SHORT).show()
            return
        }
        val provider = shown
        val mode = currentMode()
        val url = ModelCatalog.listUrl(provider, baseUrl.text.toString(), mode, purpose)
        button.isEnabled = false
        Toast.makeText(this, R.string.loading_models, Toast.LENGTH_SHORT).show()
        Thread {
            val result = runCatching { ModelCatalog.filter(provider, mode, api.listModels(url, key), purpose) }
            runOnUiThread {
                button.isEnabled = true
                if (isFinishing || isDestroyed || provider != shown) return@runOnUiThread
                result
                    .onSuccess { showModelDialog(it, target) }
                    .onFailure {
                        val msg = getString(R.string.models_failed, it.message ?: it.javaClass.simpleName)
                        Toast.makeText(this, msg, Toast.LENGTH_LONG).show()
                    }
            }
        }.start()
    }

    private fun showModelDialog(models: List<String>, target: EditText) {
        val pad = (16 * resources.displayMetrics.density).toInt()
        val adapter = ArrayAdapter(this, android.R.layout.simple_list_item_1, models.toMutableList())
        val filter = EditText(this).apply {
            hint = getString(R.string.filter_models)
            isSingleLine = true
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(s: Editable?) = adapter.filter.filter(s)
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
            })
        }
        val list = ListView(this).apply { this.adapter = adapter }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            addView(filter)
            addView(list, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, pad * 22))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.pick_model)
            .setView(content)
            .setNegativeButton(android.R.string.cancel, null)
            .create()
        list.setOnItemClickListener { _, _, position, _ ->
            target.setText(adapter.getItem(position))
            save()
            dialog.dismiss()
        }
        dialog.show()
    }

    private fun updateSetupStatus() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val key = shown == Provider.CUSTOM || apiKey.text.isNotBlank()
        val overlay = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.startsWith("$packageName/") } == true
        fun mark(ok: Boolean) = if (ok) "✓" else "✗"
        setupStatus.text = getString(
            R.string.setup_status,
            mark(enabled), mark(selected), mark(mic), mark(key), mark(overlay),
        )
    }

    companion object {
        private const val REQ_AUDIO = 1
    }
}
