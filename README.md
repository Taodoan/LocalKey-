# LocalKey

Android AI keyboard (`com.kbtr.aikeyboard`, v1.7) built for fast native typing, Vietnamese Telex input, live chat translation, and on-device offline LLM inference.

## Key Features

- **120Hz Native Android IME**: Built strictly with native Android `View` components (no Jetpack Compose inside the IME service) for smooth, low-latency touch response.
- **Vietnamese Telex Engine**: Cursor-aware whole-buffer Telex editing with delayed end-of-syllable modifiers and phonotactics validation with automatic English word restore.
- **Live Chat Translation & Contextual Replies**: Reads visible chat context via Android Accessibility Service with ML Kit OCR support to translate and suggest replies inline.
- **Offline & Online AI**: Runs local `.gguf` models on-device using `llamacpp-kotlin` (`llama.cpp`), alongside configurable online LLM API providers.
- **Persistent Model Storage**: Supports user-selected SAF folders and shared `MediaStore.Downloads` (`Download/KbtrModels`) so downloaded `.gguf` models persist across reinstalls.
- **Customization & Utilities**: Gboard-style categorized settings app (Jetpack Compose + Material 3), custom themes/wallpapers, one-handed mode, emoji catalog, and clipboard history.

## Tech Stack

- **Language & Build**: Kotlin, Gradle Kotlin DSL, JDK 17
- **Android SDK**: `minSdk 28`, `targetSdk 35`, `compileSdk 36` (`arm64-v8a`, `x86_64`)
- **UI**: Native Android Views (IME) + Jetpack Compose / Material 3 (Settings app)
- **AI / ML**: `io.github.ljcamargo:llamacpp-kotlin:0.4.0`, `com.google.mlkit:text-recognition:16.0.1`, OkHttp 4.12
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
