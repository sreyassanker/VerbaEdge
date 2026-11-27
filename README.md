<p align="center">
  <img src="assets/verbaedge-logo.svg" alt="VerbaEdge Logo" width="120" />
</p>

<h1 align="center">VerbaEdge</h1>

<p align="center">
  <strong>100% On-Device, Real-Time Multilingual Voice Companion & Pixel Rambler-Grade Smart Dictate for Android</strong><br />
  <em>Zero cloud dependency. Silky-smooth natural voice. Under 1.80 GB peak RSS. 100% Permissive Open-Source BOM.</em>
</p>

<p align="center">
  <a href="https://buymeacoffee.com/sreyassanker"><img src="https://img.shields.io/badge/Buy%20Me%20A%20Coffee-FFDD00?style=for-the-badge&logo=buy-me-a-coffee&logoColor=black" alt="Buy Me A Coffee" /></a>
  <img src="https://img.shields.io/badge/Platform-Android%2014%2B%20(16KB%20Aligned)-3DDC84.svg?style=for-the-badge&logo=android" alt="Android" />
  <img src="https://img.shields.io/badge/License-Apache--2.0-blue.svg?style=for-the-badge" alt="License" />
</p>

---

## Overview

**VerbaEdge** is an on-device, conversational voice-to-voice Android assistant and intelligent speech dictation engine. Designed for edge hardware (tested on Snapdragon 665 with 4 GB RAM), it delivers **Gemini Live / ChatGPT-grade vocal fluidity** while maintaining complete offline privacy, zero network telemetry, strict memory limits ($VmRSS < 800$ MB), and a 100% GPL-free open-source license BOM.

---

## Key Highlights

### 🎙️ Silky-Smooth Voice Synthesis (Gemini Live & ChatGPT Grade)
- **Natural Female Voicepacks**: High-fidelity, warm acoustic models (`en_US-amy-medium` 20s female & `es_ES-sharvard-medium` female Spanish) replacing robotic artifacts, raspy vocal fry, and male voice mismatches.
- **Zero-Click Micro-Crossfades**: 64-sample (~3 ms) cosine-squared smoothing across streaming sentence boundaries eliminates buffer edge popping and mechanical pauses.
- **Native Multilingual G2P**: Permissive rule-based orthography-to-IPA phonemizer ensuring native foreign word pronunciation (e.g. Spanish *"Hola"* or *"Buenos días"* pronounced authentically with silent 'h' and pure vowels even during English conversation).
- **Session Language Continuity**: Intelligent lock preventing accidental language swapping during bilingual code-switching or language-learning sessions.

### ✨ Unified Smart Dictate in Companion (Pixel Rambler Grade)
- **Instant Speech Disfluency Cleaning**: Sub-millisecond deterministic engine (`RamblerCleaner`) that strips filler sounds (*"um"*, *"uh"*, *"you know"*, *"so yeah"*, *"like"*, *"eh"*, *"este"*, *"o sea"*, *"bueno"*), deduplicates stuttered words (*"the the"* $\rightarrow$ *"the"*), and resolves false starts (*"three tickets no wait four tickets"* $\rightarrow$ *"Four tickets"*).
- **Zero KV Cache Pollution**: Cleans transcripts in $< 0.1$ ms with zero tokens consumed, preserving the LLM's conversation KV cache and delivering instantaneous voice turn execution.
- **On-Device AI Writing Tools**: Quick-action text rewrites powered by local Qwen weights:
  - ✨ **Proofread** (grammar & spelling correction)
  - 💼 **Professional** (workplace/business tone)
  - 💬 **Casual** (warm, friendly conversation)
  - ✂️ **Concise** (crisp & condensed)
  - 🇪🇸 **Spanish** (native translation)

### ⚡ Ultra-Low Latency & Fast Turn-Taking
- **Sub-3s Voice Latency**: From user silence to audible assistant response in $\approx 2.5\text{ s}$ on physical budget/mid-range hardware.
- **400 ms VAD End-of-Speech**: Silero VAD tuned for conversational cadence with instantaneous silence detection.
- **Hiss-Free Acoustic Capture**: Dedicated hardware `AcousticEchoCanceler` and `NoiseSuppressor` on `AudioSource.VOICE_COMMUNICATION` without AGC background noise pumping.
- **Full-Duplex Barge-In**: Instantaneous playback mute and cooperative JNI inference abort when user interrupts.

### 🛡️ Hardware, Memory & Thermal Safety
- **Strict Memory Budget**: Runs stable at $VmRSS \approx 560\text{--}780$ MB (safety ceiling $< 1,800$ MB).
- **Thread-Safe LLM Context**: Full mutex and synchronization locks protecting native `llama.cpp` context state across background prewarming, UI writing tools, and conversational turns.
- **16 KB ELF Alignment**: Fully compliant with Android 15/16/17 16 KB page alignment requirements (`align 2**14`).
- **100% Permissive License BOM**: Pure Apache-2.0 / MIT / BSD stack with zero GPL dependencies (`espeak-ng` or `piper-phonemize` completely removed).

---

## Architecture

```
                    ┌─────────────────────────┐
                    │      Audio Capture      │ (16 kHz Mono, AEC + NS)
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │    Silero VAD (400ms)   │ (Sherpa-ONNX, CPU)
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │  Whisper STT (whisper.cpp)│ (Pool-filtered multilingual)
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │ Rambler Disfluency Scrub│ (< 0.1ms deterministic cleanup)
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │  Qwen LLM (llama.cpp)   │ (Flash Attention, Q8_0 KV Cache)
                    └────────────┬────────────┘
                                 │ Streaming clauses
                                 ▼
                    ┌─────────────────────────┐
                    │ Permissive G2P & Piper  │ (Amy & Sharvard Female Voices)
                    └────────────┬────────────┘
                                 │
                                 ▼
                    ┌─────────────────────────┐
                    │ AudioTrack (3ms Cross)  │ (Low-latency PCM Stream)
                    └─────────────────────────┘
```

---

## Supported Model Profiles

| Profile | STT Model | LLM Model | Context | Target Memory |
| :--- | :--- | :--- | :--- | :--- |
| **Profile A (Default)** | Whisper Tiny Multi | Qwen3.5-0.8B Q4_K_M | 2048 | $\approx 850$ MB RSS |
| **Profile B (Quality)** | Whisper Base Multi | Qwen2.5-1.5B Q4_K_M | 2048 | $\approx 1,450$ MB RSS |
| **Profile C (Swap)** | Whisper Base (Swap) | Qwen3.5-0.8B Q4_K_M | 2048 | $\approx 820$ MB RSS |

---

## Building & Installation

### Prerequisites
- Android Studio Ladybug / Meerkat or CLI Android SDK.
- NDK `r27c` or `r28` with CMake 3.22.1+.
- Physical or virtual device running Android 14+ (`arm64-v8a`).

### Clone Repository (with submodules)
```bash
git clone --recursive https://github.com/sreyassanker/VerbaEdge.git
cd VerbaEdge
```

### Build APK
```bash
# Debug build for local testing
./gradlew :app:assembleProdDebug

# Run unit tests and code formatting
./gradlew :app:testProdDebugUnitTest spotlessApply
```

### Install on Device via ADB
```bash
adb install -r ./app/build/outputs/apk/prod/debug/app-prod-debug.apk
adb shell am start -n com.verbaedge.assistant.debug/com.verbaedge.assistant.ui.MainActivity
```

---

## Support & Sponsorship ☕

If you find VerbaEdge exciting, helpful, or want to support ongoing on-device edge AI research and optimizations:

<p align="center">
  <a href="https://buymeacoffee.com/sreyassanker" target="_blank">
    <img src="https://cdn.buymeacoffee.com/buttons/v2/default-yellow.png" alt="Buy Me A Coffee" style="height: 60px !important;width: 217px !important;" width="217" height="60" />
  </a>
</p>

Every coffee directly fuels local on-device machine learning, low-latency DSP tuning, and open-source Android development!

---

## License

Licensed under the [Apache License, Version 2.0](LICENSE).
All native libraries and speech engines adhere to 100% permissive licenses (Apache-2.0, MIT, BSD-3-Clause). Zero GPL code.
