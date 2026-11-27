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

package com.verbaedge.assistant.feature.models.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.verbaedge.assistant.core.data.repository.UserPreferencesRepository
import com.verbaedge.assistant.core.data.voice.ModelProvisionProgress
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import com.verbaedge.assistant.core.model.VoicePackSpec
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

data class ModelsScreenUiState(
    val preferences: VerbaUserPreferences = VerbaUserPreferences(),
    val status: ProvisionedModelsStatus = ProvisionedModelsStatus(),
    val voicePacks: List<VoicePackSpec> = emptyList(),
    val progress: ModelProvisionProgress = ModelProvisionProgress(),
)

@HiltViewModel
class ModelsViewModel @Inject constructor(
    private val gateway: VoiceAssistantGateway,
    preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

    val uiState: StateFlow<ModelsScreenUiState> = combine(
        preferencesRepository.userData,
        gateway.modelsStatus,
        gateway.voicePacks,
        gateway.provisionProgress,
    ) { prefs, status, packs, prog ->
        ModelsScreenUiState(
            preferences = prefs,
            status = status,
            voicePacks = packs,
            progress = prog,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = ModelsScreenUiState(),
    )

    fun selectProfile(profile: ModelProfile) = gateway.selectModelProfile(profile)

    fun downloadPreset(profile: ModelProfile) =
        gateway.downloadRecommendedPack(profile, uiState.value.preferences.enabledLanguages)

    fun downloadVoicePack(locale: String) = gateway.downloadVoicePack(locale)

    fun cancelDownload() = gateway.cancelModelDownload()

    fun importArtifact(uriString: String, targetRelativePath: String) =
        gateway.importModelFile(uriString, targetRelativePath)

    fun refresh() = gateway.refreshDiagnosticsAndModels()
}
