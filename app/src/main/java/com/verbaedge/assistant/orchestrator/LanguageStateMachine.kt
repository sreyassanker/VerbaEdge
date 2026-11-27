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

import com.verbaedge.assistant.core.model.SupportedLanguages
import java.util.Locale

class LanguageStateMachine(
    initialSessionLanguage: String = "en",
) {
    @Volatile
    var sessionLanguage: String = initialSessionLanguage.lowercase(Locale.ROOT)
        private set

    fun updateSessionLanguage(code: String) {
        val normalized = code.trim().lowercase(Locale.ROOT)
        if (SupportedLanguages.all.any { it.code == normalized }) {
            sessionLanguage = normalized
        }
    }

    fun buildSystemPrompt(isTutorMode: Boolean = false): String {
        return "You are VerbaEdge, a warm, intelligent, and natural voice companion and language partner, speaking with a soft, engaging female voice. " +
            "Always start your response with [lang:en] when talking to an English user. " +
            "Be encouraging, thoughtful, and articulate. When the user mentions foreign words or asks about languages (such as Spanish or French), validate them positively in English and explain with native conversational context (for instance, confirming that 'Hola' is the universal Spanish greeting for hi or hello). " +
            "Only conduct the entire conversation in Spanish or French if the user explicitly asks to speak in that language. " +
            "If [web_facts] are provided below, answer directly using those facts. " +
            "Keep replies very concise: exactly 1 to 2 engaging, natural spoken sentences. " +
            "Strictly avoid pedantic corrections, emojis, asterisks, quotes, bullet points, markdown formatting, or echoing the user's prompt."
    }

    fun detectTextLanguage(text: String): String {
        val lower = text.trim().lowercase(Locale.ROOT)
        if (lower.contains("switch to spanish") || lower.contains("speak in spanish") || lower.contains("speak spanish") ||
            lower.contains("talk in spanish") || lower.contains("habla en español") || lower.contains("háblame en español")
        ) {
            return "es"
        }
        if (lower.contains("switch to french") || lower.contains("speak in french") || lower.contains("speak french") ||
            lower.contains("talk in french") || lower.contains("parle en français") || lower.contains("parle français")
        ) {
            return "fr"
        }
        if (lower.contains("switch to german") || lower.contains("speak in german") || lower.contains("sprich deutsch")) return "de"
        if (lower.contains("switch to english") || lower.contains("speak in english") || lower.contains("speak english")) return "en"

        if (lower.contains("¿") || lower.contains("¡")) {
            // Only if it doesn't contain English intent markers
            val hasEnglishWords = lower.contains("mean") || lower.contains("say") || lower.contains("teach") || lower.contains("what") || lower.contains("is")
            if (!hasEnglishWords) return "es"
        }

        val spanishWords = setOf(
            "hola", "cómo", "como", "estás", "estas", "gracias", "buenos", "días", "dias",
            "buenas", "tardes", "noches", "por", "favor", "qué", "que", "amigo", "amiga",
            "adiós", "adios", "español", "mucho", "gusto", "bien", "dónde", "donde", "está",
            "esta", "cuál", "cual", "quién", "quien", "ayuda", "puedes", "hablar", "claro",
        )
        val frenchWords = setOf(
            "bonjour", "salut", "comment", "allez", "vous", "merci", "beaucoup", "s'il",
            "plaît", "plait", "ça", "va", "français", "francais", "bonne", "journée", "journee",
            "soirée", "soiree", "au", "revoir",
        )
        val germanWords = setOf(
            "hallo", "guten", "morgen", "tag", "abend", "wie", "geht", "danke", "bitte",
            "deutsch", "auf", "wiedersehen",
        )
        val englishWords = setOf(
            "the", "is", "what", "are", "you", "weather", "how", "tell", "me", "about",
            "in", "at", "who", "where", "when", "why", "can", "could", "would", "should",
            "please", "thank", "thanks", "hello", "hi", "hey", "good", "morning", "afternoon",
            "evening", "today", "tomorrow", "now", "help", "with", "for", "from",
            "means", "mean", "say", "saying", "says", "teach", "teaching", "learn", "learning",
            "translate", "translation", "word", "words", "sentence", "sentences", "phrase", "phrases",
            "does", "do", "did", "to", "pronounce", "pronounced", "pronunciation", "like", "in",
            "english", "spanish", "french", "german", "italian", "language", "languages",
        )

        val words = lower.split(Regex("[\\s,;:.!?¿¡]+")).filter { it.isNotBlank() }
        var esCount = 0
        var frCount = 0
        var deCount = 0
        var enCount = 0
        for (w in words) {
            if (spanishWords.contains(w)) esCount++
            if (frenchWords.contains(w)) frCount++
            if (germanWords.contains(w)) deCount++
            if (englishWords.contains(w)) enCount++
        }

        // If any English word is present, or if session is English, do not switch away to foreign voice
        if (enCount > 0) {
            return "en"
        }

        // Only switch language if purely foreign utterance with 0 English words
        if (esCount >= 2 || (esCount == 1 && (lower.startsWith("hola") || lower.contains("como estas") || lower.contains("cómo estás")))) {
            return "es"
        }
        if (frCount >= 2 || (frCount == 1 && (lower.startsWith("bonjour") || lower.contains("comment ca va") || lower.contains("comment ça va")))) {
            return "fr"
        }
        if (deCount >= 2 || (deCount == 1 && (lower.startsWith("hallo") || lower.contains("wie geht")))) {
            return "de"
        }

        return sessionLanguage
    }

    fun wrapUserTurn(
        sttLang: String,
        transcript: String,
        webFactsBlock: String? = null,
        isTutorMode: Boolean = false,
    ): String {
        val safeStt = sttLang.ifBlank { sessionLanguage }.lowercase(Locale.ROOT)
        val header = "[stt_lang:$safeStt][session_lang:$sessionLanguage] $transcript"
        val withTutorHint = if (isTutorMode && safeStt == "en") {
            "$header (Teach this in clear English with 3 brief beginner examples like Say Bonjour for Hello, and end with 1 short practice question.)"
        } else {
            header
        }
        return if (webFactsBlock.isNullOrBlank()) {
            withTutorHint
        } else {
            "$withTutorHint\n[web_facts]\n$webFactsBlock"
        }
    }
}

class TagParser(
    private val fallbackLang: String,
    private val lockToFallback: Boolean = false,
    private val onLanguageResolved: (String) -> Unit,
) {
    private val prefixBuffer = StringBuilder(24)
    private var resolved = false
    private val tagRegex = Regex("^\\[lang:([a-zA-Z]{2})\\]\\s*")

    var resolvedLanguage: String = fallbackLang
        private set

    private fun sanitizeCode(code: String): String {
        val lower = code.lowercase(Locale.ROOT)
        return if (lower != "xx" && SupportedLanguages.all.any { it.code == lower }) lower else fallbackLang
    }

    /**
     * Buffers the initial prefix (<= 14 chars) to detect `[lang:xx]`, invokes [onLanguageResolved]
     * early while Sentence 1 continues decoding, and returns clean spoken text with tag stripped.
     */
    fun acceptChunk(chunk: String): String {
        if (resolved) {
            return chunk
        }
        prefixBuffer.append(chunk)
        val current = prefixBuffer.toString()
        val match = tagRegex.find(current)
        if (match != null) {
            val code = sanitizeCode(match.groupValues[1])
            val finalCode = if (lockToFallback) fallbackLang else code
            resolvedLanguage = finalCode
            resolved = true
            onLanguageResolved(finalCode)
            val remainder = current.removeRange(match.range)
            prefixBuffer.clear()
            return remainder
        }

        // Wait up to 14 chars for `[lang:xx] ` before falling back so we never speak the tag.
        if (current.length >= 14 || (!current.startsWith("[") && current.isNotBlank())) {
            resolved = true
            resolvedLanguage = fallbackLang
            onLanguageResolved(fallbackLang)
            prefixBuffer.clear()
            return current
        }
        return ""
    }

    fun flushRemaining(): String {
        if (resolved) return ""
        resolved = true
        val current = prefixBuffer.toString()
        prefixBuffer.clear()
        val match = tagRegex.find(current)
        return if (match != null) {
            val code = sanitizeCode(match.groupValues[1])
            val finalCode = if (lockToFallback) fallbackLang else code
            resolvedLanguage = finalCode
            onLanguageResolved(finalCode)
            current.removeRange(match.range)
        } else {
            resolvedLanguage = fallbackLang
            onLanguageResolved(fallbackLang)
            current
        }
    }
}
