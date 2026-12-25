# LocalKey

Android AI keyboard (`com.kbtr.aikeyboard`, v1.7) built for fast native typing, Vietnamese Telex input, live chat translation, and on-device offline LLM inference.

## Key Features

- **120Hz Native Android IME**: Built strictly with native Android `View` components (no Jetpack Compose inside the IME service, no Accessibility Service — banking-app safe), integrated `↵` newline on Send/Action key (Shift flip + long-press), and responsive long-press symbol popups.
- **Vietnamese Telex & Pinyin Input**: Standard UniKey/Gboard double-tap tone undo, cursor-aware whole-buffer Telex editing with delayed end-of-syllable modifiers, phonotactics validation, and Simplified Chinese Pinyin candidate bar.
- **Live AI Translate Strip**: Gboard-style frosted translucent translate bar above the toolbar with live sync to the host chat box and automatic segment detach when tapping back into chat.
- **Offline & Online AI**: Runs local `.gguf` models on-device using `llamacpp-kotlin` (`llama.cpp`, default `n_ctx = 2048`, dynamic `max_tokens`, 4B Quality ↔ 1.7B Low-RAM profile switching, Vietnamese spelling & cultural glossary post-processing), alongside configurable online OpenAI-compatible/Gemini providers.
- **Persistent Model Storage**: Supports user-selected SAF folders and shared `MediaStore.Downloads` (`Download/KbtrModels`) so downloaded `.gguf` models persist across reinstalls.
- **Gboard-Style Themes & Clipboard**: Custom photo-theme gallery with frosted/borderless keys, toolbar 1-tap quick clipboard suggestion chip, full-body frosted clipboard panel with text + screenshot capture and anti-zombie deletion, one-handed mode, and emoji catalog.

## Tech Stack

- **Language & Build**: Kotlin, Gradle Kotlin DSL, JDK 17
- **Android SDK**: `minSdk 28`, `targetSdk 35`, `compileSdk 36` (`arm64-v8a`, `x86_64`)
- **UI**: Native Android Views (IME) + Jetpack Compose / Material 3 (Settings app)
- **AI / ML**: `io.github.ljcamargo:llamacpp-kotlin:0.4.0`, OkHttp 4.12
- **Async & Serialization**: Kotlin Coroutines, `kotlinx-serialization-json`

## Build & Test

Run unit tests and assemble the debug APK on Windows PowerShell:

```powershell
.\gradlew.bat testDebugUnitTest assembleDebug
```

Debug APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## Download APK

- **Direct download (v1.7):** [LocalKey-v1.7.apk](https://github.com/Taodoan/LocalKey-/releases/latest/download/LocalKey-v1.7.apk)
- **All releases:** [GitHub Releases](https://github.com/Taodoan/LocalKey-/releases)

Requirements: Android 9.0+ (API 28+, `arm64-v8a` / `x86_64`). Enable *Install unknown apps* if prompted when installing the APK.
