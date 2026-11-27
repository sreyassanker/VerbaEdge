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

package com.verbaedge.assistant.core.data.repository

import com.verbaedge.assistant.core.database.CitationsConverter
import com.verbaedge.assistant.core.database.ConversationDao
import com.verbaedge.assistant.core.database.ConversationSessionEntity
import com.verbaedge.assistant.core.database.VoiceTurnEntity
import com.verbaedge.assistant.core.database.asExternalModel
import com.verbaedge.assistant.core.model.ConversationSession
import com.verbaedge.assistant.core.model.VoiceTurn
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject

interface ConversationRepository {
    fun observeSessions(): Flow<List<ConversationSession>>
    fun searchSessions(query: String): Flow<List<ConversationSession>>
    fun observeTurns(sessionId: String): Flow<List<VoiceTurn>>
    suspend fun recordTurn(sessionTitle: String, turn: VoiceTurn)
    suspend fun deleteSession(sessionId: String)
    suspend fun clearAll()
}

class LocalConversationRepository @Inject constructor(
    private val dao: ConversationDao,
) : ConversationRepository {
    private val converter = CitationsConverter()

    override fun observeSessions(): Flow<List<ConversationSession>> =
        dao.observeSessions().map { list -> list.map { it.asExternalModel() } }

    override fun searchSessions(query: String): Flow<List<ConversationSession>> =
        if (query.isBlank()) {
            observeSessions()
        } else {
            dao.searchSessions(query.trim()).map { list -> list.map { it.asExternalModel() } }
        }

    override fun observeTurns(sessionId: String): Flow<List<VoiceTurn>> =
        dao.observeTurnsForSession(sessionId).map { list -> list.map { it.asExternalModel() } }

    override suspend fun recordTurn(sessionTitle: String, turn: VoiceTurn) {
        val snippet = turn.text.take(140)
        val insertedRow = dao.insertSessionIfAbsent(
            ConversationSessionEntity(
                id = turn.sessionId,
                title = sessionTitle.take(64).ifBlank { "Voice Session" },
                primaryLanguage = turn.targetLanguage,
                createdAtEpochMs = turn.timestampEpochMs,
                updatedAtEpochMs = turn.timestampEpochMs,
                turnCount = 1,
                lastSnippet = snippet,
            ),
        )
        if (insertedRow == -1L) {
            dao.updateSessionSummary(
                sessionId = turn.sessionId,
                primaryLanguage = turn.targetLanguage,
                updatedAtEpochMs = turn.timestampEpochMs,
                lastSnippet = snippet,
            )
        }
        dao.insertTurn(
            VoiceTurnEntity(
                sessionId = turn.sessionId,
                role = turn.role.name,
                text = turn.text,
                detectedLanguage = turn.detectedLanguage,
                targetLanguage = turn.targetLanguage,
                timestampEpochMs = turn.timestampEpochMs,
                sttMs = turn.sttMs,
                webMs = turn.webMs,
                llmTtftMs = turn.llmTtftMs,
                tokensPerSec = turn.tokensPerSec,
                piperSwapMs = turn.piperSwapMs,
                citationsJson = converter.fromCitations(turn.citations),
            ),
        )
    }

    override suspend fun deleteSession(sessionId: String) {
        dao.deleteSession(sessionId)
    }

    override suspend fun clearAll() {
        dao.deleteAllSessions()
    }
}
