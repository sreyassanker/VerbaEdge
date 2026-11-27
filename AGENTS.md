# VerbaEdge Project

VerbaEdge is an on-device, real-time voice companion and speech dictation Android application written in Kotlin.
It runs 100% offline edge AI with zero cloud dependencies, under strict memory constraints (< 1,800 MB RSS ceiling).

## Architecture

- **UI:** Built with Jetpack Compose & Material 3, including interactive Voice Orb and Floating Pill Composer.
- **State Management:** Unidirectional Data Flow (UDF) using Kotlin Coroutines and Flows.
- **Dependency Injection:** Hilt.
- **Audio Capture & VAD:** AudioRecord at 16 kHz Mono using `VOICE_COMMUNICATION` with hardware AEC and NS, and Sherpa-ONNX Silero VAD (400 ms silence detection).
- **Speech Recognition (STT):** Multilingual Whisper via isolated native C++ JNI bridge (`libverba_whisper.so`).
- **Language Model (LLM):** Qwen3.5-0.8B & Qwen2.5-1.5B via isolated native C++ JNI bridge (`libverba_llama.so`).
- **Smart Dictate:** Instant deterministic speech cleaner (`RamblerCleaner`) removing filler words, repetitions, and false starts in < 0.1 ms.
- **Speech Synthesis (TTS):** Sherpa-ONNX Piper VITS (`Amy` female English & `Sharvard` female Spanish) with native phonetic G2P rules.

## Commands to Build & Test

- Build: `./gradlew assembleProdDebug`
- Fix linting & code formatting: `./gradlew spotlessApply`
- Run local unit tests: `./gradlew testProdDebugUnitTest`
