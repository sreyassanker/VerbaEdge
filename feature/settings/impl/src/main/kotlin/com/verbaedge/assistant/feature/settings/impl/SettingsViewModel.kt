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

package com.verbaedge.assistant.feature.settings.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.verbaedge.assistant.core.data.repository.UserPreferencesRepository
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.core.model.DarkThemeConfig
import com.verbaedge.assistant.core.model.ThemeBrand
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SettingsUiState {
    data object Loading : SettingsUiState
    data class Success(val preferences: VerbaUserPreferences) : SettingsUiState
}

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    private val gateway: VoiceAssistantGateway,
) : ViewModel() {

    val uiState: StateFlow<SettingsUiState> = preferencesRepository.userData
        .map { SettingsUiState.Success(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = SettingsUiState.Loading,
        )

    fun setLiveWebGrounding(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setLiveWebGroundingEnabled(enabled) }
    }

    fun saveSearxngEndpoint(url: String, allowLanHttp: Boolean) {
        viewModelScope.launch { preferencesRepository.setSearxngEndpoint(url, allowLanHttp) }
    }

    fun resolveHomeCity(cityName: String) {
        gateway.resolveCityCoordinates(cityName)
    }

    fun setUseCoarseLocation(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setUseCoarseLocation(enabled) }
    }

    fun toggleEnabledLanguage(code: String) {
        val current = (uiState.value as? SettingsUiState.Success)?.preferences?.enabledLanguages ?: return
        val next = if (code in current) {
            if (current.size > 1) current - code else current
        } else {
            current + code
        }
        viewModelScope.launch { preferencesRepository.setEnabledLanguages(next) }
    }

    fun setHandsFreeScreenOff(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setHandsFreeScreenOff(enabled) }
    }

    fun setThemeBrand(brand: ThemeBrand) {
        viewModelScope.launch { preferencesRepository.setThemeBrand(brand) }
    }

    fun setDarkThemeConfig(config: DarkThemeConfig) {
        viewModelScope.launch { preferencesRepository.setDarkThemeConfig(config) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setDynamicColorPreference(enabled) }
    }
}
