================================================================================
VERBAEDGE - HYBRID OFFLINE-FIRST & LIVE-WEB VOICE AI ASSISTANT FOR ANDROID
Complete Architecture, Compliance Audit, Issues Matrix & Implementation Plan
================================================================================

Application Name      : VerbaEdge
Package Identifier    : com.verbaedge.assistant
License Target        : 100% Permissive Open Source (Strict Apache-2.0 / MIT)
Architecture Type     : Single-Process Native Android (Kotlin + Compose + C++ JNI)
Core AI Model         : 100% On-Device Speech & LLM (Zero Cloud LLM API Keys)
Connectivity Model    : Dual-Mode (Air-Gapped Offline + Optional Keyless Grounding)
OS Support Range      : Android 9.0 (API 28) through Android 17 (API 37)
Hard Memory Ceiling   : < 1.80 GB (1,800 MB) Peak RSS (Target Zone: 1.18 - 1.52 GB)

================================================================================
1. EXECUTIVE OVERVIEW, LICENSE STACK & DESIGN GOALS
================================================================================

VerbaEdge is a native, privacy-first, multilingual voice-to-voice AI assistant
engineered for uninterrupted, zero-stutter, hands-free conversation inside a
strict sub-1.80 GB RAM envelope on constrained 4 GB LPDDR4X Android devices—while
running cool, responsive, and fully compliant on Android 17 (API 37) hardware.

Strict Apache-2.0 / MIT Dependency Bill of Materials (Zero GPL Contamination):
  * VerbaEdge Application & Kotlin/JNI Glue     : Apache-2.0
  * llama.cpp (>= v1.0.0 / b12815)              : MIT
  * whisper.cpp (>= v1.9.6, ggml v1.0.0)        : MIT
  * sherpa-onnx AAR (>= v2.0.3, espeak-free)    : Apache-2.0
  * Silero VAD (silero_vad.onnx)                : MIT
  * Qwen3.5-0.8B / Qwen2.5-1.5B-Instruct        : Apache-2.0
  * Whisper Tiny / Base Multilingual Weights    : MIT
  * Piper VITS Voice Weights                    : MIT
  * Permissive IPA Lexicons + G2P Normalizer    : Apache-2.0 / MIT / BSD
  * OkHttp + kotlinx.serialization              : Apache-2.0
  * NOTE: Because sherpa-onnx >= v2.0.0 removed GPL espeak-ng and piper-phonemize
    (#4055), VerbaEdge NEVER ships espeak-ng-data/ or GPL phonemizers. Text is
    converted via pure Apache-2.0/MIT IPA lexicons + PermissiveG2P (Section 8).

Core Capabilities & Zero-Disruption Experience Guarantees:
1. Smooth Full-Duplex Hands-Free Conversation:
   - Always-on local Silero VAD with automatic endpointing, 300 ms zero-clip
     pre-roll buffer, 10 ms audio fade-out ramp (zero speaker click/pop), and
     sub-150 ms hardware-AEC barge-in while the assistant speaks.
2. Implicit Multilingual Auto-Detection:
   - Whisper auto-identifies spoken English, Spanish, French, German, etc.
     using language-pool-restricted argmax over enabled languages (preventing
     short-word misclassification); the LLM replies natively in that language.
3. Explicit Cross-Language Switching:
   - Speaking in one language to switch to another (e.g., "Speak to me in
     Spanish from now on") emits a grammar-enforced [lang:es] header in tokens
     1-4, asynchronously pre-warming the Spanish TTS model while Sentence 1
     still generates so language switching happens seamlessly mid-turn.
4. Offline Core + Optional Keyless Live Web Grounding ("Offline -> Online"):
   - Speech recognition, LLM reasoning, and TTS synthesis ALWAYS execute locally
     with zero paid LLM API keys.
   - When connectivity and Live Web Grounding are ON, a zero-token Kotlin router
     fetches compact live JSON via self-hosted SearXNG/RustXNG or keyless tools
     (Open-Meteo non-commercial weather/geocoding, Wikipedia REST, HN Algolia)
     so the local model answers accurately with current facts.
   - Only sanitized search keywords leave the device; audio, conversation state,
     cookies, and user identity remain strictly on-device.
5. Zero-Heat & Zero-Kill Safety (< 1.80 GB RSS + ADPF Thermal Governor):
   - Single-process native Kotlin + C++ JNI architecture, unified ONNX Runtime
     shared library, Q8_0 quantized KV cache, 0 background polling, network/CPU
     staggering (zero modem + CPU heat stacking), and dynamic ADPF throttling.

================================================================================
2. TARGET HARDWARE CONSTRAINTS & MEMORY ARCHITECTURE
================================================================================

VerbaEdge targets both older 4 GB RAM phones and modern Android 17 hardware:

  * System Memory         : 4 GB LPDDR4X RAM (OS + system services consume
                            ~1.8 - 2.2 GB, leaving ~1.5 - 1.8 GB before Android
                            lmkd or Android 17 cgroup-v2 MemoryLimiter kills
                            heavy processes).
  * CPU Topology          : 64-bit ARMv8-A (arm64-v8a) Octa-Core big.LITTLE
                            (4x Cortex-A73 performance cores + 4x Cortex-A53
                            efficiency cores).
  * CRITICAL ISA RULE     : Cortex-A73 and Cortex-A53 implement baseline
                            ARMv8.0-A + NEON + ARM_FMA. They do NOT support
                            ARMv8.2-A DOTPROD, I8MM, or SVE extensions. Compiling
                            with -march=armv8.2-a+dotprod WILL CAUSE IMMEDIATE
                            SIGILL (Illegal Instruction) CRASHES AT RUNTIME.
  * Compute Backend       : CPU-only NEON execution (n_gpu_layers = 0). On
                            shared-memory mid-tier mobile GPUs, OpenCL/Vulkan
                            offload duplicates tensor buffers in RAM, risks
                            driver instability, and accelerates thermal soak.
  * Storage Subsystem     : ~32 GB free eMMC 5.1 flash (~250-300 MB/s sequential,
                            slower random I/O than UFS). Requires async voice
                            pre-warming and strict RSS limits so Linux kswapd
                            does not evict hot mmap'd LLM weight pages.
  * OS Compatibility      : minSdk = 28 (Android 9.0), compileSdk = 37,
                            targetSdk = 37 (Android 17). Full 16 KB ELF page
                            alignment, WIU Foreground Service compliance, API 37
                            ACCESS_LOCAL_NETWORK runtime permission, and ADPF.

--------------------------------------------------------------------------------
2.1 CRITICAL NOTE ON mmap() MEMORY BEHAVIOR
--------------------------------------------------------------------------------
Memory-mapping (use_mmap = true) avoids creating duplicate anonymous heap
copies of model weights. However, autoregressive token decoding reads 100% of
active LLM layers on every token, forcing the kernel to keep those file-backed
pages hot in page cache / RSS. Always budget the full quantized model file size
plus KV/state and scratch buffers inside the 1,800 MB active RAM ceiling.

--------------------------------------------------------------------------------
2.2 VERIFIED MEMORY BUDGET PROFILES (UNIT-CONSISTENT MB, < 1,800 MB CEILING)
--------------------------------------------------------------------------------
All RAM rows below use consistent megabytes (1 GB = 1,000 MB; binary GiB notes
shown in parentheses for /proc/self/statm cross-checks).

PROFILE A: ULTRA-FAST, ZERO-HEAT & ONLINE-GROUNDED DEFAULT (Recommended)
  * Why Optimal for Thermal Smoothness: External JSON snippets from Open-Meteo,
    Wikipedia, or SearXNG/RustXNG give Qwen3.5-0.8B high factual accuracy using
    ~40% fewer FLOPs and ~300 MB less RAM than a 1.5B model—cutting latency and
    preventing chassis heat soak.
  * App UI + Kotlin + OkHttp + Audio + G2P  : ~110 MB
  * Silero VAD (silero_vad.onnx)            :  ~15 MB
  * Whisper Tiny Multilingual (q5_1)        : ~140 MB  (~32 MB file on disk)
  * LLM: Qwen3.5-0.8B (Q4_K_M, n_ctx=2048,
         q8_0 KV cache + DeltaNet state)    : ~850 MB  (~533 MB file on disk)
  * Piper TTS (1 active voice + lexicon)    : ~100 MB  (~45-75 MB voice + ~15 MB)
  ---------------------------------------------------------------------------
  PEAK CONCURRENT RAM                       : ~1,215 MB (~1.22 GB / 1.19 GiB)
  HEADROOM BELOW 1,800 MB CEILING           : ~585 MB (Wide safety buffer against
                                              lmkd & Android 17 MemoryLimiter)

PROFILE B: ~1.5B PARAMETER CLASS (Maximum Pure-Offline Reasoning Under 1.8 GB)
  * App UI + Kotlin + OkHttp + Audio + G2P  : ~110 MB
  * Silero VAD (silero_vad.onnx)            :  ~15 MB
  * Whisper Tiny Multilingual (q5_1)        : ~140 MB  (~32 MB file on disk)
  * LLM: Qwen2.5-1.5B-Instruct (Q4_0 or
         IQ4_XS, n_ctx=1024, q8_0 KV cache) : ~1,150 MB (~896-940 MB file)
  * Piper TTS (LRU-1 active voice)          : ~100 MB
  ---------------------------------------------------------------------------
  PEAK CONCURRENT RAM                       : ~1,515 MB (~1.52 GB / 1.48 GiB)
  HEADROOM BELOW 1,800 MB CEILING           : ~285 MB (MemoryWatchdog strict mode)

PROFILE C: HIGH-ACCURACY MULTILINGUAL STT (Whisper Base Phase-Swap Mode)
  * When noisy environments or non-English accuracy demand Whisper Base
    (ggml-base-q5_1, ~60 MB disk, ~200 MB active RAM) alongside a 1.5B LLM:
    - Keep Resident Baseline: App UI + Kotlin + Audio + G2P (~110 MB) +
      Silero VAD (~15 MB) + LLM (~1,150 MB) = ~1,275 MB base resident.
    - Phase 1 (Listen): Load whisper-base-q5_1 (~200 MB) -> transcribe ->
      immediately call whisper_free() to release ~200 MB.
    - Phase 2 (Speak): Stream LLM -> pre-warm & speak Piper TTS (~100 MB).
  ---------------------------------------------------------------------------
  PEAK RAM DURING LISTEN PHASE              : ~1,475 MB (~1.48 GB / 1.44 GiB)
  PEAK RAM DURING SPEAK PHASE               : ~1,375 MB (~1.38 GB / 1.34 GiB)

Storage Budget (~32 GB Free Available):
  * 1 Quantized LLM (0.8B or 1.5B)          : ~0.53 - 0.94 GB
  * Whisper Tiny (~32 MB) + Base (~60 MB)   : ~0.09 GB
  * Silero VAD                              : ~0.002 GB
  * 6-8 Piper Voice Packs + Apache-2.0 Lex. : ~0.45 - 0.55 GB
  ---------------------------------------------------------------------------
  TOTAL DISK USAGE                          : ~1.07 - 1.58 GB (< 5% of 32 GB)

--------------------------------------------------------------------------------
2.3 VERIFIED MULTILINGUAL MODEL COVERAGE & QUANTIZATION MATRIX
--------------------------------------------------------------------------------
End-to-end voice-to-voice coverage equals the intersection of VAD, STT, LLM,
downloaded Piper voice packs, and permissive G2P lexicons/rules:

  * VAD  (silero_vad.onnx)            : Language-agnostic (trained on 6,000+
                                        languages; acoustic boundary detection).
  * STT  (ggml-tiny-q5_1.bin)         : 99 languages (~32 MB disk, ~110-150 MB
                                        RAM; ~15-19% Spanish WER on clean/MLS
                                        speech, higher on noisy speech). NEVER
                                        use ".en" models.
  * STT  (ggml-base-q5_1.bin)         : 99 languages (~60 MB disk, ~180-220 MB
                                        RAM; ~11-13% Spanish WER on clean/MLS
                                        speech). Use Profile C swap for noisy
                                        non-English speech.
  * LLM  (Qwen3.5-0.8B Q4_K_M)        : 201 languages & dialects (Apache-2.0).
                                        Hybrid Gated DeltaNet + Attention model.
                                        Use text-only GGUF (omit mmproj vision
                                        projector) and keep enable_thinking=false.
  * LLM  (Qwen2.5-1.5B-Instruct)      : 29+ languages natively (Apache-2.0). Pure
                                        GQA Transformer supporting partial KV
                                        sliding-window turn eviction.
  * TTS  (Piper VITS via sherpa-onnx) : 30-40+ languages / 50+ locales (MIT
                                        weights; ~60-120 MB RAM). Sample rate is
                                        16,000 Hz (low) or 22,050 Hz (med/high).
                                        Driven via Apache-2.0 lexicon.txt +
                                        GenerationConfig.phonemeCodepoints (zero
                                        espeak-ng!).
                                        (Note: Optional Apache-2.0 KittenTTS
                                        Nano/Pico fits ultra-tiny ~40-50 MB RAM
                                        for English/supported voices; Kokoro-82M
                                        uses ~750-850 MB RAM and breaks the
                                        1.8 GB budget; Supertonic 3 weights use
                                        Open RAIL-M rather than Apache-2.0/MIT.)

================================================================================
3. SYSTEM ARCHITECTURE & PROJECT STRUCTURE
================================================================================

High-Level Pipeline (Dual-Mode Offline + Online Grounding):

  [Mic 16 kHz PCM + Hardware AcousticEchoCanceler + NoiseSuppressor]
        |
        v (Pre-allocated ring buffer; zero per-frame allocations)
  [Silero VAD (sherpa-onnx, ~15 MB)]
        |-- (Sustained voice > 128 ms while SPEAKING) --> [BARGE-IN: 10 ms fade
        |                                                   + Flush AudioTrack]
        |-- (Silence > 600 ms after speech)
        v
  [whisper.cpp (>= v1.9.6): whisper_lang_auto_detect() pool-filtered + full()]
        |---> Outputs: (transcript, detected_lang)
        |
        +--> [Zero-Token Kotlin Intent Router (< 2 ms)]
        |       |-- Needs Live Info & Online?
        |       |     (Play cached micro-ack PCM; complete fetch BEFORE LLM!)
        |       |     -> [LruCache (15m)] -> [Open-Meteo / Wiki / SearXNG JSON]
        |       |     -> Condense to <= 250 tokens [web_facts]
        |       |-- Pure Chat / Switch Lang / Offline? -> Skip network (0 ms)
        v
  [LanguageStateMachine + Compact PromptEnvelope]
        |---> Formats: "[stt_lang:es][session_lang:en] + optional [web_facts]"
        v
  [llama.cpp >= v1.0.0 JNI (q8_0 KV cache, ADPF-paced 2-4 P-core threads)]
        |---> Streams UTF-8 byte-buffered tokens: "[lang:es] Hoy en Lima..."
        v
  [TagParser & SentenceChunker]
        |-- Parses "[lang:xx]" in first 4 tokens -> updates session_lang
        |-- Triggers async PiperVoiceManager.prepareLanguageAsync() on IO
        |-- Splits clean spoken text on [. ! ? ; \n] boundaries
        v
  [PermissivePhonemizer (Apache-2.0 Lexicon + IPA Rules -> Codepoints)]
        |---> Feeds GenerationConfig.phonemeCodepoints / tokens
        v
  [PiperVoiceManager (sherpa-onnx >= v2.0.3 OfflineTts LRU-1 Swapper)]
        |---> Streams FloatArray chunks at dynamic tts.sampleRate() -> PCM
        v
  [AudioTrack MODE_STREAM + PERFORMANCE_MODE_LOW_LATENCY Playback]

Directory Layout (Android Studio Project):

  VerbaEdge/
  |-- app/
  |   |-- build.gradle.kts
  |   |-- src/main/
  |   |   |-- AndroidManifest.xml
  |   |   |-- res/xml/
  |   |   |   |-- network_security_config.xml
  |   |   |-- cpp/
  |   |   |   |-- CMakeLists.txt
  |   |   |   |-- third_party/
  |   |   |   |   |-- llama.cpp/          (pinned >= v1.0.0 / b12815)
  |   |   |   |   |-- whisper.cpp/        (pinned >= v1.9.6, ggml v1.0.0)
  |   |   |   |-- jni/
  |   |   |   |   |-- verba_llama_jni.cpp
  |   |   |   |   |-- verba_whisper_jni.cpp
  |   |   |   |   |-- verba_mem_utils.cpp
  |   |   |-- jniLibs/arm64-v8a/
  |   |   |   |-- libsherpa-onnx-jni.so   (from sherpa-onnx >= v2.0.3 AAR)
  |   |   |   |-- libonnxruntime.so       (16 KB ELF aligned)
  |   |   |-- java/com/verbaedge/assistant/
  |   |   |   |-- VerbaEdgeApp.kt
  |   |   |   |-- audio/
  |   |   |   |   |-- AudioCaptureManager.kt
  |   |   |   |   |-- AudioPlaybackManager.kt
  |   |   |   |   |-- VadDetector.kt
  |   |   |   |-- nativebridge/
  |   |   |   |   |-- LlamaEngine.kt
  |   |   |   |   |-- WhisperEngine.kt
  |   |   |   |-- tts/
  |   |   |   |   |-- PermissivePhonemizer.kt
  |   |   |   |   |-- TextNormalizer.kt
  |   |   |   |   |-- PiperVoiceManager.kt
  |   |   |   |   |-- VoiceRegistry.kt
  |   |   |   |-- web/
  |   |   |   |   |-- IntentRouter.kt
  |   |   |   |   |-- WebGroundingClient.kt
  |   |   |   |   |-- SearxngProvider.kt
  |   |   |   |   |-- KeylessMicroTools.kt
  |   |   |   |   |-- LocationResolver.kt
  |   |   |   |-- orchestrator/
  |   |   |   |   |-- VoiceLoopOrchestrator.kt
  |   |   |   |   |-- LanguageStateMachine.kt
  |   |   |   |   |-- ContextWindowManager.kt
  |   |   |   |   |-- SentenceChunker.kt
  |   |   |   |   |-- MemoryWatchdog.kt
  |   |   |   |   |-- ThermalGovernor.kt
  |   |   |   |-- service/
  |   |   |   |   |-- VoiceAssistantService.kt
  |   |   |   |-- storage/
  |   |   |   |   |-- ModelProvisioner.kt
  |   |   |   |-- ui/
  |   |   |       |-- MainActivity.kt
  |   |   |       |-- VoiceScreen.kt
  |   |   |       |-- ModelSetupScreen.kt
  |   |   |       |-- DiagnosticsOverlay.kt
  |-- settings.gradle.kts

================================================================================
4. STEP-BY-STEP IMPLEMENTATION PLAN
================================================================================

--------------------------------------------------------------------------------
STEP 1: ANDROID STUDIO, NDK, 16 KB ALIGNMENT & ANDROID 17 GRADLE CONFIG
--------------------------------------------------------------------------------
1.1 Install Android Studio with:
    - Android SDK Platform 37 (compileSdk = 37, targetSdk = 37, minSdk = 28)
    - Android NDK r27b+ (or NDK r28+, which enables 16 KB ELF alignment by
      default; r27b+ requires ANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON)
    - CMake 3.22.1+

1.2 Configure app/build.gradle.kts:
    - Restrict ABI strictly to arm64-v8a (cuts APK bloat and avoids 32-bit
      virtual address exhaustion) and pass safe ARMv8.0-A + 16 KB flags:

        android {
            namespace = "com.verbaedge.assistant"
            compileSdk = 37
            defaultConfig {
                applicationId = "com.verbaedge.assistant"
                minSdk = 28
                targetSdk = 37
                ndk {
                    abiFilters += listOf("arm64-v8a")
                }
                externalNativeBuild {
                    cmake {
                        arguments += listOf(
                            "-DANDROID_STL=c++_shared",
                            "-DANDROID_SUPPORT_FLEXIBLE_PAGE_SIZES=ON",
                            "-DGGML_NATIVE=OFF",
                            "-DGGML_OPENMP=OFF",
                            "-DGGML_LLAMAFILE=OFF",
                            "-DLLAMA_OPENSSL=OFF",
                            "-DWHISPER_BUILD_EXAMPLES=OFF",
                            "-DWHISPER_BUILD_TESTS=OFF",
                            "-DLLAMA_BUILD_EXAMPLES=OFF",
                            "-DLLAMA_BUILD_TESTS=OFF"
                        )
                        cppFlags += listOf("-std=c++17", "-O3", "-fvisibility=hidden")
                    }
                }
            }
            androidResources {
                noCompress += listOf("onnx", "gguf", "bin", "ort")
            }
            packaging {
                jniLibs {
                    useLegacyPackaging = false
                }
            }
        }

    - Note on GGML_OPENMP=OFF:
      Disabling OpenMP avoids shipping conflicting libomp.so runtimes and stops
      OpenMP from spawning competing 8-core thread pools across Whisper and
      Llama. Both engines manage pthreads cleanly via explicit n_threads = 2..4.

1.3 Configure AndroidManifest.xml Permissions, TLS Policy & API 37 Rules:
    - Required runtime & service permissions:
        * android.permission.RECORD_AUDIO (runtime)
        * android.permission.FOREGROUND_SERVICE
        * android.permission.FOREGROUND_SERVICE_MICROPHONE (API 34+)
        * android.permission.FOREGROUND_SERVICE_MEDIA_PLAYBACK (API 34+)
        * android.permission.ACCESS_NETWORK_STATE
        * android.permission.INTERNET
        * android.permission.ACCESS_COARSE_LOCATION (optional runtime; zero GPS!)
        * android.permission.ACCESS_LOCAL_NETWORK (API 37 runtime permission in
          NEARBY_DEVICES group; request at runtime ONLY if the user enables a
          self-hosted LAN SearXNG/RustXNG endpoint)
        * android.permission.WAKE_LOCK (acquired strictly during active voice loop)
    - Cleartext & Self-Hosted LAN Security Policy:
        * Do NOT blindly trap users with global usesCleartextTraffic="false"
          if local HTTP LAN endpoints are supported, nor open public HTTP!
        * Recommended default: Configure android:networkSecurityConfig="@xml/
          network_security_config" with <base-config cleartextTrafficPermitted=
          "false">, trusting system + user CAs (<certificates src="user"/>)
          so TLS/Tailscale/Caddy LAN servers work cleanly, plus <domain> rules
          for localhost / 127.0.0.1. If plain HTTP RFC1918 LAN support is
          enabled in settings, validate in Kotlin WebGroundingClient that ALL
          non-LAN hosts strictly reject http:// (HTTPS-mandatory on WAN).
    - Android 17 Adaptive & Service Rules:
        * Do NOT declare android:screenOrientation="portrait" locks; large
          displays (sw >= 600dp) ignore orientation locks starting in API 36,
          and API 37 removes the developer opt-out completely. Use adaptive
          Jetpack Compose WindowSizeClass layouts.
        * Do NOT declare a dataSync Foreground Service (subject to 6h/24h limits
          and RemoteServiceException crashes if stopSelf() misses onTimeout()).
        * Keep android:largeHeap="false" (default; caps ART heap growth ceiling
          so GC reclaims Kotlin objects promptly alongside large native heaps).

--------------------------------------------------------------------------------
STEP 2: NATIVE ENGINE BUILD (CMakeLists.txt + sherpa-onnx)
--------------------------------------------------------------------------------
2.1 Clone pinned submodules under app/src/main/cpp/third_party/:
    - ggml-org/llama.cpp (pin >= v1.0.0 / b12815; SemVer-stable llama.h C API)
    - ggml-org/whisper.cpp (pin >= v1.9.6; synced with ggml v1.0.0)

2.2 CRITICAL: Preventing Duplicate ggml Symbol Collisions
    - Both llama.cpp and whisper.cpp embed ggml symbols (including GGML_API).
      Building with -fvisibility=hidden alone does NOT prevent collisions if
      static archives export GGML_API symbols. Use one of two clean solutions:
        * Option A (Recommended): Build two isolated JNI shared libraries—
          libverba_llama.so and libverba_whisper.so—and pass linker flag
          "-Wl,--exclude-libs,ALL" (or a linker version script exporting only
          JNI_OnLoad / Java_com_verbaedge_*) so zero ggml symbols leak out.
        * Option B: Compile one shared libggml.so from the synced ggml v1.0.0
          tree and dynamically link both libverba_llama.so and libverba_whisper.so.

2.3 Safe ARMv8.0-A CMake Flags & 16 KB Alignment Verification:
    - NEVER pass -march=armv8.2-a+dotprod, -march=armv8.4-a, or -mcpu=cortex-a76.
    - Explicitly pin baseline ARMv8.0-A in CMakeLists.txt:
        set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
        set(GGML_CPU_ARM_ARCH "armv8-a" CACHE STRING "" FORCE)
    - Set 16 KB ELF page alignment linker options (required for NDK r27; harmless
      on NDK r28+):
        target_link_options(verba_llama PRIVATE
            "-Wl,-z,max-page-size=16384"
            "-Wl,-z,common-page-size=16384"
            "-Wl,--exclude-libs,ALL")
        target_link_options(verba_whisper PRIVATE
            "-Wl,-z,max-page-size=16384"
            "-Wl,-z,common-page-size=16384"
            "-Wl,--exclude-libs,ALL")
    - Verify after build with check_elf_alignment.sh / llvm-objdump -p that
      every .so inside the APK has LOAD segments aligned to 2**14.

2.4 Integrate Apache-2.0 sherpa-onnx (Silero VAD + Piper TTS):
    - Use official k2-fsa/sherpa-onnx Android AAR (pin >= v2.0.3, Apache-2.0).
      Verify bundled libonnxruntime.so and libsherpa-onnx-jni.so pass 16 KB
      ELF alignment checks.
    - Silero VAD and OfflineTts dynamically share the single loaded
      libonnxruntime.so (~15 MB runtime code/env overhead, process-wide OrtEnv
      singleton) rather than bundling a second ML runtime.
    - Keep sherpa-onnx 100% free of GPL espeak-ng / piper-phonemize; feed all
      TTS text through VerbaEdge's Apache-2.0/MIT lexicon + PermissivePhonemizer
      pipeline (Step 8).

--------------------------------------------------------------------------------
STEP 3: MODEL PROVISIONING & STORAGE LAYOUT
--------------------------------------------------------------------------------
3.1 Directory Layout in App-Private Storage:
    Use context.filesDir/models (internal FBE-encrypted storage, requires zero
    storage permissions on Android 9-17):

      /data/user/0/com.verbaedge.assistant/files/models/
      |-- llm/
      |   |-- qwen3.5-0.8b-q4_k_m.gguf          (~533 MB; text-only, NO mmproj)
      |   |-- qwen2.5-1.5b-instruct-iq4_xs.gguf (~896 MB; Profile B offline)
      |-- stt/
      |   |-- ggml-tiny-q5_1.bin                (~32 MB; Multilingual, 99 langs)
      |   |-- ggml-base-q5_1.bin                (~60 MB; Profile C Swap, 99 langs)
      |-- vad/
      |   |-- silero_vad.onnx                   (~2 MB; bundled or downloaded)
      |-- tts/
          |-- en_US/
          |   |-- model.onnx
          |   |-- tokens.txt
          |   |-- lexicon.txt                   (Apache-2.0/MIT word->IPA map)
          |-- es_ES/ ...                        (1 voice pack + lexicon per locale)
          |-- fr_FR/ ...
          |-- de_DE/ ...
          |-- hi_IN/ ...                        (e.g., hi_IN-rohan-medium)
          |-- ja_JP/ ...

3.2 Integrity Checks, Text-Only Guard & Cached Micro-Ack Clips:
    - Verify SHA-256 on download/import before memory-mapping any binary.
    - NEVER use ".en" Whisper models; verify multilingual token vocab on load.
    - For Qwen3.5-0.8B, NEVER download or load the multimodal vision mmproj GGUF.
    - During setup, synthesize once and cache 1 short micro-acknowledgment clip
      per language in RAM (~40 KB PCM each at matching sample rate: "Checking..."
      / "Un momento...") so live web lookups play smooth feedback with 0 CPU/TTS
      startup delay.

--------------------------------------------------------------------------------
STEP 4: FULL-DUPLEX AUDIO PIPELINE, AEC & CLICK-FREE BARGE-IN
--------------------------------------------------------------------------------
4.1 Audio Capture (AudioCaptureManager.kt):
    - Format: 16,000 Hz, ENCODING_PCM_16BIT, CHANNEL_IN_MONO.
    - Thread Priority: Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO).
    - Source: MediaRecorder.AudioSource.VOICE_COMMUNICATION (hardware-enforced
      AEC/voice path on compliant Android devices).
    - Explicitly attach AcousticEchoCanceler.create(sessionId) and
      NoiseSuppressor.create(sessionId) when isAvailable() is true.
    - Pass captured audio through pre-allocated ShortArray/FloatArray rings—
      ZERO per-frame heap allocations (eliminates GC audio hiccups) and ZERO
      temporary .wav files.

4.2 Continuous VAD & Smooth Barge-In State Machine (VadDetector.kt):
    - Configure SileroVadModelConfig inside VadModelConfig (sampleRate = 16000,
      numThreads = 1, provider = "cpu"):
        * model              = ".../silero_vad.onnx"
        * threshold          = 0.50f
        * minSilenceDuration = 0.60f  (600 ms pause closes user turn)
        * minSpeechDuration  = 0.25f  (250 ms ignores coughs/clicks)
        * windowSize         = 512    (32 ms frames at 16 kHz)
        * maxSpeechDuration  = 20.0f  (caps utterance RAM)
    - Maintain a 300 ms circular pre-roll ring so initial consonants never clip.
    - CLICK-FREE BARGE-IN LOGIC:
        * Require 4 consecutive VAD speech frames (~128 ms sustained speech) with
          RMS safely above an adaptive ambient + speaker-bleed floor while
          VoiceState == SPEAKING.
        * On Barge-In:
            1. Apply a ~10 ms linear volume/gain fade-out or zero-crossing ramp
               before pause() + flush() on AudioTrack (< 25 ms total, eliminates
               audible speaker click/pop).
            2. Cancel active OkHttp Call (Call.cancel()), set C++ atomic
               abort_flag = true so llama_decode() exits via abort_callback,
               and return 0 from OfflineTts generateWithConfigAndCallback().
            3. Drain sentence Channel and transition seamlessly to LISTENING.

--------------------------------------------------------------------------------
STEP 5: MULTILINGUAL WHISPER JNI & LANGUAGE IDENTIFICATION
--------------------------------------------------------------------------------
5.1 C++ JNI Implementation (verba_whisper_jni.cpp):
    - Step 1 (Restricted-Pool Language ID, prevents short-word errors):
        * Compute mel spectrogram with whisper_pcm_to_mel(ctx, pcm, n, threads).
        * Run whisper_lang_auto_detect(ctx, 0, threads, lang_probs) to obtain
          probabilities across all Whisper language IDs.
        * Compute argmax STRICTLY over the user's enabled language pool (e.g.,
          ["en", "es", "fr"])—not all 99 languages—so 1-2 word utterances
          ("Hola", "OK", "Sí") never misclassify into obscure languages.
        * Note: Do NOT rely on params.language = "auto" inside whisper_full()
          alone, because whisper_full() has no native language whitelist filter.
    - Step 2 (Transcribe with Selected Language):
        * Configure whisper_full_params:
            params.strategy        = WHISPER_SAMPLING_GREEDY;
            params.n_threads       = thermalGovernor.sttThreads(); // 2 to 4
            params.language        = whisper_lang_str(best_lang_id);
            params.detect_language = false; // false = run full transcription
                                            // (true = LID-only early exit!)
            params.translate       = false; // keep native es/fr/de output
            params.no_context      = true;  // prevent cross-turn hallucination
            params.suppress_blank  = true;
            params.abort_callback  = verba_stt_abort_cb;
        * Verify final language ID via whisper_full_lang_id(ctx).
    - Short-Utterance Guard: If audio duration < 0.7s AND <= 2 words (or top-2
      pool margin is narrow), forward sessionLang as a strong continuity hint.
    - Lifecycle Hygiene: Always release JNI pointers/arrays, encode output
      UTF-8 strings safely via jbyteArray -> String(bytes, Charsets.UTF_8), and
      call whisper_free(ctx) deterministically in Closeable hooks.

5.2 Phase-Swap Mode (For Whisper Base under Profile C):
    - Load ggml-base-q5_1.bin just-in-time on end-of-speech, transcribe, and
      call whisper_free(ctx) immediately before LLM prefill begins.

--------------------------------------------------------------------------------
STEP 6: NATIVE llama.cpp (>= v1.0.0) JNI, MEMORY MANAGEMENT & THERMAL PACING
--------------------------------------------------------------------------------
6.1 Context & Quantization Configuration (verba_llama_jni.cpp):
    - Load GGUF cleanly:
        llama_model_params mparams = llama_model_default_params();
        mparams.n_gpu_layers = 0;       // CPU-only NEON (no GPU RAM bloat)
        mparams.use_mmap     = true;    // Share clean file-backed weight pages
        mparams.use_mlock    = false;   // NEVER mlock on 4 GB RAM devices!
    - Initialize context using v1.0.0 SemVer C API:
        llama_context_params cparams = llama_context_default_params();
        cparams.n_ctx           = 2048; // 2048 for 0.8B, 1024 for 1.5B
        cparams.n_batch         = 256;  // Caps prefill scratch RAM
        cparams.n_ubatch        = 128;
        cparams.n_threads       = thermalGovernor.decodeThreads();  // 2..4
        cparams.n_threads_batch = thermalGovernor.prefillThreads(); // 2..4
        cparams.type_k          = GGML_TYPE_Q8_0; // Fastest 8-bit on ARMv8.0-A
        cparams.type_v          = GGML_TYPE_Q8_0;
        cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
        cparams.abort_callback  = verba_abort_cb; // Instant barge-in stop
        cparams.abort_callback_data = &abort_flag;
    - Note on KV Cache: llama.cpp v1.0.0 also supports GGML_TYPE_F8_E4M3 (FP8)
      KV caches, but GGML_TYPE_Q8_0 remains faster and lower-overhead on
      ARMv8.0-A CPUs lacking native FP8 vector instructions (~50% KV RAM drop
      vs FP16; flash attention required for quantized V cache).

6.2 Architecture-Aware Context Window Management (ContextWindowManager.kt):
    - Hard-cap generation to max_tokens = 100..120 (or 60-80 when warm/hot) so
      CPU bursts terminate promptly before thermal buildup.
    - Maintain an explicit Kotlin TurnHistory ring buffer (System Prompt + turn
      pairs) mirroring tokens evaluated in C++. When n_past + incoming_tokens +
      max_gen_tokens > n_ctx * 0.80 (or MemoryWatchdog hits YELLOW):
        * For Qwen3.5-0.8B (Profile A — Hybrid Gated DeltaNet + Attention):
          NEVER call partial middle-turn llama_memory_seq_rm(mem, 0, p0, p1)!
          Gated DeltaNet stores cumulative path-dependent recurrent states, so
          llama_memory_recurrent::seq_rm forbids partial middle slicing and
          returns false. Instead, perform a clean full reset
          llama_memory_seq_rm(mem, 0, -1, -1) and immediately re-prefill
          [System Prompt + last 1-2 turn pairs] (~250-350 tokens, ~0.3-0.6s on
          0.8B). This keeps DeltaNet state 100% mathematically sound and crash-
          free across unlimited conversation turns.
        * For Qwen2.5-1.5B-Instruct (Profile B — Pure GQA Transformer):
          Perform fast zero-recompute sliding-window KV eviction via partial
          llama_memory_seq_rm + position shift, retaining System Prompt + last
          2 turn pairs.

6.3 Thinking-Mode Enforcement & Modified-UTF-8 Safety:
    - Qwen3.5-0.8B defaults to non-thinking mode (enable_thinking=false) out of
      the box; nevertheless, ALWAYS enforce enable_thinking=false in the chat
      template (and guard against community GGUF templates that default to
      thinking by pre-closing empty "<think>\n</think>\n" if emitted) so zero
      hidden thinking tokens ever stall TTS or spike CPU heat.
    - Buffer incomplete multi-byte UTF-8 BPE sequences (crucial for Spanish
      accents á, é, í, ó, ú, ñ, ¿, ¡) in C++ before emitting complete UTF-8
      byte slices to Kotlin via jbyteArray -> String(bytes, Charsets.UTF_8)
      (never JNI NewStringUTF, which crashes CheckJNI on non-Modified UTF-8!).

--------------------------------------------------------------------------------
STEP 7: LANGUAGE STATE MACHINE & PROMPT CONTRACT
--------------------------------------------------------------------------------
7.1 Concise System Prompt Template:
    """
    You are VerbaEdge, a concise voice assistant.
    Always start every reply with an exact language tag [lang:xx] using
    ISO-639-1 codes (en, es, fr, de, pt, it, hi, ja, zh).
    Rules:
    1. Read [stt_lang:xx][session_lang:yy] on user input.
    2. Reply in [stt_lang:xx] unless the user explicitly asks to switch
       languages ("Speak in Spanish", "Habla en inglés", etc.), in which case
       immediately switch and emit the new [lang:zz] tag.
    3. If [web_facts] are provided, answer accurately using only those facts
       plus common sense. If [web_facts] are missing, answer directly.
    4. Speak naturally in 1 to 3 short sentences. Never output markdown,
       asterisks, bullet points, URLs, emojis, abbreviations, or code blocks.
    """

7.2 Input Wrapping & Deterministic Tag Extraction:
    - Feed "[stt_lang:es][session_lang:en] ¿Qué tiempo hace hoy en Madrid?" +
      optional "[web_facts]\n1. ...\n2. ..."
    - Enforce output prefix "[lang:xx] " via a tiny llama.cpp GBNF grammar rule
      (plus 12-char TagParser fallback) so voice language routing never fails.

--------------------------------------------------------------------------------
STEP 8: APACHE-2.0 STREAMING TTS, PERMISSIVE PHONEMIZER & PLAYBACK
--------------------------------------------------------------------------------
8.1 SentenceChunker.kt:
    - Strip [lang:xx] and any stray markdown characters; split spoken clauses on
      [. ! ? ; \n] or long commas (> 90 chars; min chunk >= 12 chars) and push
      into a bounded Channel(capacity = 4).

8.2 PermissivePhonemizer.kt & TextNormalizer.kt (Strict Apache-2.0 / MIT):
    - Replaces GPL espeak-ng / piper-phonemize completely inside sherpa-onnx >=
      v2.0.3:
        1. TextNormalizer expands numbers, ordinals, percentages, times, and
           currencies into clean spoken words in the target language (e.g.,
           "24 °C" -> "24 degrees Celsius" / "24 grados").
        2. OfflineTtsVitsModelConfig loads the language's permissive IPA
           lexicon.txt + tokens.txt alongside Piper model.onnx.
        3. For OOV words (or full-sentence control), PermissivePhonemizer maps
           text to IPA phonemes using:
             * Rule-based orthography-to-IPA (highly accurate for phonemic
               languages: es, it, pt, de, hi, fr rules) + permissive Apache-2.0
               / MIT dictionaries (Misaki / CMUdict-IPA for en) / Apache-2.0
               fallback G2P.
           Phoneme strings convert to Unicode IntArray codepoints matching the
           Piper model's phoneme_id_map and pass directly into sherpa-onnx via:
             tts.generateWithConfigAndCallback(
                 text = "",
                 config = GenerationConfig(phonemeCodepoints = codepoints, ...),
                 callback = { samples -> ... }
             )
           Returning 1 continues synthesis; returning 0 aborts cleanly on
           barge-in.

8.3 PiperVoiceManager.kt (Singleton Lifecycle + eMMC Latency Hiding):
    - Maintain singleton OfflineTts lifecycle (never recreate per sentence).
    - Because TagParser reads [lang:xx] in the first ~4 LLM tokens (~200 ms),
      call voiceManager.prepareLanguageAsync("es") immediately on
      Dispatchers.IO while the LLM generates Sentence 1 (~800-1,400 ms). This
      overlaps and masks eMMC flash read latency (~350-700 ms).
    - Always call currentTts.release() BEFORE initializing nextTts (strict LRU-1
      on Profile B/C; optional LRU-2 on Profile A when MemoryWatchdog is GREEN
      for 0 ms bilingual EN<->ES switching).

8.4 AudioPlaybackManager.kt (Dynamic Rate + Click-Free Streaming):
    - Query sampleRate = tts.sampleRate() on model switch (16,000 Hz for low
      Piper packs, 22,050 Hz for medium/high packs)—never hardcode 22.05 kHz!
    - Convert normalized FloatArray samples returned by generateWithConfigAndCallback
      into clamped 16-bit PCM (or configure ENCODING_PCM_FLOAT cleanly).
    - Build AudioTrack with AudioAttributes USAGE_VOICE_COMMUNICATION and
      CONTENT_TYPE_SPEECH, AudioTrack.MODE_STREAM (via setTransferMode(
      AudioTrack.MODE_STREAM)), and AudioTrack.PERFORMANCE_MODE_LOW_LATENCY
      (API 26+), writing on a Process.THREAD_PRIORITY_URGENT_AUDIO thread.

--------------------------------------------------------------------------------
STEP 9: ANDROID 17 MEMORY WATCHDOG, ADPF THERMALS & FGS LIFECYCLE
--------------------------------------------------------------------------------
9.1 MemoryWatchdog.kt (lmkd & Android 17 MemoryLimiter Protection):
    - Poll /proc/self/statm (VmRSS) and ActivityManager.getMemoryInfo() before
      every turn (primary live safeguard; do NOT depend on ComponentCallbacks2
      TRIM_MEMORY_RUNNING_CRITICAL, which is deprecated as of API 34 and kept
      only as a legacy hook on API 28-33).
    - On startup (API 30+), inspect ActivityManager.getHistoricalProcessExitReasons();
      if previous exit reason description contains "MemoryLimiter:AnonSwap"
      (Android 17 cgroup-v2 silent process kill, zero stack trace), drop
      default n_ctx (e.g., 2048 -> 1024 on 0.8B or 1024 -> 768 on 1.5B) and
      lock strict LRU-1 TTS.
    - Watermarks:
        * GREEN  (< 1,450 MB RSS AND availMem > 400 MB): Normal operation.
        * YELLOW (1,450 - 1,650 MB RSS OR availMem < 350 MB): Trim retained
          history to 1 turn pair, release secondary cached Piper voice, cap web
          snippets to 2.
        * RED    (> 1,680 MB RSS OR availMem < 200 MB): Abort turn cleanly, free
          Whisper / secondary caches immediately, reset LLM context.

9.2 ThermalGovernor.kt (ADPF Headroom + Charging Heat Protection):
    - Query PowerManager.getThermalHeadroom(10) (API 30+) at most once per 10-15
      seconds (frequent polling returns Float.NaN!), ALWAYS guard !headroom.isNaN(),
      and use getThermalHeadroomThresholds() on API 35+ (falling back to
      0.70 / 0.85 heuristics on API 30-34 and currentThermalStatus on API 29):
        * Also inspect PowerManager.isPowerSaveMode and charging state via
          registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) ->
          getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0 (fast-charging adds
          battery + PMIC heat).
    - Thermal Operating Tiers:
        * COOL   (headroom < LIGHT/0.70, not hot-charging): 4 P-core threads,
          max_tokens = 120, 30 fps waveform UI, 3 web snippets.
        * WARM   (headroom 0.70 - 0.85 or MODERATE or warm while charging):
          2-3 threads, max_tokens = 80, 24 fps UI, max 2 web snippets.
        * HOT    (headroom >= 0.85 / SEVERE or isPowerSaveMode): 1-2 threads,
          max_tokens = 60, skip non-essential web fetches, static OLED UI, brief
          inter-turn cool-down if sustained.

9.3 VoiceAssistantService.kt (Android 17 WIU Hardening + Auto-Sleep):
    - Start ForegroundService STRICTLY from visible user interaction so Android
      17 grants while-in-use (WIU) capability (otherwise microphone & audio focus
      fail silently with AUDIOFOCUS_REQUEST_FAILED).
    - Handle exact Android FGS API tiers via ServiceCompat.startForeground() or
      explicit SDK checks:
        * API 28-29 : startForeground(ID, notification)  [MICROPHONE type did
                      NOT exist prior to API 30!]
        * API 30-33 : ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
        * API 34+   : ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                      ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
    - AUTO-SLEEP RULE (Zero Pocket Heat): After 20 seconds of silence in IDLE
      (unless Hands-Free Screen-Off mode is explicitly locked by user), stop
      AudioRecord, release WakeLock, evict idle OkHttp connections, and call
      stopSelf().

--------------------------------------------------------------------------------
STEP 10: ZERO-API-KEY ONLINE GROUNDING & ANTI-HEAT NETWORKING
--------------------------------------------------------------------------------
10.1 Zero-Token Intent Router (< 2 ms in Kotlin, No LLM Tool-Call Loops):
    - Never make a 0.8B/1.5B LLM generate JSON tool calls and prefill twice.
    - Classify Whisper's transcript deterministically in Kotlin:
        * Weather intent ("weather", "rain", "clima", "temperatura", "lluvia")
          -> Resolve saved Home City coordinates via cached Open-Meteo Geocoding
          (https://geocoding-api.open-meteo.com) -> fetch Open-Meteo Forecast
          JSON (~1 KB, ~150 ms; free/keyless for non-commercial open-source use).
        * Factual / Bio / Quick Definition ("who is", "quién es", etc.)
          -> Wikipedia REST Summary API (/api/rest_v1/page/summary/{title}) in
          active language (~2 KB), ALWAYS sending a compliant descriptive
          User-Agent header (e.g., "VerbaEdge/1.0 (https://...; contact@...)").
        * Live Web / News / Current Events -> Self-hosted SearXNG / RustXNG
          JSON API (?q=...&format=json), with keyless HN Algolia / GitHub / RSS
          fallbacks for tech/dev queries.
        * Chat / Translation / Language Switch / Offline -> Skip network (0 ms).

10.2 Avoiding Public SearXNG 403/429 Failures & Latency Spikes:
    - Public SearXNG nodes routinely disable format=json (HTTP 403) or rate-
      limit automated traffic (HTTP 429) with upstream CAPTCHAs.
    - Production Grounding Architecture:
        1. Primary: User-configurable Self-Hosted SearXNG (formats: [html, json]
           + Valkey limiter) or RustXNG (Rust metasearch rewrite with native
           SearXNG-compatible JSON). If hosted on local LAN, request API 37
           ACCESS_LOCAL_NETWORK runtime permission and enforce HTTPS or explicit
           Kotlin-validated RFC1918 LAN rules.
        2. Fallback: Direct keyless micro-tools (Open-Meteo, Wikipedia REST,
           HN Algolia) so a 403/429 never hangs the voice turn.
        3. Never scrape full HTML pages (1-3 MB DOM parsing spikes CPU/RAM).

10.3 Anti-Heat Networking, Staggered Scheduling & Caching Rules:
    - ZERO BACKGROUND POLLING: Never hit weather/news/SearXNG outside an
      active user turn.
    - ZERO HIGH-ACCURACY GPS: Use saved city coordinates (0 GPS wakeups) or
      4-hour cached coarse location (ACCESS_COARSE_LOCATION). Never wake GNSS.
    - STAGGERED BURSTS (Prevent Modem + CPU Heat Stacking):
        1. Play cached micro-ack PCM -> execute OkHttp HTTP/2 JSON fetch FIRST
           with strict bounds: retryOnConnectionFailure(false), connectTimeout =
           900 ms, readTimeout = 1,200 ms, max body = 256 KB, zero-reflection
           kotlinx.serialization.
        2. Release radio toward RRC IDLE/INACTIVE immediately upon receipt, THEN
           begin llama.cpp CPU decoding.
        3. Close idle OkHttp sockets after 30 seconds; zero keepalive ping loops.
    - STRICT 250-TOKEN SNIPPET DIET: Strip URLs/HTML/timestamps; inject top 2-3
      snippets (<= 800-1,000 chars total) so prefill finishes in ~0.4-1.0s.
    - 15-MINUTE LruCache: Serve follow-up queries with 0 ms latency & 0 radio TX.

--------------------------------------------------------------------------------
STEP 11: ADAPTIVE JETPACK COMPOSE UI & FIRST-RUN ONBOARDING
--------------------------------------------------------------------------------
11.1 Thermal-Friendly Adaptive OLED UI:
    - Responsive WindowSizeClass layout (API 36/37 large-screen compliant, zero
      orientation locks).
    - Minimal OLED dark voice surface; throttle waveform animations to 24-30 fps
      (0 heavy GPU shaders) and freeze to static status in Thermal HOT tier.
    - Top Status Pill: Mode ("Offline Private" vs "Live Web: Active"), Active
      Language ("ES"), Thermal Tier, and live VmRSS indicator.
    - Diagnostics Drawer: VmRSS / VmHWM, System AvailMem, ThermalHeadroom,
      STT ms, Web ms (cache hit/miss), LLM TTFT & tok/s, Piper swap ms.

11.2 First-Run Onboarding:
    - Preset A ("Ultra-Fast, Zero-Heat & Online-Ready - Recommended for 4 GB"):
      Qwen3.5-0.8B Q4_K_M + Whisper Tiny q5_1 + EN/ES Piper + Live Web toggle.
    - Preset B ("Pure Offline Max Reasoning"):
      Qwen2.5-1.5B IQ4_XS + Whisper Tiny/Base q5_1 + EN/ES Piper.
    - Optional SearXNG/RustXNG endpoint + Home City picker + ADB/Local storage
      air-gapped model import + Apache-2.0/MIT license attribution viewer.

================================================================================
5. COMPREHENSIVE ISSUES, FAILURE MODES & ENGINEERING SOLUTIONS MATRIX
================================================================================

  #  | ISSUE / FAILURE MODE                   | EXACT ROOT CAUSE                       | VERIFIED ENGINEERING SOLUTION
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  1  | Sudden SIGILL crash on launch/infer    | ARMv8.0-A Cortex-A73/A53 lacks         | -DGGML_NATIVE=OFF, GGML_CPU_ARM_ARCH=armv8-a;
     |                                        | +dotprod / +i8mm vector ops            | zero forced +dotprod compiler flags.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  2  | Android 17 silent process kill         | MemoryLimiter (cgroup v2) kills apps   | Keep Peak RSS < 1,550 MB; inspect
     | (zero Crashlytics stack trace!)        | exceeding RAM tier (MemoryLimiter:     | ApplicationExitInfo at startup to auto-cap
     |                                        | AnonSwap)                              | n_ctx; Q8_0 KV cache; LRU-1 TTS.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  3  | Android 17 dlopen / SIGSEGV crash      | Unaligned 4 KB .so binaries fail on    | NDK r27b+ + FLEXIBLE_PAGE_SIZES +
     |                                        | 16 KB page-size kernels                | -Wl,-z,max-page-size=16384; audit APKs.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  4  | Duplicate ggml linker/runtime symbol   | Both llama.cpp and whisper.cpp embed   | Isolate libverba_llama.so + libverba_whisper.so
     | collision                              | GGML_API symbols                       | with -fvisibility=hidden + -Wl,--exclude-libs,ALL.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  5  | GPL contamination / Piper runtime fail | sherpa-onnx >= v2.0.0 removed GPL      | Zero espeak-ng-data/; use Apache-2.0 IPA
     | on sherpa-onnx >= v2.0.3               | espeak-ng (#4055) & ignores dataDir    | lexicons + PermissivePhonemizer -> codepoints.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  6  | DeltaNet cache crash / silent no-op on | Qwen3.5-0.8B uses hybrid DeltaNet;     | Never partial-slice Qwen3.5; do full seq_rm
     | Qwen3.5-0.8B context eviction          | recurrent seq_rm rejects middle cuts   | reset + fast re-prefill of System + 2 turns.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  7  | Android FGS crash on API 29 or silent  | FOREGROUND_SERVICE_TYPE_MICROPHONE     | Branch API 28-29 (plain startForeground) vs
     | WIU audio failure on Android 17        | added in API 30; API 37 requires WIU   | API 30-33 vs API 34+ with tap-launched FGS.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  8  | LAN SearXNG/RustXNG blocked by policy  | Global usesCleartextTraffic="false"    | network_security_config.xml + user CAs / TLS
     | or API 37 socket EPERM                 | + missing API 37 ACCESS_LOCAL_NETWORK  | OR Kotlin WAN-HTTPS check + runtime permission.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
  9  | Multi-turn CPU thermal throttling      | Sustained 4-core inference + charging  | ThermalGovernor (getThermalHeadroom + NaN
     | & chassis overheating                  | heat stacking                          | guard + ACTION_BATTERY_CHANGED); cap threads.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
 10  | Cellular modem heating in background   | Polling & keepalives pin 4G/5G modem   | 0 background polling; 100% on-demand bursts;
     | (RRC Tail Energy Drain)                | in high-power RRC CONNECTED tail       | stagger Net -> CPU; 30s idle drop; 15m cache.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
 11  | GPS + Modem heat spike on weather      | GNSS fix wakes GPS hardware alongside  | Saved Home City (Open-Meteo Geocoding cached)
     |                                        | cellular radio TX                      | or 4h cached ACCESS_COARSE_LOCATION only.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
 12  | SearXNG 403/429 & Wiki blocks          | Public JSON disabled / missing header  | Self-hosted SearXNG/RustXNG + Open-Meteo/HN
     |                                        | on Wikimedia REST API                  | fallbacks; 1.2s timeout; descriptive User-Agent.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
 13  | Native heap leak & JNI UTF-8 crashes   | Recreating OfflineTts; NewStringUTF    | Singleton PiperVoiceManager; release() before
     | (Spanish accents á, ñ, ¿, emojis)      | rejects non-Modified UTF-8 bytes       | swap; pass UTF-8 jbyteArray + Release* calls.
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
 14  | Short-word wrong lang ("Hola" / "OK")  | whisper_full("auto") scans all 99      | Run whisper_lang_auto_detect() first, argmax
     |                                        | languages without pool restriction     | over enabled pool, pass fixed lang to full().
 ----|----------------------------------------|----------------------------------------|--------------------------------------------
 15  | Speaker echo / pop click on barge-in   | TTS triggers VAD; abrupt buffer drop   | Hardware AEC + 128 ms RMS gate + 10 ms linear
     |                                        | causes speaker click                   | fade-out ramp before AudioTrack.pause/flush().

================================================================================
6. VERIFICATION, PROFILING & STRESS-TESTING PROTOCOL
================================================================================

Execute every gate below on physical target hardware BEFORE release:

1. License, ABI, 16 KB Alignment & SIGILL Verification:
   - Run dependency & binary audit confirming ZERO GPL/LGPL/non-permissive
     libraries (no espeak-ng, no libpiper_phonemize, no espeak-ng-data/).
   - Confirm APK contains ONLY lib/arm64-v8a/*.so and passes 16 KB alignment
     (check_elf_alignment.sh / llvm-objdump -p showing 2**14).
   - Run 25 consecutive STT + LLM + TTS turns across Profile A and Profile B;
     verify zero Fatal signal 4 (SIGILL) and zero duplicate-symbol errors.

2. Memory, DeltaNet Overflow & Android 17 MemoryLimiter Stress Test (< 1,800 MB):
   - Run a 30-minute continuous bilingual voice session (60+ turns forcing
     repeated context overflows on Qwen3.5-0.8B and sliding eviction on
     Qwen2.5-1.5B plus 20+ en <-> es Piper swaps).
   - Monitor via ADB:
       adb shell am memory-limiter status
       adb shell dumpsys meminfo com.verbaedge.assistant
       adb shell "cat /proc/\$(pidof com.verbaedge.assistant)/status | grep -E 'VmRSS|VmHWM'"
   - PASS CRITERIA:
       * VmHWM strictly < 1,750 MB; Total PSS < 1,650 MB (Profile B) or
         < 1,350 MB (Profile A).
       * Zero lmkd kills, zero MemoryLimiter:AnonSwap ApplicationExitInfo.
       * Zero monotonic RSS creep across 20 sequential en <-> es Piper swaps.
       * Zero garbled output or assertions across 5 consecutive DeltaNet resets.

3. Zero-Background-Heat & Network Discipline Audit:
   - Leave app idle/closed for 15 minutes on cellular data; verify via Android
     Studio Network Profiler and adb shell dumpsys netstats detail that
     VerbaEdge generates 0 bytes background traffic, 0 GPS wakeups (dumpsys
     location), and 0 lingering wake locks (dumpsys power).
   - Run 15 consecutive Online-Grounded turns on mobile data while plugged into
     a USB charger; verify ThermalGovernor steps threads/tokens smoothly and
     never hits OS forced severe thermal throttling or UI jank.

4. Multilingual, Audio Smoothness & Failover Matrix:
   - Test 1 (Implicit Spanish Offline): Airplane Mode + Spanish speech ->
     pool-restricted Whisper detection -> native Spanish Piper TTS reply with
     zero GPL phonemizer errors and clean accents.
   - Test 2 (Explicit Switch): English command ("Speak in Spanish from now on")
     -> [lang:es] in tokens 1-4 -> async Spanish pre-warm -> seamless reply.
   - Test 3 (Live Weather + Web Grounding): Ask weather + breaking news on
     cellular data -> cached micro-ack plays, Open-Meteo/SearXNG injects
     <= 250 tokens, spoken answer begins streaming in < 3.0s.
   - Test 4 (403/429 & Weak-Signal Failover): Simulate HTTP 429 / LAN timeout ->
     fails fast in <= 1.2s and answers cleanly via fallback/offline mode.
   - Test 5 (Click-Free Barge-In & AEC): Speak mid-TTS at 70% speaker volume ->
     zero self-trigger, barge-in fades + halts AudioTrack, OkHttp, TTS callback,
     and llama abort_callback in < 150 ms with zero speaker pop.

================================================================================
7. RECOMMENDED BUILD SEQUENCE (MILESTONE ORDER)
================================================================================

  Milestone 1: NDK r27b+/r28+ & CMake build (16 KB aligned, baseline armv8-a,
               --exclude-libs,ALL) of libverba_llama.so (>= v1.0.0) and
               libverba_whisper.so (>= v1.9.6); verify JNI smoke test, Q8_0 KV,
               jbyteArray UTF-8 transfer, and zero SIGILL.
  Milestone 2: Integrate Apache-2.0 sherpa-onnx AAR (>= v2.0.3) + Silero VAD +
               AudioRecord (VOICE_COMMUNICATION + hardware AEC/NS); verify
               pool-restricted whisper_lang_auto_detect() and < 150 ms barge-in.
  Milestone 3: Build TextNormalizer + Apache-2.0 IPA lexicons +
               PermissivePhonemizer feeding GenerationConfig.phonemeCodepoints,
               singleton PiperVoiceManager (async pre-warm + LRU-1 swapper),
               SentenceChunker, and dynamic-rate click-free AudioTrack playback.
  Milestone 4: Implement LanguageStateMachine, GBNF tag guard, architecture-aware
               ContextWindowManager (full reset + fast re-prefill for Qwen3.5
               DeltaNet; partial eviction for Qwen2.5), MemoryWatchdog, and ADPF
               ThermalGovernor (NaN-safe headroom + charging sensor).
  Milestone 5: Add Zero-Token IntentRouter, Open-Meteo Geocoding + Forecast,
               Wikipedia REST (with User-Agent), SearXNG/RustXNG + API 37
               ACCESS_LOCAL_NETWORK + network_security_config, 15m LruCache.
  Milestone 6: Implement API-tiered WIU VoiceAssistantService (20s auto-sleep),
               adaptive WindowSizeClass OLED Compose UI, Apache-2.0/MIT audit,
               and pass 30-min memory, zero-heat, and barge-in stress gates.

================================================================================
END OF IMPLEMENTATION PLAN - VERBAEDGE
================================================================================
