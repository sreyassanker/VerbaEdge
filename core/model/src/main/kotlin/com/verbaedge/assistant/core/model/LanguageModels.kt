/*
 * Copyright 2026 VerbaEdge Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.verbaedge.assistant.core.model

data class LanguageOption(
    val code: String,
    val displayName: String,
    val nativeName: String,
    val piperLocale: String,
    val shortBadge: String,
    val microAckText: String,
)

object SupportedLanguages {
    val all: List<LanguageOption> = listOf(
        LanguageOption("en", "English", "English", "en_US", "EN", "Checking that now."),
        LanguageOption("es", "Spanish", "Español", "es_ES", "ES", "Un momento."),
        LanguageOption("fr", "French", "Français", "fr_FR", "FR", "Un instant."),
        LanguageOption("de", "German", "Deutsch", "de_DE", "DE", "Einen Moment."),
        LanguageOption("pt", "Portuguese", "Português", "pt_BR", "PT", "Um momento."),
        LanguageOption("it", "Italian", "Italiano", "it_IT", "IT", "Un momento."),
        LanguageOption("hi", "Hindi", "हिन्दी", "hi_IN", "HI", "एक पल।"),
        LanguageOption("ja", "Japanese", "日本語", "ja_JP", "JA", "少々お待ちください。"),
        LanguageOption("zh", "Chinese", "中文", "zh_CN", "ZH", "请稍等。"),
    )

    fun byCode(code: String): LanguageOption =
        all.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: all.first()
}

data class VoicePackSpec(
    val locale: String,
    val languageCode: String,
    val voiceName: String,
    val modelFileName: String,
    val sampleRateHz: Int,
    val estimatedSizeMb: Int,
    val license: String = "MIT",
    val lexiconLicense: String = "Apache-2.0",
    val isInstalled: Boolean = false,
)

data class ProvisionedModelsStatus(
    val hasVad: Boolean = false,
    val hasWhisperTiny: Boolean = false,
    val hasWhisperBase: Boolean = false,
    val hasQwen08b: Boolean = false,
    val hasQwen15b: Boolean = false,
    val installedVoiceLocales: Set<String> = emptySet(),
    val totalDiskMb: Long = 0L,
) {
    fun isReadyForProfile(profile: ModelProfile): Boolean {
        val hasLlm = when (profile) {
            ModelProfile.PROFILE_A_QWEN35_0_8B -> hasQwen08b
            ModelProfile.PROFILE_B_QWEN25_1_5B,
            ModelProfile.PROFILE_C_WHISPER_BASE_SWAP,
            -> hasQwen15b
        }
        val hasStt = when (profile) {
            ModelProfile.PROFILE_C_WHISPER_BASE_SWAP -> hasWhisperBase
            else -> hasWhisperTiny
        }
        return hasVad && hasStt && hasLlm && installedVoiceLocales.isNotEmpty()
    }
}

data class LicenseAttribution(
    val component: String,
    val version: String,
    val license: String,
    val purpose: String,
)

object VerbaLicenseBom {
    val entries: List<LicenseAttribution> = listOf(
        LicenseAttribution("VerbaEdge Kotlin & JNI Glue", "1.0.0", "Apache-2.0", "Voice orchestrator, adaptive Compose UI, audio & web grounding"),
        LicenseAttribution("llama.cpp", "v1.1.0", "MIT", "On-device Qwen3.5 / Qwen2.5 GGUF CPU NEON LLM inference"),
        LicenseAttribution("whisper.cpp", "v1.9.6", "MIT", "Multilingual 99-language STT & pool-filtered language ID"),
        LicenseAttribution("sherpa-onnx (espeak-free)", "v2.0.3", "Apache-2.0", "Unified ONNX Runtime host for Silero VAD & Piper OfflineTts"),
        LicenseAttribution("Silero VAD", "v5 (ONNX)", "MIT", "Language-agnostic acoustic speech boundary & barge-in detection"),
        LicenseAttribution("Qwen3.5-0.8B / Qwen2.5-1.5B", "GGUF Q4_K_M / IQ4_XS", "Apache-2.0", "Multilingual conversational reasoning weights"),
        LicenseAttribution("Whisper Tiny / Base Multilingual", "ggml q5_1", "MIT", "Quantized multilingual speech recognition weights"),
        LicenseAttribution("Piper VITS Voice Weights", "16/22.05 kHz", "MIT", "Offline neural TTS voices driven via phonemeCodepoints"),
        LicenseAttribution("PermissivePhonemizer & IPA Lexicons", "1.0", "Apache-2.0 / MIT / BSD", "Zero-GPL text normalization and rule/lexicon IPA G2P"),
        LicenseAttribution("OkHttp & kotlinx.serialization", "4.12.0 / 1.8.0", "Apache-2.0", "Staggered keyless HTTP/2 JSON grounding client"),
        LicenseAttribution("AndroidX Jetpack, Room, Hilt & Compose", "BOM 2025.09.01", "Apache-2.0", "Adaptive Material 3 UI, Navigation 3, DataStore & SQLite"),
    )
}
