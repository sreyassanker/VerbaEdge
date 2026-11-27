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

package com.verbaedge.assistant.core.data.voice

import com.verbaedge.assistant.core.model.AssistantVoiceMode
import com.verbaedge.assistant.core.model.DiagnosticsSnapshot
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.core.model.VoiceLoopState
import com.verbaedge.assistant.core.model.VoicePackSpec
import com.verbaedge.assistant.core.model.VoiceTurn
import com.verbaedge.assistant.core.model.WebCitation
import com.verbaedge.assistant.core.model.WritingToolType
import kotlinx.coroutines.flow.StateFlow

data class StreamingAssistantState(
    val partialTranscript: String = "",
    val partialReply: String = "",
    val activeLanguage: String = "en",
    val citations: List<WebCitation> = emptyList(),
)

data class ModelProvisionProgress(
    val activeLabel: String = "",
    val progressFraction: Float = 0f,
    val downloadedBytes: Long = 0L,
    val totalBytes: Long = 0L,
    val speedBytesPerSec: Long = 0L,
    val isRunning: Boolean = false,
    val isFailed: Boolean = false,
    val statusMessage: String = "",
)

interface VoiceAssistantGateway {
    val voiceState: StateFlow<VoiceLoopState>
    val voiceMode: StateFlow<AssistantVoiceMode>
    val micAmplitude: StateFlow<Float>
    val activeSessionId: StateFlow<String>
    val streamingState: StateFlow<StreamingAssistantState>
    val diagnostics: StateFlow<DiagnosticsSnapshot>
    val modelsStatus: StateFlow<ProvisionedModelsStatus>
    val voicePacks: StateFlow<List<VoicePackSpec>>
    val provisionProgress: StateFlow<ModelProvisionProgress>
    val lastError: StateFlow<String?>

    fun startVoiceLoop()
    fun stopVoiceLoop()
    fun triggerBargeIn()
    fun setVoiceMode(mode: AssistantVoiceMode)
    suspend fun rewriteTextWithTool(text: String, tool: WritingToolType): String
    fun submitTextPrompt(text: String)
    fun switchLanguage(languageCode: String)
    fun replayTurn(turn: VoiceTurn)
    fun startNewSession()
    fun openSession(sessionId: String)
    fun refreshDiagnosticsAndModels()
    fun selectModelProfile(profile: ModelProfile)
    fun importModelFile(uriString: String, targetRelativePath: String)
    fun downloadRecommendedPack(profile: ModelProfile, languages: Set<String>)
    fun downloadVoicePack(locale: String)
    fun cancelModelDownload()
    fun resolveCityCoordinates(cityName: String)
    fun clearError()
}
