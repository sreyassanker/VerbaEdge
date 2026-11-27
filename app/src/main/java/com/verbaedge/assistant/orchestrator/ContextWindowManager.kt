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

package com.verbaedge.assistant.orchestrator

import com.verbaedge.assistant.core.model.MemoryWatermark
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.nativebridge.LlamaEngine

data class ConversationTurnPair(
    val userContent: String,
    val assistantContent: String,
    val tokenLength: Int,
)

class ContextWindowManager {
    private val history = ArrayList<ConversationTurnPair>(8)
    private var systemPrompt: String = ""
    private var systemTokenCount: Int = 0
    private var needsFullRebuild: Boolean = true

    @Volatile
    var deltaNetResetCount: Int = 0
        private set

    fun setSystemPrompt(prompt: String, llamaEngine: LlamaEngine?) {
        if (systemPrompt != prompt) {
            systemPrompt = prompt
            systemTokenCount = if (llamaEngine?.isLoaded == true) {
                val formatted = llamaEngine.formatChatPrompt(
                    roles = arrayOf("system"),
                    contents = arrayOf(prompt),
                    addAssistant = false,
                    disableThinking = false,
                )
                llamaEngine.countTokens(formatted, addSpecial = true, parseSpecial = true)
            } else {
                prompt.length / 4 + 16
            }
            needsFullRebuild = true
        }
    }

    fun clearHistory() {
        history.clear()
        needsFullRebuild = true
    }

    fun markNeedsRebuild() {
        needsFullRebuild = true
    }

    fun prewarmSystemPrompt(prompt: String, llamaEngine: LlamaEngine, prefillThreads: Int): Boolean {
        if (!llamaEngine.isLoaded) return false
        systemPrompt = prompt
        val formatted = llamaEngine.formatChatPrompt(
            roles = arrayOf("system"),
            contents = arrayOf(prompt),
            addAssistant = false,
            disableThinking = false,
        )
        if (formatted.isEmpty()) return false
        systemTokenCount = llamaEngine.countTokens(formatted, addSpecial = true, parseSpecial = true)
        llamaEngine.resetMemory()
        val ok = llamaEngine.prefillOnly(formatted, prefillThreads)
        needsFullRebuild = !ok
        return ok
    }

    fun recordCompletedTurn(userContent: String, assistantContent: String, llamaEngine: LlamaEngine?) {
        val approxTokens = if (llamaEngine?.isLoaded == true) {
            val formatted = llamaEngine.formatChatPrompt(
                roles = arrayOf("user", "assistant"),
                contents = arrayOf(userContent, assistantContent),
                addAssistant = false,
                disableThinking = false,
            )
            llamaEngine.countTokens(formatted, addSpecial = false, parseSpecial = true)
        } else {
            (userContent.length + assistantContent.length) / 4 + 16
        }
        history.add(ConversationTurnPair(userContent, assistantContent, approxTokens))
    }

    /**
     * Ensures KV / recurrent state stays strictly within `nCtx * 0.80` and returns the prompt delta
     * to decode for the incoming turn. Handles Qwen3.5 DeltaNet full reset vs Qwen2.5 partial GQA eviction.
     */
    fun preparePromptDelta(
        llamaEngine: LlamaEngine,
        profile: ModelProfile,
        nCtx: Int,
        maxGenTokens: Int,
        incomingUserContent: String,
        watermark: MemoryWatermark,
    ): String {
        val incomingFormatted = llamaEngine.formatChatPrompt(
            roles = arrayOf("user"),
            contents = arrayOf(incomingUserContent),
            addAssistant = true,
            disableThinking = true,
        )
        val incomingTokens = llamaEngine.countTokens(incomingFormatted, addSpecial = false, parseSpecial = true)
        val pastTokens = llamaEngine.pastTokens()
        val threshold = (nCtx * 0.80f).toInt()

        val retainTurnsCount = if (watermark == MemoryWatermark.YELLOW) 1 else 2

        if (needsFullRebuild || pastTokens == 0) {
            llamaEngine.resetMemory()
            needsFullRebuild = false
            return buildFullPrompt(llamaEngine, incomingUserContent)
        }

        if (pastTokens + incomingTokens + maxGenTokens > threshold || watermark == MemoryWatermark.YELLOW) {
            if (profile.usesDeltaNet) {
                // Qwen3.5-0.8B uses Gated DeltaNet recurrent states: NEVER partial-slice middle turns!
                // Perform a clean full reset and fast re-prefill of [System Prompt + last 1-2 turns].
                while (history.size > retainTurnsCount) {
                    history.removeAt(0)
                }
                llamaEngine.resetMemory()
                deltaNetResetCount++
                return buildFullPrompt(llamaEngine, incomingUserContent)
            } else {
                // Qwen2.5-1.5B Pure GQA Transformer: attempt zero-recompute middle eviction first.
                var evictedTokens = 0
                while (history.size > retainTurnsCount) {
                    evictedTokens += history.removeAt(0).tokenLength
                }
                val evictEnd = systemTokenCount + evictedTokens
                val evictedOk = if (evictedTokens > 0 && systemTokenCount > 0) {
                    llamaEngine.evictMiddleRange(systemTokenCount, evictEnd)
                } else {
                    false
                }
                if (!evictedOk) {
                    llamaEngine.resetMemory()
                    deltaNetResetCount++
                    return buildFullPrompt(llamaEngine, incomingUserContent)
                }
            }
        }

        return incomingFormatted
    }

    private fun buildFullPrompt(llamaEngine: LlamaEngine, incomingUserContent: String): String {
        val roles = ArrayList<String>(2 + history.size * 2)
        val contents = ArrayList<String>(2 + history.size * 2)

        roles.add("system")
        contents.add(systemPrompt)

        for (pair in history) {
            roles.add("user")
            contents.add(pair.userContent)
            roles.add("assistant")
            contents.add(pair.assistantContent)
        }

        roles.add("user")
        contents.add(incomingUserContent)

        return llamaEngine.formatChatPrompt(
            roles = roles.toTypedArray(),
            contents = contents.toTypedArray(),
            addAssistant = true,
            disableThinking = true,
        )
    }
}
