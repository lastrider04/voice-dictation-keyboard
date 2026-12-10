# Voice Dictation Keyboard

<p align="center"><img src="docs/images/banner.png" alt="Voice Dictation Keyboard" width="100%"></p>

A tiny Android keyboard (IME) for dictating into **any text field**. Tap the mic, speak, and the
text is transcribed by an OpenAI-compatible endpoint you choose, optionally cleaned up by an LLM,
and inserted at the cursor. It works in WhatsApp, browsers, email and anywhere else a keyboard
does. There's also a floating mic bubble that sits above your normal keyboard, so you don't have
to switch keyboards at all.

You bring your own endpoint and API key. There's no account, no subscription and no telemetry.
Audio and text go only to the URLs you configure.

**[⬇ Download the latest APK](https://github.com/lastrider04/voice-dictation-keyboard/releases/latest)** · Android 8.0 or newer

<p align="center">
  <img src="docs/images/keyboard.png" alt="The dictation keyboard while recording" width="300">
  &nbsp;&nbsp;
  <img src="docs/images/floating-mic.png" alt="The floating mic above a normal keyboard" width="300">
</p>
<p align="center"><sub>Left: the dictation keyboard while recording. Right: the floating mic above your usual keyboard.<br>(Illustrations, not screenshots.)</sub></p>

## How it works

<p align="center"><img src="docs/images/how-it-works.png" alt="Speak, transcribe, clean up, insert" width="100%"></p>

## Install

1. **Get an API key.** The easiest free option is Google AI Studio: sign in at
   [aistudio.google.com/apikey](https://aistudio.google.com/apikey) and create a key (it starts
   with `AIza`). [OpenRouter](https://openrouter.ai/keys), Groq, OpenAI or your own
   OpenAI-compatible server also work (see [Providers and models](#providers-and-models)).
2. **Download the APK** on your phone from the [latest release](https://github.com/lastrider04/voice-dictation-keyboard/releases/latest) (the
   `voice-dictation-keyboard-*.apk` file).
3. **Open it to install.** Android will ask you to allow installs from your browser or file
   manager ("Install unknown apps"). Allow it, then tap **Install**. Play Protect may warn that the
   app is from an unknown developer; tap **More details → Install anyway**.
4. **Open Voice Keyboard** and work through the checklist at the top of the screen:
   1. **Enable keyboard:** turn on **Voice Dictation** in Android's keyboard list and accept the
      standard warning that a keyboard can see what you type. (This keyboard only reads the one
      character before the cursor, to decide whether to add a space.)
   2. **Select keyboard:** pick **Voice Dictation**.
   3. **Allow microphone.**
   4. *(Optional)* **Floating mic:** turn on **Voice Keyboard floating mic** in Accessibility
      settings. On Android 13+, if the switch is greyed out, go to **Settings → Apps → Voice
      Keyboard → ⋮ → Allow restricted settings** first (Android does this for every sideloaded
      app that uses accessibility).
5. Choose a **Provider**, paste your API key, and tap **Choose…** to pick a model. Settings
   save automatically.
6. Try it in the **Try it here** box at the top of the settings screen.

**Updating:** download the newer APK and install it over the old one; your settings are kept.
If you previously built and installed a debug build yourself, uninstall that first (the
signatures differ).

## Using it

The keyboard has:

- **Mic (big button):** tap to start recording. Tap again to stop, or just stop talking: it stops by
  itself after about 3 s of silence (5 min max). It learns the background noise level at the
  start, so quiet speech isn't cut off and a noisy room doesn't keep it listening forever. The text is then inserted at the cursor, with a
  space added if needed.
- **Keyboard icon:** switches back to your previous keyboard. Long-press it to open the system
  keyboard picker.
- **Gear:** opens settings.
- **Clean up toggle:** turns the LLM rewrite on or off for the next dictations.
- **Backspace / Enter:** handy for quick fixes without switching keyboards.

If cleanup fails (network or model error), the raw transcript is inserted and the status line
says so.

## Floating mic (no keyboard switching)

Turn on **Voice Keyboard floating mic** in Android's Accessibility settings (button 4 on the
settings screen; see the note in [Install](#install) if the switch is greyed out). A mic bubble then sits just above the on-screen keyboard whenever a keyboard
is open, in any app. Your normal keyboard stays up the whole time. Drag the bubble anywhere and
it keeps that spot relative to the keyboard. **Reset position** in settings puts it back. It
only moves once the keyboard has settled, so it stays still while you type.

Tap the mic and it opens out into recording controls:

| ■ pause | 〰️ waveform | ✓ accept |
|---|---|---|
| Pauses recording | Live audio level | Transcribe and insert at the cursor (where the mic was) |

While paused the left button shows ⏸ and the ✓ turns into a red 🗑 that discards the
recording. Tap ⏸ to carry on recording and the ✓ comes back. Stopping talking also accepts
(after 3 s, or 6 s in rambling mode; never while paused).

The **Floating mic** settings section has a show/hide switch, opacity (20–100 %), size
(36–80 dp) and colour swatches, with a live preview.

- It ignores password fields, and it hides while the Voice Dictation keyboard is active.
- Text is typed at the cursor the way a keyboard does it (Android 13+ lets an accessibility
  service do this alongside your normal keyboard), so it also works in web and Flutter editors.
  On older Android it uses the accessibility "set text" action. The clipboard is never touched.
  If a field still refuses the text, a message says so: tap into the field and long-press the
  mic to try inserting the same dictation again.
- Android shows a strong warning when you enable any accessibility service. The service only
  reads the focused text field, to insert at the cursor, and sends audio only to your
  configured endpoint.

## Spoken punctuation and formatting

- **Cleanup on:** the LLM interprets "full stop", "comma", "question mark", "new line",
  "new paragraph", "scratch that", and formatting requests such as "put those last three
  words in bold", "make that italic" or "bullet points: …". It uses context to decide
  whether you meant a command or the words themselves, so "the traffic came to a full stop"
  stays as written. The fixed rules for this are always added after your editable cleanup
  prompt.
- **Editing by voice (cleanup on):** "start again" throws away everything said before it.
  "Scratch that" removes what you just said. "Remove the bit about the budget" removes that
  content wherever it was. "Replace Tuesday with Wednesday" swaps words. Corrections such as
  "Friday, no actually Monday" keep only the corrected version.
- **Rambling mode** (on by default, needs cleanup): talk freely, think out loud, repeat
  yourself and change your mind. The LLM turns it into clear, well-ordered text in your voice.
  It keeps every point, fact and number, drops the repetition and abandoned ideas, and keeps
  only your final position. Auto-stop waits for 6 seconds of silence instead of 3, so you can
  pause to think.
- **Cleanup off:** a simple local converter handles the punctuation and line-break commands,
  plus "start again" and "scratch that" (removes the previous sentence). It's on by default
  and can be turned off in settings. It has no context, so it always treats them as commands.
- **Formatting output** (setting "Formatting in apps", default *Auto*):
  - Most apps get real **bold**, *italic* and ~~strikethrough~~ text, where the text field
    supports it. Plain fields just get the text.
  - WhatsApp and Signal get `*bold*`, `_italic_` and `~strike~` markers.
  - Telegram, Slack, Discord and Obsidian get Markdown.
  - Bullets become `•` lines.
- With Google (Gemini), leave **Cleanup model** blank to have the transcription model do
  everything in one request (fastest). Set a Gemini Flash model there if formatting
  commands aren't followed reliably.

## Providers and models

Pick a provider from the menu. It fills in the base URL and how audio is sent, and keeps its own
key and models, so switching between providers doesn't lose anything. **Choose…** fetches the
provider's live model list into a searchable menu. You can also type a model id by hand.

| Provider | Key | How it transcribes | Default models |
|---|---|---|---|
| **Google AI Studio** | `AIza…` from [aistudio.google.com/apikey](https://aistudio.google.com/apikey) | Sends the audio to a Gemini model, which transcribes it (and cleans it up, if on) in one request | `gemini-3.5-transcribe`, cleanup blank (same model) |
| **OpenRouter** | `sk-or-…` from [openrouter.ai/keys](https://openrouter.ai/keys) | Whisper-style `/audio/transcriptions` | `openai/whisper-large-v3`; choose a cleanup chat model |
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

## Building from source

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

**Signed release build:** create `keystore.properties` in the project root (it's gitignored):

```properties
storeFile=/path/to/release.jks
storePassword=…
keyAlias=…
keyPassword=…
```

Then `./gradlew assembleRelease` writes `app/build/outputs/apk/release/app-release.apk`.
Without that file, the release APK is left unsigned.

To regenerate the README illustrations: `python3 docs/images/generate.py` (needs Pillow).

## Project layout

Everything is in the single module `:app`, package `com.moj.voicekeyboard`:

| File | What it does |
|---|---|
| `VoiceImeService.kt` | The `InputMethodService`: keyboard UI and the record → transcribe → clean up → `commitText` flow |
| `OverlayService.kt` | Accessibility service: floating mic bubble that inserts into the focused field |
| `Dictation.kt` | Shared pipeline: audio → transcript → cleanup → formatting for the target app |
| `SpokenCommands.kt` | Local "full stop" / "new line" conversion for when cleanup is off |
| `Markup.kt` | Bold/italic/strike/bullet markup → rich text, Markdown, WhatsApp style or plain |
| `Recorder.kt` | `AudioRecord` → WAV, auto-stops on silence |
| `SpeechApi.kt` | Pure Kotlin + OkHttp client: Whisper-style upload, audio-in-chat, cleanup, `/models` |
| `Provider.kt` | Provider presets (base URL, mode, default models) and endpoint paths |
| `ModelCatalog.kt` | Narrows `/models` listings for the transcription and cleanup pickers |
| `Prefs.kt` | Settings, kept separately for each provider |
| `SettingsActivity.kt` | Setup checklist, provider menu, model pickers |
| `app/src/test/…` | Request and response tests against MockWebServer, plus model-filter tests |

Dependencies: OkHttp. JSON uses Android's built-in `org.json`, so there's no serialization library.
