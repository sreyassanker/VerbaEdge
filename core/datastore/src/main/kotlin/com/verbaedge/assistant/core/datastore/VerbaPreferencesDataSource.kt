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

package com.verbaedge.assistant.core.datastore

import androidx.datastore.core.DataStore
import com.verbaedge.assistant.core.model.DarkThemeConfig
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ThemeBrand
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

class VerbaPreferencesDataSource @Inject constructor(
    private val userPreferences: DataStore<VerbaPreferencesProto>,
) {
    val userData: Flow<VerbaUserPreferences> = userPreferences.data.map { proto ->
        VerbaUserPreferences(
            activeProfile = when (proto.activeProfile) {
                ModelProfileProto.MODEL_PROFILE_B_QWEN25_1_5B -> ModelProfile.PROFILE_B_QWEN25_1_5B
                ModelProfileProto.MODEL_PROFILE_C_WHISPER_BASE_SWAP -> ModelProfile.PROFILE_C_WHISPER_BASE_SWAP
                else -> ModelProfile.PROFILE_A_QWEN35_0_8B
            },
            enabledLanguages = proto.enabledLanguagesList
                .takeIf { it.isNotEmpty() }
                ?.toSet()
                ?: setOf("en", "es"),
            sessionLanguage = proto.sessionLanguage.ifBlank { "en" },
            liveWebGroundingEnabled = proto.liveWebGroundingEnabled,
            searxngBaseUrl = proto.searxngBaseUrl,
            allowLanHttp = proto.allowLanHttp,
            homeCityName = proto.homeCityName.ifBlank { "Madrid" },
            homeCityLat = if (proto.homeCityName.isBlank()) 40.4168 else proto.homeCityLat,
            homeCityLon = if (proto.homeCityName.isBlank()) -3.7038 else proto.homeCityLon,
            useCoarseLocation = proto.useCoarseLocation,
            useWhisperBaseSwap = proto.useWhisperBaseSwap,
            handsFreeScreenOff = proto.handsFreeScreenOff,
            themeBrand = when (proto.themeBrand) {
                ThemeBrandProto.THEME_BRAND_AURORA -> ThemeBrand.AURORA
                else -> ThemeBrand.OBSIDIAN
            },
            darkThemeConfig = when (proto.darkThemeConfig) {
                DarkThemeConfigProto.DARK_THEME_CONFIG_DARK -> DarkThemeConfig.DARK
                DarkThemeConfigProto.DARK_THEME_CONFIG_FOLLOW_SYSTEM -> DarkThemeConfig.FOLLOW_SYSTEM
                else -> DarkThemeConfig.LIGHT
            },
            useDynamicColor = proto.useDynamicColor,
            onboardingCompleted = proto.onboardingCompleted,
        )
    }

    suspend fun setActiveProfile(profile: ModelProfile) {
        userPreferences.updateData {
            it.toBuilder().setActiveProfile(
                when (profile) {
                    ModelProfile.PROFILE_A_QWEN35_0_8B -> ModelProfileProto.MODEL_PROFILE_A_QWEN35_0_8B
                    ModelProfile.PROFILE_B_QWEN25_1_5B -> ModelProfileProto.MODEL_PROFILE_B_QWEN25_1_5B
                    ModelProfile.PROFILE_C_WHISPER_BASE_SWAP -> ModelProfileProto.MODEL_PROFILE_C_WHISPER_BASE_SWAP
                },
            ).build()
        }
    }

    suspend fun setEnabledLanguages(languages: Set<String>) {
        val safeLanguages = if (languages.isEmpty()) setOf("en") else languages
        userPreferences.updateData {
            it.toBuilder()
                .clearEnabledLanguages()
                .addAllEnabledLanguages(safeLanguages)
                .build()
        }
    }

    suspend fun setSessionLanguage(languageCode: String) {
        userPreferences.updateData {
            it.toBuilder().setSessionLanguage(languageCode).build()
        }
    }

    suspend fun setLiveWebGroundingEnabled(enabled: Boolean) {
        userPreferences.updateData {
            it.toBuilder().setLiveWebGroundingEnabled(enabled).build()
        }
    }

    suspend fun setSearxngEndpoint(url: String, allowLanHttp: Boolean) {
        userPreferences.updateData {
            it.toBuilder()
                .setSearxngBaseUrl(url.trim())
                .setAllowLanHttp(allowLanHttp)
                .build()
        }
    }

    suspend fun setHomeCity(name: String, lat: Double, lon: Double) {
        userPreferences.updateData {
            it.toBuilder()
                .setHomeCityName(name.trim())
                .setHomeCityLat(lat)
                .setHomeCityLon(lon)
                .build()
        }
    }

    suspend fun setUseCoarseLocation(enabled: Boolean) {
        userPreferences.updateData {
            it.toBuilder().setUseCoarseLocation(enabled).build()
        }
    }

    suspend fun setUseWhisperBaseSwap(enabled: Boolean) {
        userPreferences.updateData {
            it.toBuilder().setUseWhisperBaseSwap(enabled).build()
        }
    }

    suspend fun setHandsFreeScreenOff(enabled: Boolean) {
        userPreferences.updateData {
            it.toBuilder().setHandsFreeScreenOff(enabled).build()
        }
    }

    suspend fun setThemeBrand(brand: ThemeBrand) {
        userPreferences.updateData {
            it.toBuilder().setThemeBrand(
                when (brand) {
                    ThemeBrand.OBSIDIAN -> ThemeBrandProto.THEME_BRAND_OBSIDIAN
                    ThemeBrand.AURORA -> ThemeBrandProto.THEME_BRAND_AURORA
                },
            ).build()
        }
    }

    suspend fun setDarkThemeConfig(config: DarkThemeConfig) {
        userPreferences.updateData {
            it.toBuilder().setDarkThemeConfig(
                when (config) {
                    DarkThemeConfig.DARK -> DarkThemeConfigProto.DARK_THEME_CONFIG_DARK
                    DarkThemeConfig.FOLLOW_SYSTEM -> DarkThemeConfigProto.DARK_THEME_CONFIG_FOLLOW_SYSTEM
                    DarkThemeConfig.LIGHT -> DarkThemeConfigProto.DARK_THEME_CONFIG_LIGHT
                },
            ).build()
        }
    }

    suspend fun setDynamicColorPreference(useDynamicColor: Boolean) {
        userPreferences.updateData {
            it.toBuilder().setUseDynamicColor(useDynamicColor).build()
        }
    }

    suspend fun setOnboardingCompleted(completed: Boolean) {
        userPreferences.updateData {
            it.toBuilder().setOnboardingCompleted(completed).build()
        }
    }
}
