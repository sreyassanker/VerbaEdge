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

data class DiagnosticsSnapshot(
    val vmRssMb: Long = 0L,
    val vmHwmMb: Long = 0L,
    val availMemMb: Long = 0L,
    val memoryWatermark: MemoryWatermark = MemoryWatermark.GREEN,
    val thermalHeadroom: Float = 0f,
    val thermalTier: ThermalTier = ThermalTier.COOL,
    val isCharging: Boolean = false,
    val isPowerSaveMode: Boolean = false,
    val activeModelProfile: ModelProfile = ModelProfile.PROFILE_A_QWEN35_0_8B,
    val activeLlmName: String = ModelProfile.PROFILE_A_QWEN35_0_8B.llmDisplayName,
    val activeSttName: String = ModelProfile.PROFILE_A_QWEN35_0_8B.sttDisplayName,
    val activeVoiceLocale: String = "en_US",
    val activeContextTokens: Int = 0,
    val maxContextTokens: Int = 2048,
    val deltaNetResets: Int = 0,
    val lastSttMs: Long = 0L,
    val lastWebMs: Long = 0L,
    val webCacheHit: Boolean = false,
    val lastLlmTtftMs: Long = 0L,
    val lastTokensPerSec: Float = 0f,
    val lastPiperSwapMs: Long = 0L,
    val previousExitWasMemoryLimiter: Boolean = false,
)

data class VerbaUserPreferences(
    val activeProfile: ModelProfile = ModelProfile.PROFILE_A_QWEN35_0_8B,
    val enabledLanguages: Set<String> = setOf("en"),
    val sessionLanguage: String = "en",
    val liveWebGroundingEnabled: Boolean = false,
    val searxngBaseUrl: String = "",
    val allowLanHttp: Boolean = false,
    val homeCityName: String = "Madrid",
    val homeCityLat: Double = 40.4168,
    val homeCityLon: Double = -3.7038,
    val useCoarseLocation: Boolean = false,
    val useWhisperBaseSwap: Boolean = false,
    val handsFreeScreenOff: Boolean = false,
    val themeBrand: ThemeBrand = ThemeBrand.OBSIDIAN,
    val darkThemeConfig: DarkThemeConfig = DarkThemeConfig.LIGHT,
    val useDynamicColor: Boolean = false,
    val onboardingCompleted: Boolean = true,
)
