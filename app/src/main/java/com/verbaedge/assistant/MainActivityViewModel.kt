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

package com.verbaedge.assistant

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.verbaedge.assistant.core.data.repository.ConversationRepository
import com.verbaedge.assistant.core.data.repository.UserPreferencesRepository
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.core.model.ConversationSession
import com.verbaedge.assistant.core.model.DarkThemeConfig
import com.verbaedge.assistant.core.model.DiagnosticsSnapshot
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.core.model.ThemeBrand
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface MainActivityUiState {
    data object Loading : MainActivityUiState
    data class Success(val preferences: VerbaUserPreferences) : MainActivityUiState {
        val isAuroraBrand: Boolean get() = preferences.themeBrand == ThemeBrand.AURORA
        val useDynamicColor: Boolean get() = preferences.useDynamicColor
        fun shouldUseDarkTheme(isSystemDarkTheme: Boolean): Boolean = when (preferences.darkThemeConfig) {
            DarkThemeConfig.FOLLOW_SYSTEM -> isSystemDarkTheme
            DarkThemeConfig.LIGHT -> false
            DarkThemeConfig.DARK -> true
        }
    }
}

@HiltViewModel
class MainActivityViewModel @Inject constructor(
    private val preferencesRepository: UserPreferencesRepository,
    conversationRepository: ConversationRepository,
    private val gateway: VoiceAssistantGateway,
) : ViewModel() {

    val diagnostics: StateFlow<DiagnosticsSnapshot> = gateway.diagnostics
    val modelsStatus: StateFlow<ProvisionedModelsStatus> = gateway.modelsStatus

    val recentSessions: StateFlow<List<ConversationSession>> = conversationRepository
        .observeSessions()
        .map { it.take(4) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = emptyList(),
        )

    val uiState: StateFlow<MainActivityUiState> = preferencesRepository.userData
        .map { MainActivityUiState.Success(it) }
        .stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = MainActivityUiState.Loading,
        )

    fun completeOnboarding(profile: ModelProfile, liveWeb: Boolean, startDownload: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setActiveProfile(profile)
            preferencesRepository.setLiveWebGroundingEnabled(liveWeb)
            preferencesRepository.setOnboardingCompleted(true)
            if (startDownload) {
                gateway.downloadRecommendedPack(profile, setOf("en", "es"))
            }
        }
    }

    fun startNewSession() {
        gateway.startNewSession()
    }

    fun toggleAppearanceTheme(currentlyDark: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setDarkThemeConfig(
                if (currentlyDark) DarkThemeConfig.LIGHT else DarkThemeConfig.DARK,
            )
        }
    }

    fun openSession(sessionId: String) {
        gateway.openSession(sessionId)
    }
}
