# Voice Keyboard

A tiny Android keyboard (IME) for dictating into **any text field**. Tap the mic, speak, and the
text is transcribed by an OpenAI-compatible endpoint you choose, optionally cleaned up by an LLM,
and inserted at the cursor. It works in WhatsApp, browsers and anywhere else a keyboard does.

You bring your own endpoint and API key. There's no account, no subscription and no telemetry.
Audio and text go only to the URLs you configure.

## Using it

The keyboard has:

- **Mic (big button):** tap to start recording. Tap again to stop, or just stop talking: it stops by
  itself after about 2.5 s of silence (5 min max). The text is then inserted at the cursor, with a
  space added if needed.
- **Keyboard icon:** switches back to your previous keyboard. Long-press it to open the system
  keyboard picker.
- **Gear:** opens settings.
- **Clean up toggle:** turns the LLM rewrite on or off for the next dictations.
- **Backspace / Enter:** handy for quick fixes without switching keyboards.

If cleanup fails (network or model error), the raw transcript is inserted and the status line
says so.

## Setup on the phone

1. Install the APK and open **Voice Keyboard**.
2. Tap **1. Enable keyboard**. In Android's keyboard settings, turn on **Voice Dictation** and
   accept the standard warning that a keyboard can see what you type. (This keyboard only reads
   the one character before the cursor, to decide whether to add a space.)
3. Tap **2. Select keyboard** and pick **Voice Dictation**. Later you switch to it from the
   keyboard-switcher icon in the navigation bar, or from Gboard's globe/keyboard key, the same
   way you'd switch between any two keyboards.
4. Tap **3. Allow microphone**.
5. Paste your API key (see below). Settings save automatically when you leave the screen, or
   when you tap **Save**.
6. Try it in the "Try it here" box at the top of the settings screen.

The checklist at the top of the settings screen shows ✓/✗ for each step.

## Endpoints (Groq example)

[Groq](https://console.groq.com/keys) has a free tier and hosts Whisper. The defaults are already
set for Groq, so the only thing you need to enter is the API key:

| Setting | Value |
|---|---|
| Transcription endpoint | `https://api.groq.com/openai/v1/audio/transcriptions` |
| API key | `gsk_...` from console.groq.com |
| Transcription model | `whisper-large-v3-turbo` (fast) or `whisper-large-v3` (a bit more accurate) |
| Language hint | e.g. `en`, or leave blank for auto-detect |
| Cleanup endpoint | `https://api.groq.com/openai/v1/chat/completions` |
| Cleanup API key | blank means it reuses the key above |
| Cleanup model | `llama-3.3-70b-versatile` (or any chat model your endpoint serves) |

Any OpenAI-compatible server works, for example:

- OpenAI: `https://api.openai.com/v1/audio/transcriptions` with `whisper-1` or
  `gpt-4o-mini-transcribe`, and `https://api.openai.com/v1/chat/completions` with `gpt-4o-mini`.
- Self-hosted (faster-whisper-server, LocalAI, etc.): point it at your server's
  `/v1/audio/transcriptions` URL. You can leave the key blank if your server doesn't need one.

Audio is sent as 16 kHz mono AAC (`.m4a`), which is about 240 KB per minute.

You can edit the cleanup prompt in settings. **Reset prompt** restores the default, which fixes
punctuation, capitalization and filler words, keeps your meaning, and returns only the cleaned
text.

### Privacy notes

- Settings, including the key, are stored in app-private SharedPreferences. Backups and device
  transfer of that data are disabled. The key is never logged, and error messages show only the
  HTTP status and the server's error text.
- The mic records only while the mic button is red, and stops if the keyboard is hidden.
  Recordings are temporary files that are deleted after they're uploaded.

## Building

Requirements: JDK 17 and the Android SDK with platform 35 (build-tools 35). The Gradle wrapper
(8.11.1) downloads everything else.

```bash
# point Gradle at your SDK (or set ANDROID_HOME)
echo "sdk.dir=$HOME/Android/Sdk" > local.properties

./gradlew testDebugUnitTest      # JVM unit tests for the API client
./gradlew assembleDebug          # -> app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

You can also open the folder in Android Studio and press Run.

## Project layout

Everything is in the single module `:app`, package `com.moj.voicekeyboard`:

| File | What it does |
|---|---|
| `VoiceImeService.kt` | The `InputMethodService`: keyboard UI and the record → transcribe → clean up → `commitText` flow |
| `Recorder.kt` | `MediaRecorder` wrapper that writes `.m4a` and auto-stops on silence |
| `SpeechApi.kt` | Pure Kotlin + OkHttp client for `/audio/transcriptions` and `/chat/completions` |
| `Prefs.kt` | Settings, with the Groq defaults |
| `SettingsActivity.kt` | Setup checklist and settings form |
| `app/src/test/.../SpeechApiTest.kt` | Request and response tests against MockWebServer |

Dependencies: OkHttp. JSON uses Android's built-in `org.json`, so there's no serialization library.
