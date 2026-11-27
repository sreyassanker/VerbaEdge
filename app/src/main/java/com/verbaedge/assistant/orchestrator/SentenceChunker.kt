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

import kotlinx.coroutines.channels.Channel

class SentenceChunker {
    private val buffer = StringBuilder(256)
    private val stripRegex = Regex("[*_`~#\\p{So}]|[\\uD83C-\\uDBFF][\\uDC00-\\uDFFF]|<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)
    private val langPrefixRegex = Regex("\\[lang:[a-zA-Z]{2}\\]\\s*")
    private var insideThink = false
    private var firstClauseSent = false

    suspend fun pushText(delta: String, outChannel: Channel<String>) {
        pushTextNonBlocking(delta, outChannel)
    }

    fun pushTextNonBlocking(delta: String, outChannel: Channel<String>) {
        if (delta.isEmpty()) return
        var clean = delta
            .replace(langPrefixRegex, "")
            .replace(stripRegex, "")
            .replace("</think>", "")

        if (clean.contains("<think>")) {
            insideThink = true
            clean = clean.substringBefore("<think>")
        }
        if (insideThink) {
            if (delta.contains("</think>")) {
                insideThink = false
                clean = delta.substringAfter("</think>")
                    .replace(langPrefixRegex, "")
                    .replace(stripRegex, "")
            } else {
                return
            }
        }
        if (clean.isEmpty()) return

        buffer.append(clean)
        emitReadyClauses(outChannel)
    }

    suspend fun flush(outChannel: Channel<String>) {
        val remaining = buffer.toString().trim()
        buffer.clear()
        if (remaining.isNotEmpty()) {
            outChannel.send(remaining)
        }
    }

    private fun emitReadyClauses(outChannel: Channel<String>) {
        while (true) {
            val text = buffer.toString()
            var cutIdx = -1
            for (i in text.indices) {
                val ch = text[i]
                val nextCh = text.getOrNull(i + 1)
                val isPeriodTerminator = ch == '.' &&
                    (nextCh == null || nextCh.isWhitespace() || nextCh == '"' || nextCh == ')' || nextCh == '”')
                val isHardBoundary = isPeriodTerminator || ch == '!' || ch == '?' || ch == ';' || ch == '\n' ||
                    ch == '。' || ch == '！' || ch == '？' || ch == '।'
                val commaThreshold = if (!firstClauseSent) 10 else 24
                val isLongComma = (ch == ',' || ch == '，' || ch == ':') && i >= commaThreshold
                val maxClauseLen = if (!firstClauseSent) 24 else 60
                val isLongSpace = ch.isWhitespace() && i >= maxClauseLen
                if ((isHardBoundary && i + 1 >= 5) || isLongComma || isLongSpace) {
                    cutIdx = i + 1
                    firstClauseSent = true
                    break
                }
            }
            if (cutIdx <= 0) break

            val clause = text.substring(0, cutIdx).trim()
            buffer.delete(0, cutIdx)
            if (clause.isNotEmpty()) {
                outChannel.trySend(clause)
            }
        }
    }
}
