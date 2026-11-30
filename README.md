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
5. Choose a **Provider**, paste its API key, and use **Choose…** to pick models (see below).
   Settings save automatically when you leave the screen, switch provider, or tap **Save**.
6. Try it in the "Try it here" box at the top of the settings screen.

The checklist at the top of the settings screen shows ✓/✗ for each step.

## Providers and models

Pick a provider from the menu. It fills in the base URL and how audio is sent, and keeps its own
key and models, so switching between providers doesn't lose anything. **Choose…** fetches the
provider's live model list into a searchable menu. You can also type a model id by hand.

| Provider | Key | How it transcribes | Default models |
|---|---|---|---|
| **Google AI Studio** | `AIza…` from [aistudio.google.com/apikey](https://aistudio.google.com/apikey) | Sends the audio to a Gemini model, which transcribes it (and cleans it up, if on) in one request | `gemini-2.5-flash` |
| **OpenRouter** | `sk-or-…` from [openrouter.ai/keys](https://openrouter.ai/keys) | Whisper-style `/audio/transcriptions` | `openai/whisper-large-v3`, cleanup `google/gemini-2.5-flash` |
| Groq | `gsk_…` | Whisper-style | `whisper-large-v3-turbo`, cleanup `llama-3.3-70b-versatile` |
| OpenAI | `sk-…` | Whisper-style | `whisper-1`, cleanup `gpt-4o-mini` |
| Custom | optional | Whisper-style by default (toggle available) | anything your server serves |

Notes:

- Google AI Studio doesn't host Whisper. Gemini listens to the audio directly through Google's
  OpenAI-compatible endpoint (`…/v1beta/openai/chat/completions`, sent as `input_audio`). For the
  lowest latency, pick a `flash` or `flash-lite` model.
- On OpenRouter, the transcription **Choose…** menu shows only speech-to-text models (Whisper,
  gpt-4o-transcribe and so on). The cleanup menu shows chat models.
- **Send audio to a chat model** is the switch between the two modes. Turn it on for any
  OpenAI-compatible chat model that accepts audio input.
- Audio is recorded as 16 kHz mono WAV, about 1.9 MB per minute, with a 5-minute cap.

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
# wireless: adb connect <phone-ip>:<port> first (Developer options → Wireless debugging)
```

You can also open the folder in Android Studio and press Run.

## Project layout

Everything is in the single module `:app`, package `com.moj.voicekeyboard`:

| File | What it does |
|---|---|
| `VoiceImeService.kt` | The `InputMethodService`: keyboard UI and the record → transcribe → clean up → `commitText` flow |
| `Recorder.kt` | `AudioRecord` → WAV, auto-stops on silence |
| `SpeechApi.kt` | Pure Kotlin + OkHttp client: Whisper-style upload, audio-in-chat, cleanup, `/models` |
| `Provider.kt` | Provider presets (base URL, mode, default models) and endpoint paths |
| `ModelCatalog.kt` | Narrows `/models` listings for the transcription and cleanup pickers |
| `Prefs.kt` | Settings, kept separately for each provider |
| `SettingsActivity.kt` | Setup checklist, provider menu, model pickers |
| `app/src/test/…` | Request and response tests against MockWebServer, plus model-filter tests |

Dependencies: OkHttp. JSON uses Android's built-in `org.json`, so there's no serialization library.
