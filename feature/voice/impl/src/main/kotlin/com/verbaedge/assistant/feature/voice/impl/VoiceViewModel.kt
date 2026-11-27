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

package com.verbaedge.assistant.feature.voice.impl

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.verbaedge.assistant.core.data.repository.ConversationRepository
import com.verbaedge.assistant.core.data.repository.UserPreferencesRepository
import com.verbaedge.assistant.core.data.util.NetworkMonitor
import com.verbaedge.assistant.core.data.voice.ModelProvisionProgress
import com.verbaedge.assistant.core.data.voice.StreamingAssistantState
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.core.model.AssistantVoiceMode
import com.verbaedge.assistant.core.model.DiagnosticsSnapshot
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import com.verbaedge.assistant.core.model.VoiceLoopState
import com.verbaedge.assistant.core.model.VoiceTurn
import com.verbaedge.assistant.core.model.WritingToolType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

data class VoiceScreenUiState(
    val voiceState: VoiceLoopState = VoiceLoopState.IDLE,
    val voiceMode: AssistantVoiceMode = AssistantVoiceMode.COMPANION,
    val isTransforming: Boolean = false,
    val streaming: StreamingAssistantState = StreamingAssistantState(),
    val diagnostics: DiagnosticsSnapshot = DiagnosticsSnapshot(),
    val modelsStatus: ProvisionedModelsStatus = ProvisionedModelsStatus(),
    val provisionProgress: ModelProvisionProgress = ModelProvisionProgress(),
    val preferences: VerbaUserPreferences = VerbaUserPreferences(),
    val isOnline: Boolean = false,
    val turns: List<VoiceTurn> = emptyList(),
    val lastError: String? = null,
)

@HiltViewModel
class VoiceViewModel @Inject constructor(
    private val gateway: VoiceAssistantGateway,
    private val preferencesRepository: UserPreferencesRepository,
    private val conversationRepository: ConversationRepository,
    networkMonitor: NetworkMonitor,
) : ViewModel() {

    val micAmplitude: StateFlow<Float> = gateway.micAmplitude

    private val _isTransforming = MutableStateFlow(false)

    private val activeTurns = gateway.activeSessionId.flatMapLatest { sessionId ->
        conversationRepository.observeTurns(sessionId)
    }

    private val runtimeTuple = combine(
        combine(gateway.voiceState, gateway.voiceMode, _isTransforming) { state, mode, transforming ->
            Triple(state, mode, transforming)
        },
        gateway.streamingState,
        gateway.diagnostics,
        gateway.modelsStatus,
    ) { (state, mode, transforming), stream, diag, models ->
        RuntimeTuple(state, mode, transforming, stream, diag, models)
    }

    private val metaTuple = combine(
        preferencesRepository.userData,
        networkMonitor.isOnline,
        activeTurns,
        gateway.lastError,
        gateway.provisionProgress,
    ) { prefs, online, turns, err, prog ->
        MetaTuple(prefs, online, turns, err, prog)
    }

    val uiState: StateFlow<VoiceScreenUiState> = combine(
        runtimeTuple,
        metaTuple,
    ) { runtime, meta ->
        VoiceScreenUiState(
            voiceState = runtime.state,
            voiceMode = runtime.mode,
            isTransforming = runtime.transforming,
            streaming = runtime.stream,
            diagnostics = runtime.diag,
            modelsStatus = runtime.models,
            provisionProgress = meta.progress,
            preferences = meta.prefs,
            isOnline = meta.online,
            turns = meta.turns,
            lastError = meta.err,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = VoiceScreenUiState(),
    )

    fun openSession(sessionId: String?) {
        if (!sessionId.isNullOrBlank()) {
            gateway.openSession(sessionId)
        }
    }

    fun setVoiceMode(mode: AssistantVoiceMode) {
        gateway.setVoiceMode(mode)
    }

    fun applyWritingTool(text: String, tool: WritingToolType, onResult: (String) -> Unit) {
        if (text.isBlank()) return
        viewModelScope.launch {
            _isTransforming.value = true
            try {
                val rewritten = gateway.rewriteTextWithTool(text, tool)
                if (rewritten.isNotBlank()) {
                    onResult(rewritten)
                }
            } catch (_: Exception) {
            } finally {
                _isTransforming.value = false
            }
        }
    }

    /**
     * Handles orb / inline interruption. Returns `true` when the voice session stopped completely
     * so the foreground service can also be torn down cleanly.
     */
    fun onOrbStopOrBargeIn(): Boolean {
        return when (uiState.value.voiceState) {
            VoiceLoopState.SPEAKING,
            VoiceLoopState.THINKING,
            VoiceLoopState.GROUNDING,
            VoiceLoopState.TRANSCRIBING,
            -> {
                gateway.triggerBargeIn()
                false
            }
            VoiceLoopState.LISTENING,
            VoiceLoopState.BARGE_IN,
            VoiceLoopState.AUTO_SLEEPING,
            -> {
                gateway.stopVoiceLoop()
                true
            }
            VoiceLoopState.IDLE,
            VoiceLoopState.ERROR,
            -> false
        }
    }

    fun stopVoiceCompletely() {
        gateway.stopVoiceLoop()
    }

    fun submitTextPrompt(text: String) = gateway.submitTextPrompt(text)
    fun switchLanguage(code: String) = gateway.switchLanguage(code)
    fun replayTurn(turn: VoiceTurn) = gateway.replayTurn(turn)
    fun startNewSession() = gateway.startNewSession()
    fun clearError() = gateway.clearError()

    fun toggleLiveWebMode() {
        viewModelScope.launch {
            val current = uiState.value.preferences.liveWebGroundingEnabled
            preferencesRepository.setLiveWebGroundingEnabled(!current)
        }
    }

    private data class RuntimeTuple(
        val state: VoiceLoopState,
        val mode: AssistantVoiceMode,
        val transforming: Boolean,
        val stream: StreamingAssistantState,
        val diag: DiagnosticsSnapshot,
        val models: ProvisionedModelsStatus,
    )

    private data class MetaTuple(
        val prefs: VerbaUserPreferences,
        val online: Boolean,
        val turns: List<VoiceTurn>,
        val err: String?,
        val progress: ModelProvisionProgress,
    )
}
