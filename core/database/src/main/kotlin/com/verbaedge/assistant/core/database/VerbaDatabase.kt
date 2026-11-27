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

package com.verbaedge.assistant.core.database

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverter
import androidx.room.TypeConverters
import com.verbaedge.assistant.core.model.ConversationSession
import com.verbaedge.assistant.core.model.TurnRole
import com.verbaedge.assistant.core.model.VoiceTurn
import com.verbaedge.assistant.core.model.WebCitation
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Singleton

@Entity(tableName = "conversation_sessions")
data class ConversationSessionEntity(
    @PrimaryKey val id: String,
    val title: String,
    @ColumnInfo(name = "primary_language") val primaryLanguage: String,
    @ColumnInfo(name = "created_at_epoch_ms") val createdAtEpochMs: Long,
    @ColumnInfo(name = "updated_at_epoch_ms") val updatedAtEpochMs: Long,
    @ColumnInfo(name = "turn_count") val turnCount: Int,
    @ColumnInfo(name = "last_snippet") val lastSnippet: String,
)

fun ConversationSessionEntity.asExternalModel(): ConversationSession = ConversationSession(
    id = id,
    title = title,
    primaryLanguage = primaryLanguage,
    createdAtEpochMs = createdAtEpochMs,
    updatedAtEpochMs = updatedAtEpochMs,
    turnCount = turnCount,
    lastSnippet = lastSnippet,
)

@Entity(
    tableName = "voice_turns",
    foreignKeys = [
        ForeignKey(
            entity = ConversationSessionEntity::class,
            parentColumns = ["id"],
            childColumns = ["session_id"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["session_id"])],
)
data class VoiceTurnEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0L,
    @ColumnInfo(name = "session_id") val sessionId: String,
    val role: String,
    val text: String,
    @ColumnInfo(name = "detected_language") val detectedLanguage: String,
    @ColumnInfo(name = "target_language") val targetLanguage: String,
    @ColumnInfo(name = "timestamp_epoch_ms") val timestampEpochMs: Long,
    @ColumnInfo(name = "stt_ms") val sttMs: Long,
    @ColumnInfo(name = "web_ms") val webMs: Long,
    @ColumnInfo(name = "llm_ttft_ms") val llmTtftMs: Long,
    @ColumnInfo(name = "tokens_per_sec") val tokensPerSec: Float,
    @ColumnInfo(name = "piper_swap_ms") val piperSwapMs: Long,
    @ColumnInfo(name = "citations_json") val citationsJson: String,
)

class CitationsConverter {
    private val json = Json { ignoreUnknownKeys = true }

    @TypeConverter
    fun fromCitations(value: List<WebCitation>): String = json.encodeToString(value)

    @TypeConverter
    fun toCitations(value: String): List<WebCitation> =
        if (value.isBlank()) emptyList() else runCatching { json.decodeFromString<List<WebCitation>>(value) }.getOrDefault(emptyList())
}

fun VoiceTurnEntity.asExternalModel(): VoiceTurn = VoiceTurn(
    id = id,
    sessionId = sessionId,
    role = if (role == TurnRole.USER.name) TurnRole.USER else TurnRole.ASSISTANT,
    text = text,
    detectedLanguage = detectedLanguage,
    targetLanguage = targetLanguage,
    timestampEpochMs = timestampEpochMs,
    sttMs = sttMs,
    webMs = webMs,
    llmTtftMs = llmTtftMs,
    tokensPerSec = tokensPerSec,
    piperSwapMs = piperSwapMs,
    citations = CitationsConverter().toCitations(citationsJson),
)

@Dao
interface ConversationDao {
    @Query("SELECT * FROM conversation_sessions ORDER BY updated_at_epoch_ms DESC")
    fun observeSessions(): Flow<List<ConversationSessionEntity>>

    @Query(
        """
        SELECT * FROM conversation_sessions
        WHERE title LIKE '%' || :query || '%' OR last_snippet LIKE '%' || :query || '%'
        ORDER BY updated_at_epoch_ms DESC
        """,
    )
    fun searchSessions(query: String): Flow<List<ConversationSessionEntity>>

    @Query("SELECT * FROM voice_turns WHERE session_id = :sessionId ORDER BY timestamp_epoch_ms ASC, id ASC")
    fun observeTurnsForSession(sessionId: String): Flow<List<VoiceTurnEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertSessionIfAbsent(session: ConversationSessionEntity): Long

    @Query(
        """
        UPDATE conversation_sessions
        SET primary_language = :primaryLanguage,
            updated_at_epoch_ms = :updatedAtEpochMs,
            turn_count = turn_count + 1,
            last_snippet = :lastSnippet
        WHERE id = :sessionId
        """,
    )
    suspend fun updateSessionSummary(
        sessionId: String,
        primaryLanguage: String,
        updatedAtEpochMs: Long,
        lastSnippet: String,
    )

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertSession(session: ConversationSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTurn(turn: VoiceTurnEntity): Long

    @Query("DELETE FROM conversation_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("DELETE FROM conversation_sessions")
    suspend fun deleteAllSessions()
}

@Database(
    entities = [
        ConversationSessionEntity::class,
        VoiceTurnEntity::class,
    ],
    version = 1,
    exportSchema = true,
)
@TypeConverters(CitationsConverter::class)
abstract class VerbaDatabase : RoomDatabase() {
    abstract fun conversationDao(): ConversationDao
}

@Module
@InstallIn(SingletonComponent::class)
internal object DatabaseModule {
    @Provides
    @Singleton
    fun providesVerbaDatabase(
        @ApplicationContext context: Context,
    ): VerbaDatabase = Room.databaseBuilder(
        context,
        VerbaDatabase::class.java,
        "verbaedge-db",
    ).build()

    @Provides
    fun providesConversationDao(database: VerbaDatabase): ConversationDao =
        database.conversationDao()
}
