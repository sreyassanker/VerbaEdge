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

import kotlinx.serialization.Serializable

enum class TurnRole {
    USER,
    ASSISTANT,
}

@Serializable
data class WebCitation(
    val title: String,
    val source: String,
    val snippet: String,
    val isCacheHit: Boolean = false,
)

data class VoiceTurn(
    val id: Long = 0L,
    val sessionId: String,
    val role: TurnRole,
    val text: String,
    val detectedLanguage: String,
    val targetLanguage: String,
    val timestampEpochMs: Long,
    val sttMs: Long = 0L,
    val webMs: Long = 0L,
    val llmTtftMs: Long = 0L,
    val tokensPerSec: Float = 0f,
    val piperSwapMs: Long = 0L,
    val citations: List<WebCitation> = emptyList(),
)

data class ConversationSession(
    val id: String,
    val title: String,
    val primaryLanguage: String,
    val createdAtEpochMs: Long,
    val updatedAtEpochMs: Long,
    val turnCount: Int,
    val lastSnippet: String,
)
