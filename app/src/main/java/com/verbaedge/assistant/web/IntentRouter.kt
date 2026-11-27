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

package com.verbaedge.assistant.web

import java.util.Locale

enum class GroundingIntent {
    WEATHER,
    WIKI_FACT,
    LIVE_WEB,
    OFFLINE_CHAT,
}

data class RoutedIntent(
    val intent: GroundingIntent,
    val sanitizedQuery: String,
    val extractedLocation: String? = null,
    val isTutorRequest: Boolean = false,
)

/**
 * Deterministic < 2 ms Kotlin intent router.
 * Avoids double-prefill JSON tool-calling loops on 0.8B/1.5B edge LLMs.
 */
object IntentRouter {
    private val tutorPrefixes = listOf(
        "teach me", "learn ", "how do i say", "how to say", "explain ",
        "help me understand", "practice ", "quiz me", "lesson", "tutorial",
        "enséñame", "explica", "cómo se dice",
    )
    private val weatherKeywords = listOf(
        "weather", "forecast", "rain", "temperature", "humidity", "wind", "sunny",
        "tiempo", "clima", "lluvia", "temperatura", "pronóstico",
        "météo", "pluie", "temps", "wetter", "regen", "previsão", "tempo", "meteo", "मौसम",
    )

    private val wikiPrefixes = listOf(
        "who is ", "what is ", "define ", "tell me about ", "biography of ",
        "quién es ", "qué es ", "quien es ", "que es ",
        "qui est ", "qu'est-ce que ", "wer ist ", "was ist ", "quem é ", "chi è ",
    )

    private val liveWebKeywords = listOf(
        "latest", "news", "today", "current", "score", "price", "release", "breaking",
        "hacker news", "github", "stock", "result", "who won", "yesterday", "2026",
        "noticias", "hoy", "actualidad", "último", "precio", "actualités", "nachrichten",
    )

    private val languageSwitchKeywords = listOf(
        "speak in ", "speak to me in ", "switch to ", "habla en ", "háblame en ",
        "parle en ", "sprich ", "fale em ", "parla in ",
    )

    fun classify(transcript: String): RoutedIntent {
        val trimmed = transcript.trim()
        val lower = trimmed.lowercase(Locale.ROOT)
        if (trimmed.isEmpty()) {
            return RoutedIntent(GroundingIntent.OFFLINE_CHAT, "")
        }

        val isTutor = tutorPrefixes.any { lower.contains(it) }

        if (languageSwitchKeywords.any { lower.contains(it) } && !isTutor) {
            return RoutedIntent(GroundingIntent.OFFLINE_CHAT, trimmed)
        }

        if (weatherKeywords.any { containsWord(lower, it) }) {
            val cityHint = extractCityAfterIn(trimmed)
            return RoutedIntent(
                intent = GroundingIntent.WEATHER,
                sanitizedQuery = sanitizeKeywords(trimmed),
                extractedLocation = cityHint,
                isTutorRequest = isTutor,
            )
        }

        if (isTutor) {
            return RoutedIntent(
                intent = GroundingIntent.OFFLINE_CHAT,
                sanitizedQuery = trimmed,
                isTutorRequest = true,
            )
        }

        val wikiPrefix = wikiPrefixes.firstOrNull { lower.startsWith(it) }
        if (wikiPrefix != null) {
            val topic = trimmed.substring(wikiPrefix.length)
                .trim('?', '.', '!', ' ', '¿', '¡')
            if (topic.isNotEmpty() && !liveWebKeywords.any { lower.contains(it) }) {
                return RoutedIntent(
                    intent = GroundingIntent.WIKI_FACT,
                    sanitizedQuery = topic,
                )
            }
        }

        if (liveWebKeywords.any { containsWord(lower, it) }) {
            return RoutedIntent(
                intent = GroundingIntent.LIVE_WEB,
                sanitizedQuery = sanitizeKeywords(trimmed),
            )
        }

        return RoutedIntent(GroundingIntent.OFFLINE_CHAT, trimmed)
    }

    private fun containsWord(text: String, keyword: String): Boolean {
        val idx = text.indexOf(keyword)
        if (idx < 0) return false
        val beforeOk = idx == 0 || !text[idx - 1].isLetterOrDigit()
        val afterIdx = idx + keyword.length
        val afterOk = afterIdx >= text.length || !text[afterIdx].isLetterOrDigit()
        return beforeOk && afterOk
    }

    private fun extractCityAfterIn(text: String): String? {
        val match = Regex("\\b(?:in|en|à|a)\\s+([\\p{L}][\\p{L}\\s-]{1,28})[?.!]*$", RegexOption.IGNORE_CASE)
            .find(text.trim()) ?: return null
        val candidate = match.groupValues[1].trim()
        val stopWords = setOf("today", "hoy", "now", "ahora", "tomorrow", "mañana", "demain")
        return if (candidate.lowercase(Locale.ROOT) in stopWords) null else candidate
    }

    private fun sanitizeKeywords(text: String): String =
        text.replace(Regex("[?¿!¡\"']"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(120)
}
