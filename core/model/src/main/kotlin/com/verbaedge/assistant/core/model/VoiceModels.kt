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

enum class DarkThemeConfig {
    FOLLOW_SYSTEM,
    LIGHT,
    DARK,
}

enum class ThemeBrand {
    OBSIDIAN,
    AURORA,
}

enum class VoiceLoopState {
    IDLE,
    LISTENING,
    TRANSCRIBING,
    GROUNDING,
    THINKING,
    SPEAKING,
    BARGE_IN,
    AUTO_SLEEPING,
    ERROR,
}

enum class WritingToolType(val title: String, val badge: String, val description: String) {
    PROOFREAD("Proofread", "✨", "Correct grammar & spelling"),
    PROFESSIONAL("Professional", "💼", "Polish to workplace tone"),
    CASUAL("Casual", "💬", "Natural & conversational"),
    CONCISE("Concise", "✂️", "Crisp & direct"),
    SPANISH("Spanish", "🇪🇸", "Native Spanish phrasing"),
}

enum class AssistantVoiceMode(val title: String, val badge: String) {
    COMPANION("Voice Companion", "Live"),
    SMART_DICTATE("Smart Dictate", "Rambler"),
}

enum class ThermalTier {
    COOL,
    WARM,
    HOT,
}

enum class MemoryWatermark {
    GREEN,
    YELLOW,
    RED,
}

enum class ModelProfile(
    val id: String,
    val title: String,
    val subtitle: String,
    val llmDisplayName: String,
    val llmFileName: String,
    val sttDisplayName: String,
    val sttFileName: String,
    val defaultContextTokens: Int,
    val estimatedPeakRamMb: Int,
    val diskSizeMb: Int,
    val usesDeltaNet: Boolean,
    val badgeText: String,
) {
    PROFILE_A_QWEN35_0_8B(
        id = "profile_a",
        title = "Preset A: Ultra-Fast & Zero-Heat",
        subtitle = "Qwen3.5-0.8B Q4_K_M + Whisper Tiny q5_1 · Optimal for 4 GB RAM",
        llmDisplayName = "Qwen3.5-0.8B (Q4_K_M)",
        llmFileName = "qwen3.5-0.8b-q4_k_m.gguf",
        sttDisplayName = "Whisper Tiny (q5_1)",
        sttFileName = "ggml-tiny-q5_1.bin",
        defaultContextTokens = 2048,
        estimatedPeakRamMb = 1215,
        diskSizeMb = 565,
        usesDeltaNet = true,
        badgeText = "Recommended",
    ),
    PROFILE_B_QWEN25_1_5B(
        id = "profile_b",
        title = "Preset B: Pure Offline Max Reasoning",
        subtitle = "Qwen2.5-1.5B IQ4_XS + Whisper Tiny q5_1 · Partial KV sliding window",
        llmDisplayName = "Qwen2.5-1.5B-Instruct (IQ4_XS)",
        llmFileName = "qwen2.5-1.5b-instruct-iq4_xs.gguf",
        sttDisplayName = "Whisper Tiny (q5_1)",
        sttFileName = "ggml-tiny-q5_1.bin",
        defaultContextTokens = 1024,
        estimatedPeakRamMb = 1515,
        diskSizeMb = 928,
        usesDeltaNet = false,
        badgeText = "Offline Pro",
    ),
    PROFILE_C_WHISPER_BASE_SWAP(
        id = "profile_c",
        title = "Preset C: High-Accuracy Multilingual STT",
        subtitle = "Phase-swap Whisper Base q5_1 + Qwen2.5-1.5B · Noisy & non-EN boost",
        llmDisplayName = "Qwen2.5-1.5B-Instruct (IQ4_XS)",
        llmFileName = "qwen2.5-1.5b-instruct-iq4_xs.gguf",
        sttDisplayName = "Whisper Base (q5_1 Swap)",
        sttFileName = "ggml-base-q5_1.bin",
        defaultContextTokens = 1024,
        estimatedPeakRamMb = 1475,
        diskSizeMb = 956,
        usesDeltaNet = false,
        badgeText = "High Accuracy",
    ),
}
