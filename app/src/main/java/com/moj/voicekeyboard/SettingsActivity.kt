package com.moj.voicekeyboard

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.TextView
import android.widget.Toast

/**
 * Setup + settings: enable/select the keyboard, grant mic permission, and edit endpoints.
 * Values are saved when you tap Save and whenever the screen is left.
 */
class SettingsActivity : Activity() {

    private lateinit var prefs: Prefs
    private lateinit var transcriptionUrl: EditText
    private lateinit var apiKey: EditText
    private lateinit var transcriptionModel: EditText
    private lateinit var language: EditText
    private lateinit var cleanupEnabled: CompoundButton
    private lateinit var cleanupUrl: EditText
    private lateinit var cleanupApiKey: EditText
    private lateinit var cleanupModel: EditText
    private lateinit var cleanupPrompt: EditText
    private lateinit var setupStatus: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        prefs = Prefs(this)

        transcriptionUrl = findViewById(R.id.transcription_url)
        apiKey = findViewById(R.id.api_key)
        transcriptionModel = findViewById(R.id.transcription_model)
        language = findViewById(R.id.language)
        cleanupEnabled = findViewById(R.id.cleanup_enabled)
        cleanupUrl = findViewById(R.id.cleanup_url)
        cleanupApiKey = findViewById(R.id.cleanup_api_key)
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
        findViewById<Button>(R.id.btn_save).setOnClickListener {
            save()
            Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        }
        findViewById<Button>(R.id.btn_reset_prompt).setOnClickListener {
            cleanupPrompt.setText(SpeechApi.DEFAULT_CLEANUP_PROMPT)
        }

        load()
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

    private fun load() {
        transcriptionUrl.setText(prefs.transcriptionUrl)
        apiKey.setText(prefs.apiKey)
        transcriptionModel.setText(prefs.transcriptionModel)
        language.setText(prefs.language)
        cleanupEnabled.isChecked = prefs.cleanupEnabled
        cleanupUrl.setText(prefs.cleanupUrl)
        cleanupApiKey.setText(prefs.cleanupApiKey)
        cleanupModel.setText(prefs.cleanupModel)
        cleanupPrompt.setText(prefs.cleanupPrompt)
    }

    private fun save() {
        prefs.transcriptionUrl = transcriptionUrl.text.toString()
        prefs.apiKey = apiKey.text.toString()
        prefs.transcriptionModel = transcriptionModel.text.toString()
        prefs.language = language.text.toString()
        prefs.cleanupEnabled = cleanupEnabled.isChecked
        prefs.cleanupUrl = cleanupUrl.text.toString()
        prefs.cleanupApiKey = cleanupApiKey.text.toString()
        prefs.cleanupModel = cleanupModel.text.toString()
        prefs.cleanupPrompt = cleanupPrompt.text.toString()
    }

    private fun updateSetupStatus() {
        val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
        val enabled = imm.enabledInputMethodList.any { it.packageName == packageName }
        val selected = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
            ?.startsWith("$packageName/") == true
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val key = prefs.apiKey.isNotBlank() || apiKey.text.isNotBlank()
        fun mark(ok: Boolean) = if (ok) "✓" else "✗"
        setupStatus.text = getString(
            R.string.setup_status,
            mark(enabled), mark(selected), mark(mic), mark(key),
        )
    }

    companion object {
        private const val REQ_AUDIO = 1
    }
}
