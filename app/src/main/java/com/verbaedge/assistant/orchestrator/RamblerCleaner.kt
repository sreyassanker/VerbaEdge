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

import java.util.Locale

/**
 * Fast, deterministic on-device speech cleaner replicating Google Pixel Rambler / Smart Dictate.
 * Operates in < 0.1ms with zero LLM inference tokens, zero KV cache pollution, and zero latency.
 */
object RamblerCleaner {
    // Leading or isolated speech fillers (English + Spanish)
    private val FILLER_REGEX = Regex(
        "(?i)\\b(um|uh|uhm|er|ah|erm|you know|so yeah|i mean|eh|em|este|pues|o sea|bueno)\\b",
    )

    // Filler 'like' only when preceded/followed by comma/filler or at start of phrase followed by comma
    private val FILLER_LIKE_REGEX = Regex(
        "(?i)(?:^|\\b)[,;]?\\s*like\\s*[,;](?:\\s*like\\s*[,;])*\\s*",
    )

    // Stutter / immediate word repetitions: "I I think" -> "I think", "the the" -> "the"
    private val REPEAT_REGEX = Regex(
        "(?i)\\b([a-zA-ZáéíóúÁÉÍÓÚñÑ]+)\\s+\\1\\b",
    )

    // Speech false starts: "three tickets no wait four tickets" -> "four tickets"
    private val FALSE_START_REGEX = Regex(
        "(?i).*?\\b(?:no wait|scratch that|actually no|actually, no|wait no)\\b[,;]?\\s*",
    )

    fun needsCleaning(text: String): Boolean {
        val trimmed = text.trim()
        if (trimmed.length < 4) return false
        return FILLER_REGEX.containsMatchIn(trimmed) ||
            REPEAT_REGEX.containsMatchIn(trimmed) ||
            trimmed.contains("no wait", ignoreCase = true) ||
            trimmed.contains("actually no", ignoreCase = true) ||
            trimmed.contains("scratch that", ignoreCase = true)
    }

    fun clean(raw: String): String {
        var text = raw.trim()
        if (text.isEmpty()) return ""

        // 1. Resolve mid-utterance false starts: take the corrected portion
        val falseStartMatch = FALSE_START_REGEX.find(text)
        if (falseStartMatch != null && falseStartMatch.range.last < text.length - 1) {
            text = text.substring(falseStartMatch.range.last + 1).trim()
        }

        // 2. Remove filler 'like' constructs
        text = text.replace(FILLER_LIKE_REGEX, " ")

        // 3. Remove filler words (um, uh, ah, you know, etc.)
        text = text.replace(FILLER_REGEX, "")

        // 4. Deduplicate stuttered word repetitions (e.g. "the the" -> "the")
        var prev = ""
        while (prev != text) {
            prev = text
            text = text.replace(REPEAT_REGEX, "$1")
        }

        // 5. Clean punctuation artifacts: multiple spaces, orphan commas
        text = text.replace(Regex("\\s+"), " ")
            .replace(Regex("\\s*([,;:])\\s*"), "$1 ")
            .replace(Regex("[,;\\s]+$"), "")
            .replace(Regex("^[,;\\s]+"), "")
            .trim()

        if (text.isEmpty()) return raw.trim()

        // 6. Sentence capitalization
        val capitalized = text.replaceFirstChar {
            if (it.isLowerCase()) it.titlecase(Locale.ROOT) else it.toString()
        }

        // 7. Auto-punctuation: ensure terminal punctuation
        val hasTerminal = capitalized.endsWith('.') || capitalized.endsWith('?') ||
            capitalized.endsWith('!') || capitalized.endsWith(';')
        return if (!hasTerminal) {
            val lower = capitalized.lowercase(Locale.ROOT)
            val isQuestion = lower.startsWith("what") || lower.startsWith("why") ||
                lower.startsWith("how") || lower.startsWith("who") ||
                lower.startsWith("where") || lower.startsWith("when") ||
                lower.startsWith("can") || lower.startsWith("could") ||
                lower.startsWith("would") || lower.startsWith("is") ||
                lower.startsWith("are") || lower.startsWith("does") ||
                lower.startsWith("do") || lower.startsWith("did") ||
                lower.startsWith("qué") || lower.startsWith("que") ||
                lower.startsWith("cómo") || lower.startsWith("como") ||
                lower.startsWith("cuál") || lower.startsWith("cual") ||
                lower.startsWith("dónde") || lower.startsWith("donde") ||
                lower.startsWith("cuándo") || lower.startsWith("cuando") ||
                lower.startsWith("por qué") || lower.startsWith("por que")
            if (isQuestion) "$capitalized?" else "$capitalized."
        } else {
            capitalized
        }
    }
}
