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

package com.verbaedge.assistant.tts

import java.io.File
import java.util.Locale

/**
 * Pure Apache-2.0 / MIT phoneme pipeline replacing GPL espeak-ng / piper-phonemize.
 * Uses permissive lexicon lookups + deterministic orthography-to-IPA G2P rules and emits
 * Unicode codepoints filtered against the loaded Piper model's tokens.txt vocabulary.
 */
class PermissivePhonemizer {
    private val lexicon = HashMap<String, String>(2048)
    private val supportedTokenSymbols = HashSet<String>(256)

    fun loadModelLexiconAndTokens(tokensFile: File, lexiconFile: File?) {
        supportedTokenSymbols.clear()
        lexicon.clear()

        if (tokensFile.exists()) {
            tokensFile.forEachLine(Charsets.UTF_8) { line ->
                val lastSpace = line.lastIndexOf(' ')
                if (lastSpace > 0) {
                    val token = line.substring(0, lastSpace)
                    if (token.isNotEmpty()) {
                        supportedTokenSymbols.add(token)
                    }
                }
            }
        }

        if (lexiconFile != null && lexiconFile.exists()) {
            lexiconFile.forEachLine(Charsets.UTF_8) { line ->
                val trimmed = line.trim()
                if (trimmed.isEmpty() || trimmed.startsWith("#")) return@forEachLine
                val tabIdx = trimmed.indexOf('\t')
                val splitIdx = if (tabIdx > 0) tabIdx else trimmed.indexOf(' ')
                if (splitIdx > 0) {
                    val word = trimmed.substring(0, splitIdx).lowercase(Locale.ROOT)
                    val ipa = trimmed.substring(splitIdx + 1).trim().replace(" ", "")
                    if (word.isNotEmpty() && ipa.isNotEmpty()) {
                        lexicon[word] = ipa
                    }
                }
            }
        }
    }

    /**
     * Converts normalized spoken text into Unicode codepoints accepted by
     * sherpa-onnx GenerationConfig.phonemeCodepoints (Array<IntArray>).
     */
    fun textToPhonemeCodepoints(text: String, langCode: String): Array<IntArray> {
        val normalized = TextNormalizer.normalizeForSpeech(text, langCode)
        val ipaBuilder = StringBuilder(normalized.length * 2)

        val tokens = normalized.split(Regex("\\s+"))
        for ((idx, rawToken) in tokens.withIndex()) {
            if (rawToken.isEmpty()) continue
            if (idx > 0) ipaBuilder.append(' ')

            val leadingPunct = rawToken.takeWhile { !it.isLetterOrDigit() }
            val trailingPunct = rawToken.takeLastWhile { !it.isLetterOrDigit() }
            val core = rawToken.drop(leadingPunct.length).dropLast(trailingPunct.length)

            ipaBuilder.append(leadingPunct)
            if (core.isNotEmpty()) {
                val lower = core.lowercase(Locale.ROOT)
                val wordLang = resolveWordLanguage(lower, langCode)
                val ipa = if (wordLang != langCode) {
                    ruleBasedG2P(lower, wordLang)
                } else {
                    lexicon[lower] ?: ruleBasedG2P(lower, langCode)
                }
                ipaBuilder.append(ipa)
            }
            ipaBuilder.append(trailingPunct)
        }

        val rawIpa = ipaBuilder.toString()
        val filteredCodepoints = ArrayList<Int>(rawIpa.length)
        var i = 0
        while (i < rawIpa.length) {
            val cp = rawIpa.codePointAt(i)
            val charCount = Character.charCount(cp)
            val sym = String(Character.toChars(cp))
            if (supportedTokenSymbols.isEmpty() || supportedTokenSymbols.contains(sym) || cp == ' '.code) {
                filteredCodepoints.add(cp)
            }
            i += charCount
        }
        return arrayOf(filteredCodepoints.toIntArray())
    }

    private fun resolveWordLanguage(word: String, activeLangCode: String): String {
        if (activeLangCode != "en") return activeLangCode

        if (word.any { it == 'ñ' || it == 'á' || it == 'é' || it == 'í' || it == 'ó' || it == 'ú' }) return "es"
        if (word.any { it == 'ç' || it == 'œ' || it == 'æ' || it == 'ê' || it == 'â' || it == 'î' || it == 'ô' || it == 'û' }) return "fr"
        if (word.any { it == 'ä' || it == 'ö' || it == 'ü' || it == 'ß' }) return "de"

        if (spanishNativeWords.contains(word)) return "es"
        if (frenchNativeWords.contains(word)) return "fr"
        if (germanNativeWords.contains(word)) return "de"
        if (italianNativeWords.contains(word)) return "it"

        return activeLangCode
    }

    private fun ruleBasedG2P(word: String, langCode: String): String = when (langCode.lowercase(Locale.ROOT)) {
        "es" -> spanishG2P(word)
        "it" -> italianG2P(word)
        "pt" -> portugueseG2P(word)
        "de" -> germanG2P(word)
        "fr" -> frenchG2P(word)
        else -> englishFallbackG2P(word)
    }

    private fun spanishG2P(w: String): String {
        val sb = StringBuilder(w.length + 4)
        var i = 0
        while (i < w.length) {
            val c = w[i]
            val next = w.getOrNull(i + 1)
            when {
                c == 'c' && next == 'h' -> {
                    sb.append("tʃ")
                    i += 2
                }
                c == 'l' && next == 'l' -> {
                    sb.append('ʝ')
                    i += 2
                }
                c == 'r' && next == 'r' -> {
                    sb.append('r')
                    i += 2
                }
                c == 'q' && next == 'u' -> {
                    sb.append('k')
                    i += 2
                }
                c == 'g' && next == 'u' && (w.getOrNull(i + 2) == 'e' || w.getOrNull(i + 2) == 'i') -> {
                    sb.append('ɡ')
                    i += 2
                }
                c == 'c' && (next == 'e' || next == 'i') -> {
                    sb.append('s')
                    i++
                }
                c == 'g' && (next == 'e' || next == 'i') -> {
                    sb.append('x')
                    i++
                }
                c == 'c' -> {
                    sb.append('k')
                    i++
                }
                c == 'h' -> {
                    i++
                }
                c == 'j' -> {
                    sb.append('x')
                    i++
                }
                c == 'ñ' -> {
                    sb.append('ɲ')
                    i++
                }
                c == 'v' || c == 'b' -> {
                    sb.append('b')
                    i++
                }
                c == 'z' -> {
                    sb.append('s')
                    i++
                }
                c == 'á' -> {
                    sb.append('a')
                    i++
                }
                c == 'é' -> {
                    sb.append('e')
                    i++
                }
                c == 'í' -> {
                    sb.append('i')
                    i++
                }
                c == 'ó' -> {
                    sb.append('o')
                    i++
                }
                c == 'ú' || c == 'ü' -> {
                    sb.append('u')
                    i++
                }
                c == 'r' -> {
                    sb.append(if (i == 0) 'r' else 'ɾ')
                    i++
                }
                else -> {
                    sb.append(c)
                    i++
                }
            }
        }
        return sb.toString()
    }

    private fun italianG2P(w: String): String =
        w.replace("gli", "ʎi")
            .replace("gn", "ɲ")
            .replace("sci", "ʃi")
            .replace("sce", "ʃe")
            .replace("ch", "k")
            .replace("gh", "ɡ")
            .replace("ci", "tʃi")
            .replace("ce", "tʃe")
            .replace("gi", "dʒi")
            .replace("ge", "dʒe")
            .replace("z", "ts")

    private fun portugueseG2P(w: String): String =
        w.replace("nh", "ɲ")
            .replace("lh", "ʎ")
            .replace("ch", "ʃ")
            .replace("rr", "ʁ")
            .replace("ção", "sɐ̃w")
            .replace("á", "a")
            .replace("é", "ɛ")
            .replace("ó", "ɔ")

    private fun germanG2P(w: String): String =
        w.replace("sch", "ʃ")
            .replace("ch", "x")
            .replace("ei", "aɪ")
            .replace("ie", "iː")
            .replace("eu", "ɔʏ")
            .replace("äu", "ɔʏ")
            .replace("ä", "ɛ")
            .replace("ö", "ø")
            .replace("ü", "y")
            .replace("ß", "s")
            .replace("w", "v")
            .replace("v", "f")
            .replace("j", "j")

    private fun frenchG2P(w: String): String =
        w.replace("ch", "ʃ")
            .replace("gn", "ɲ")
            .replace("ou", "u")
            .replace("au", "o")
            .replace("eau", "o")
            .replace("oi", "wa")
            .replace("é", "e")
            .replace("è", "ɛ")
            .replace("ê", "ɛ")
            .replace("r", "ʁ")

    private fun englishFallbackG2P(w: String): String {
        ENGLISH_CORE_LEXICON[w]?.let { return it }
        if (w.endsWith("'s") && w.length > 2) {
            return englishFallbackG2P(w.dropLast(2)) + "z"
        }
        if (w.endsWith("'d") && w.length > 2) {
            return englishFallbackG2P(w.dropLast(2)) + "d"
        }
        if (w.endsWith("'ll") && w.length > 3) {
            return englishFallbackG2P(w.dropLast(3)) + "l"
        }
        if (w.endsWith("'ve") && w.length > 3) {
            return englishFallbackG2P(w.dropLast(3)) + "v"
        }
        if (w.endsWith("'re") && w.length > 3) {
            return englishFallbackG2P(w.dropLast(3)) + "ɚ"
        }
        if (w.endsWith("'m") && w.length > 2) {
            return englishFallbackG2P(w.dropLast(2)) + "m"
        }
        if (w.endsWith("n't") && w.length > 3) {
            return englishFallbackG2P(w.dropLast(3)) + "nt"
        }

        val sb = StringBuilder(w.length * 2)
        var i = 0
        val len = w.length
        while (i < len) {
            val rem = w.substring(i)
            when {
                // Multi-letter suffixes and clusters
                rem == "tion" || rem == "tions" -> {
                    sb.append(if (rem.endsWith("s")) "ʃənz" else "ʃən")
                    i += rem.length
                }
                rem == "sion" || rem == "sions" -> {
                    sb.append(if (rem.endsWith("s")) "ʒənz" else "ʒən")
                    i += rem.length
                }
                rem == "able" || rem == "ably" -> {
                    sb.append(if (rem.endsWith("y")) "əbli" else "əbəl")
                    i += rem.length
                }
                rem == "ous" -> {
                    sb.append("əs")
                    i += 3
                }
                rem == "ive" -> {
                    sb.append("ɪv")
                    i += 3
                }
                rem == "le" && len > 3 && w[i - 1] !in "aeiouy" -> {
                    sb.append("əl")
                    i += 2
                }
                rem == "ed" && len > 3 -> {
                    val prev = w[i - 1]
                    when {
                        prev == 't' || prev == 'd' -> sb.append("ɪd")
                        prev in "pkfsʃ" -> sb.append('t')
                        else -> sb.append('d')
                    }
                    i += 2
                }
                rem == "ture" -> {
                    sb.append("tʃɚ")
                    i += 4
                }
                rem == "sure" -> {
                    sb.append("ʒɚ")
                    i += 4
                }
                rem.startsWith("ight") -> {
                    sb.append("aɪt")
                    i += 4
                }
                rem.startsWith("ough") -> {
                    sb.append("oʊ")
                    i += 4
                }
                rem.startsWith("ould") -> {
                    sb.append("ʊd")
                    i += 4
                }
                rem.startsWith("igh") -> {
                    sb.append("aɪ")
                    i += 3
                }
                rem.startsWith("tch") -> {
                    sb.append("tʃ")
                    i += 3
                }
                rem.startsWith("dge") -> {
                    sb.append("dʒ")
                    i += 3
                }
                rem.startsWith("ing") && i + 3 == len && len > 4 -> {
                    sb.append("ɪŋ")
                    i += 3
                }
                rem.startsWith("ble") && i + 3 == len && len > 4 -> {
                    sb.append("bəl")
                    i += 3
                }
                rem.startsWith("ful") && i + 3 == len && len > 4 -> {
                    sb.append("fʊl")
                    i += 3
                }
                rem.startsWith("ment") && i + 4 == len && len > 5 -> {
                    sb.append("mənt")
                    i += 4
                }
                rem.startsWith("ness") && i + 4 == len && len > 5 -> {
                    sb.append("nəs")
                    i += 4
                }
                i == 0 && rem.startsWith("kn") -> {
                    sb.append('n')
                    i += 2
                }
                i == 0 && rem.startsWith("wr") -> {
                    sb.append('ɹ')
                    i += 2
                }
                rem.startsWith("wh") -> {
                    sb.append('w')
                    i += 2
                }
                rem.startsWith("sh") -> {
                    sb.append('ʃ')
                    i += 2
                }
                rem.startsWith("ch") -> {
                    sb.append("tʃ")
                    i += 2
                }
                rem.startsWith("th") -> {
                    val voiced = i == 0 && (w == "this" || w == "that" || w == "they" || w == "them" || w == "their" || w == "there" || w == "then" || w == "than" || w == "the" || w == "these" || w == "those")
                    sb.append(if (voiced) 'ð' else 'θ')
                    i += 2
                }
                rem.startsWith("ph") -> {
                    sb.append('f')
                    i += 2
                }
                rem.startsWith("ng") -> {
                    sb.append('ŋ')
                    i += 2
                }
                rem.startsWith("nk") -> {
                    sb.append("ŋk")
                    i += 2
                }
                rem.startsWith("qu") -> {
                    sb.append("kw")
                    i += 2
                }
                rem.startsWith("ck") -> {
                    sb.append('k')
                    i += 2
                }
                // English vowel digraphs
                rem.startsWith("ee") || rem.startsWith("ea") -> {
                    sb.append("iː")
                    i += 2
                }
                rem.startsWith("oo") -> {
                    sb.append("uː")
                    i += 2
                }
                rem.startsWith("ai") || rem.startsWith("ay") -> {
                    sb.append("eɪ")
                    i += 2
                }
                rem.startsWith("oa") -> {
                    sb.append("oʊ")
                    i += 2
                }
                rem.startsWith("oi") || rem.startsWith("oy") -> {
                    sb.append("ɔɪ")
                    i += 2
                }
                rem.startsWith("ou") || rem.startsWith("ow") -> {
                    sb.append(if (i + 2 == len && rem.startsWith("ow")) "oʊ" else "aʊ")
                    i += 2
                }
                rem.startsWith("au") || rem.startsWith("aw") -> {
                    sb.append("ɔː")
                    i += 2
                }
                rem.startsWith("er") || rem.startsWith("ir") || rem.startsWith("ur") -> {
                    sb.append('ɚ')
                    i += 2
                }
                rem.startsWith("ar") -> {
                    sb.append("ɑːɹ")
                    i += 2
                }
                rem.startsWith("or") -> {
                    sb.append("ɔːɹ")
                    i += 2
                }
                else -> {
                    val c = w[i]
                    val next = w.getOrNull(i + 1)
                    val afterNext = w.getOrNull(i + 2)
                    // Silent final -e in VCe pattern (e.g., make, time, home, name)
                    if (c == 'e' && i == len - 1 && len > 3 &&
                        w[i - 1] !in "aeiouy" && w[i - 2] in "aeiou"
                    ) {
                        i++
                        continue
                    }
                    // Duplicate double consonant (ll -> l, tt -> t, ss -> s)
                    if (next == c && c in "bcdfglmnprstz") {
                        i++
                        continue
                    }
                    val isMagicE = next != null && next !in "aeiouyw" && afterNext == 'e' && i + 3 == len
                    when (c) {
                        'a' -> sb.append(
                            if (isMagicE) {
                                "eɪ"
                            } else if (i == len - 1) {
                                "ə"
                            } else {
                                "æ"
                            },
                        )
                        'e' -> sb.append(
                            if (isMagicE) {
                                "iː"
                            } else if (i == len - 1 && len <= 3) {
                                "iː"
                            } else {
                                "ɛ"
                            },
                        )
                        'i' -> sb.append(if (isMagicE) "aɪ" else "ɪ")
                        'o' -> sb.append(if (isMagicE || i == len - 1) "oʊ" else "ɑː")
                        'u' -> sb.append(if (isMagicE) "juː" else "ʌ")
                        'y' -> sb.append(
                            when {
                                i == 0 -> "j"
                                i == len - 1 && len <= 3 -> "aɪ"
                                i == len - 1 -> "i"
                                else -> "ɪ"
                            },
                        )
                        'c' -> sb.append(if (next in listOf('e', 'i', 'y')) 's' else 'k')
                        'g' -> sb.append(if (next in listOf('e', 'i', 'y')) "dʒ" else "ɡ")
                        'j' -> sb.append("dʒ")
                        'r' -> sb.append('ɹ')
                        'x' -> sb.append("ks")
                        'q' -> sb.append('k')
                        else -> sb.append(c)
                    }
                    i++
                }
            }
        }
        val raw = sb.toString()
        if (len >= 4 && !raw.contains('ˈ') && raw.isNotEmpty()) {
            return "ˈ$raw"
        }
        return raw
    }

    companion object {
        private val spanishNativeWords = setOf(
            "hola", "gracias", "amigo", "amiga", "amigos", "amigas", "buenos", "dias", "días",
            "buenas", "tardes", "noches", "por", "favor", "adios", "adiós", "hasta", "luego",
            "pronto", "nada", "mucho", "gusto", "donde", "dónde", "esta", "está", "estan", "están",
            "como", "cómo", "estas", "estás", "bien", "muy", "señor", "señora", "señorita",
            "que", "qué", "tal", "feliz", "cumpleaños", "casa", "agua", "comida", "tiempo",
            "sol", "luna", "gato", "perro", "uno", "dos", "tres", "cuatro", "cinco",
            "hermano", "hermana", "padre", "madre", "hijo", "hija", "vida", "amor", "mundo",
            "bueno", "buena", "claro", "habla", "hablas", "español", "comprende", "entiende",
            "saludos", "abuela", "abuelo", "playa", "ciudad", "vino", "cerveza", "café", "pan",
            "sí", "si", "porqué", "porque", "bonito", "bonita", "hermoso", "hermosa",
            "dinero", "mañana", "ayer", "hoy", "siempre", "nunca", "quiero", "puedo", "tengo",
            "hacer", "decir", "saber", "ir", "venir", "ver", "dar", "hombre", "mujer", "niño", "niña",
        )

        private val frenchNativeWords = setOf(
            "bonjour", "salut", "merci", "beaucoup", "s'il", "vous", "plaît", "plait",
            "au", "revoir", "bonne", "nuit", "journée", "journee", "soirée", "soiree",
            "ça", "va", "ca", "oui", "non", "ami", "amie", "français", "francais",
            "bienvenue", "rien", "monsieur", "madame", "mademoiselle", "comment", "allez",
            "enchanté", "enchante", "pardon", "santé", "sante",
        )

        private val germanNativeWords = setOf(
            "hallo", "guten", "tag", "morgen", "abend", "nacht", "tschüss", "tschuss",
            "danke", "bitte", "nein", "auf", "wiedersehen", "gehts", "geht's",
            "freund", "deutsch", "schön", "schon", "prosit", "prost",
        )

        private val italianNativeWords = setOf(
            "ciao", "buongiorno", "buonasera", "grazie", "prego", "arrivederci",
            "amico", "amica", "bella", "bello", "italiano", "salve",
        )

        // Permissive Apache-2.0 core English IPA lexicon for natural conversational speech.
        private val ENGLISH_CORE_LEXICON = mapOf(
            "a" to "ə",
            "about" to "əˈbaʊt",
            "above" to "əˈbʌv",
            "across" to "əˈkɹɔːs",
            "actually" to "ˈæktʃuəli",
            "ada" to "ˈeɪdə",
            "after" to "ˈæftɚ",
            "again" to "əˈɡɛn",
            "against" to "əˈɡɛnst",
            "ai" to "ˌeɪˈaɪ",
            "all" to "ɔːl",
            "almost" to "ˈɔːlmoʊst",
            "also" to "ˈɔːlsoʊ",
            "always" to "ˈɔːlweɪz",
            "am" to "æm",
            "amazing" to "əˈmeɪzɪŋ",
            "an" to "æn",
            "and" to "ænd",
            "another" to "əˈnʌðɚ",
            "answer" to "ˈænsɚ",
            "any" to "ˈɛni",
            "anything" to "ˈɛniˌθɪŋ",
            "app" to "æp",
            "are" to "ɑːɹ",
            "around" to "əˈɹaʊnd",
            "artificial" to "ˌɑːɹtɪˈfɪʃəl",
            "as" to "æz",
            "ask" to "æsk",
            "assistant" to "əˈsɪstənt",
            "at" to "æt",
            "awesome" to "ˈɔːsəm",
            "back" to "bæk",
            "be" to "biː",
            "because" to "bɪˈkɔːz",
            "been" to "bɪn",
            "before" to "bɪˈfɔːɹ",
            "being" to "ˈbiːɪŋ",
            "best" to "bɛst",
            "better" to "ˈbɛtɚ",
            "between" to "bɪˈtwiːn",
            "big" to "bɪɡ",
            "both" to "boʊθ",
            "built" to "bɪlt",
            "but" to "bʌt",
            "by" to "baɪ",
            "called" to "kɔːld",
            "can" to "kæn",
            "cannot" to "ˈkænɑːt",
            "can't" to "kænt",
            "celsius" to "ˈsɛlsiəs",
            "century" to "ˈsɛntʃɚi",
            "change" to "tʃeɪndʒ",
            "check" to "tʃɛk",
            "checking" to "ˈtʃɛkɪŋ",
            "city" to "ˈsɪti",
            "clear" to "klɪɹ",
            "close" to "kloʊz",
            "cloud" to "klaʊd",
            "code" to "koʊd",
            "come" to "kʌm",
            "computer" to "kəmˈpjuːtɚ",
            "computers" to "kəmˈpjuːtɚz",
            "concept" to "ˈkɑːnsɛpt",
            "considered" to "kənˈsɪdɚd",
            "contributed" to "kənˈtɹɪbjuːtɪd",
            "cool" to "kuːl",
            "coffee" to "ˈkɔːfi",
            "cute" to "kjuːt",
            "could" to "kʊd",
            "couldn't" to "ˈkʊdənt",
            "create" to "kɹiˈeɪt",
            "created" to "kɹiˈeɪtɪd",
            "current" to "ˈkɜːɹənt",
            "currently" to "ˈkɜːɹəntli",
            "data" to "ˈdeɪtə",
            "day" to "deɪ",
            "days" to "deɪz",
            "degrees" to "dɪˈɡɹiːz",
            "development" to "dɪˈvɛləpmənt",
            "device" to "dɪˈvaɪs",
            "did" to "dɪd",
            "didn't" to "ˈdɪdənt",
            "different" to "ˈdɪfɚənt",
            "do" to "duː",
            "does" to "dʌz",
            "doesn't" to "ˈdʌzənt",
            "doing" to "ˈduːɪŋ",
            "done" to "dʌn",
            "don't" to "doʊnt",
            "down" to "daʊn",
            "download" to "ˈdaʊnloʊd",
            "each" to "iːtʃ",
            "early" to "ˈɜːli",
            "earth" to "ɜːθ",
            "easy" to "ˈiːzi",
            "edge" to "ɛdʒ",
            "eight" to "eɪt",
            "england" to "ˈɪŋɡlənd",
            "enjoy" to "ɪnˈdʒɔɪ",
            "english" to "ˈɪŋɡlɪʃ",
            "enough" to "ɪˈnʌf",
            "even" to "ˈiːvən",
            "every" to "ˈɛvɹi",
            "everything" to "ˈɛvɹiˌθɪŋ",
            "example" to "ɪɡˈzæmpəl",
            "excited" to "ɪkˈsaɪtɪd",
            "fact" to "fækt",
            "far" to "fɑːɹ",
            "fast" to "fæst",
            "favorite" to "ˈfeɪvɚɪt",
            "feel" to "fiːl",
            "few" to "fjuː",
            "find" to "faɪnd",
            "fine" to "faɪn",
            "first" to "fɜːst",
            "five" to "faɪv",
            "food" to "fuːd",
            "for" to "fɔːɹ",
            "found" to "faʊnd",
            "four" to "fɔːɹ",
            "friend" to "fɹɛnd",
            "from" to "fɹʌm",
            "full" to "fʊl",
            "fun" to "fʌn",
            "funny" to "ˈfʌni",
            "future" to "ˈfjuːtʃɚ",
            "get" to "ɡɛt",
            "give" to "ɡɪv",
            "go" to "ɡoʊ",
            "going" to "ˈɡoʊɪŋ",
            "good" to "ɡʊd",
            "got" to "ɡɑːt",
            "great" to "ɡɹeɪt",
            "glad" to "ɡlæd",
            "had" to "hæd",
            "happening" to "ˈhæpənɪŋ",
            "happy" to "ˈhæpi",
            "has" to "hæz",
            "have" to "hæv",
            "having" to "ˈhævɪŋ",
            "he" to "hiː",
            "hear" to "hɪɹ",
            "hello" to "həˈloʊ",
            "help" to "hɛlp",
            "her" to "hɜː",
            "here" to "hɪɹ",
            "hey" to "heɪ",
            "hi" to "haɪ",
            "high" to "haɪ",
            "him" to "hɪm",
            "his" to "hɪz",
            "history" to "ˈhɪstɚi",
            "home" to "hoʊm",
            "hour" to "ˈaʊɚ",
            "hours" to "ˈaʊɚz",
            "how" to "haʊ",
            "however" to "haʊˈɛvɚ",
            "human" to "ˈhjuːmən",
            "hundred" to "ˈhʌndɹəd",
            "i" to "aɪ",
            "i'm" to "aɪm",
            "if" to "ɪf",
            "important" to "ɪmˈpɔːɹtənt",
            "in" to "ɪn",
            "including" to "ɪnˈkluːdɪŋ",
            "information" to "ˌɪnfɚˈmeɪʃən",
            "intelligence" to "ɪnˈtɛlɪdʒəns",
            "into" to "ˈɪntuː",
            "is" to "ɪz",
            "isn't" to "ˈɪzənt",
            "it" to "ɪt",
            "it's" to "ɪts",
            "its" to "ɪts",
            "just" to "dʒʌst",
            "keep" to "kiːp",
            "know" to "noʊ",
            "known" to "noʊn",
            "language" to "ˈlæŋɡwɪdʒ",
            "large" to "lɑːɹdʒ",
            "last" to "læst",
            "late" to "leɪt",
            "later" to "ˈleɪtɚ",
            "learn" to "lɜːn",
            "let" to "lɛt",
            "life" to "laɪf",
            "like" to "laɪk",
            "line" to "laɪn",
            "listen" to "ˈlɪsən",
            "listening" to "ˈlɪsənɪŋ",
            "little" to "ˈlɪtəl",
            "live" to "lɪv",
            "local" to "ˈloʊkəl",
            "long" to "lɔːŋ",
            "look" to "lʊk",
            "lovelace" to "ˈlʌvleɪs",
            "love" to "lʌv",
            "lovely" to "ˈlʌvli",
            "made" to "meɪd",
            "make" to "meɪk",
            "many" to "ˈmɛni",
            "mathematician" to "ˌmæθəməˈtɪʃən",
            "may" to "meɪ",
            "me" to "miː",
            "mean" to "miːn",
            "means" to "miːnz",
            "meaning" to "ˈmiːnɪŋ",
            "mechanical" to "məˈkænɪkəl",
            "might" to "maɪt",
            "minute" to "ˈmɪnɪt",
            "minutes" to "ˈmɪnɪts",
            "model" to "ˈmɑːdəl",
            "more" to "mɔːɹ",
            "morning" to "ˈmɔːɹnɪŋ",
            "most" to "moʊst",
            "much" to "mʌtʃ",
            "music" to "ˈmjuːzɪk",
            "must" to "mʌst",
            "my" to "maɪ",
            "name" to "neɪm",
            "natural" to "ˈnætʃɚəl",
            "need" to "niːd",
            "never" to "ˈnɛvɚ",
            "new" to "nuː",
            "news" to "nuːz",
            "next" to "nɛkst",
            "nice" to "naɪs",
            "night" to "naɪt",
            "nineteenth" to "ˌnaɪnˈtiːnθ",
            "no" to "noʊ",
            "not" to "nɑːt",
            "now" to "naʊ",
            "number" to "ˈnʌmbɚ",
            "of" to "ʌv",
            "off" to "ɔːf",
            "offline" to "ˈɔːflaɪn",
            "often" to "ˈɔːfən",
            "okay" to "ˌoʊˈkeɪ",
            "old" to "oʊld",
            "on" to "ɑːn",
            "one" to "wʌn",
            "online" to "ˌɑːnˈlaɪn",
            "only" to "ˈoʊnli",
            "open" to "ˈoʊpən",
            "or" to "ɔːɹ",
            "other" to "ˈʌðɚ",
            "our" to "ˈaʊɚ",
            "out" to "aʊt",
            "over" to "ˈoʊvɚ",
            "own" to "oʊn",
            "part" to "pɑːɹt",
            "people" to "ˈpiːpəl",
            "percent" to "pɚˈsɛnt",
            "phone" to "foʊn",
            "phrase" to "fɹeɪz",
            "phrases" to "ˈfɹeɪzɪz",
            "pioneer" to "ˌpaɪəˈnɪɹ",
            "pioneering" to "ˌpaɪəˈnɪɹɪŋ",
            "place" to "pleɪs",
            "play" to "pleɪ",
            "please" to "pliːz",
            "power" to "ˈpaʊɚ",
            "practice" to "ˈpɹæktɪs",
            "pretty" to "ˈpɹɪti",
            "private" to "ˈpɹaɪvət",
            "privately" to "ˈpɹaɪvətli",
            "programmer" to "ˈpɹoʊɡɹæmɚ",
            "pronounce" to "pɹəˈnaʊns",
            "pronounced" to "pɹəˈnaʊnst",
            "pronunciation" to "pɹəˌnʌnsiˈeɪʃən",
            "question" to "ˈkwɛstʃən",
            "quick" to "kwɪk",
            "quickly" to "ˈkwɪkli",
            "quiet" to "ˈkwaɪət",
            "rain" to "ɹeɪn",
            "read" to "ɹiːd",
            "ready" to "ˈɹɛdi",
            "real" to "ɹiːəl",
            "really" to "ˈɹɪli",
            "right" to "ɹaɪt",
            "run" to "ɹʌn",
            "running" to "ˈɹʌnɪŋ",
            "said" to "sɛd",
            "same" to "seɪm",
            "say" to "seɪ",
            "says" to "sɛz",
            "science" to "ˈsaɪəns",
            "second" to "ˈsɛkənd",
            "see" to "siː",
            "seven" to "ˈsɛvən",
            "she" to "ʃiː",
            "short" to "ʃɔːɹt",
            "should" to "ʃʊd",
            "show" to "ʃoʊ",
            "six" to "sɪks",
            "small" to "smɔːl",
            "so" to "soʊ",
            "some" to "sʌm",
            "something" to "ˈsʌmθɪŋ",
            "sorry" to "ˈsɑːɹi",
            "sound" to "saʊnd",
            "spanish" to "ˈspænɪʃ",
            "speak" to "spiːk",
            "speaking" to "ˈspiːkɪŋ",
            "start" to "stɑːɹt",
            "started" to "ˈstɑːɹtɪd",
            "still" to "stɪl",
            "stop" to "stɑːp",
            "story" to "ˈstɔːɹi",
            "sun" to "sʌn",
            "sunny" to "ˈsʌni",
            "super" to "ˈsuːpɚ",
            "sweet" to "swiːt",
            "sure" to "ʃʊɹ",
            "switch" to "swɪtʃ",
            "system" to "ˈsɪstəm",
            "take" to "teɪk",
            "talk" to "tɔːk",
            "tell" to "tɛl",
            "temperature" to "ˈtɛmpɚətʃɚ",
            "ten" to "tɛn",
            "thank" to "θæŋk",
            "thanks" to "θæŋks",
            "that" to "ðæt",
            "the" to "ðə",
            "their" to "ðɛɹ",
            "them" to "ðɛm",
            "then" to "ðɛn",
            "there" to "ðɛɹ",
            "these" to "ðiːz",
            "they" to "ðeɪ",
            "thing" to "θɪŋ",
            "things" to "θɪŋz",
            "think" to "θɪŋk",
            "thinking" to "ˈθɪŋkɪŋ",
            "this" to "ðɪs",
            "those" to "ðoʊz",
            "though" to "ðoʊ",
            "thought" to "θɔːt",
            "three" to "θɹiː",
            "through" to "θɹuː",
            "time" to "taɪm",
            "to" to "tuː",
            "today" to "təˈdeɪ",
            "together" to "təˈɡɛðɚ",
            "tomorrow" to "təˈmɑːɹoʊ",
            "too" to "tuː",
            "try" to "tɹaɪ",
            "turn" to "tɜːn",
            "two" to "tuː",
            "under" to "ˈʌndɚ",
            "understand" to "ˌʌndɚˈstænd",
            "up" to "ʌp",
            "us" to "ʌs",
            "use" to "juːz",
            "used" to "juːzd",
            "user" to "ˈjuːzɚ",
            "using" to "ˈjuːzɪŋ",
            "verbaedge" to "ˈvɜːbəˌɛdʒ",
            "very" to "ˈvɛɹi",
            "visionary" to "ˈvɪʒəˌnɛɹi",
            "voice" to "vɔɪs",
            "wait" to "weɪt",
            "want" to "wɑːnt",
            "was" to "wʌz",
            "water" to "ˈwɔːtɚ",
            "way" to "weɪ",
            "we" to "wiː",
            "weather" to "ˈwɛðɚ",
            "web" to "wɛb",
            "welcome" to "ˈwɛlkəm",
            "well" to "wɛl",
            "went" to "wɛnt",
            "were" to "wɜː",
            "what" to "wʌt",
            "when" to "wɛn",
            "where" to "wɛɹ",
            "which" to "wɪtʃ",
            "while" to "waɪl",
            "who" to "huː",
            "why" to "waɪ",
            "will" to "wɪl",
            "wind" to "wɪnd",
            "with" to "wɪð",
            "without" to "wɪˈðaʊt",
            "word" to "wɜːd",
            "words" to "wɜːdz",
            "work" to "wɜːk",
            "working" to "ˈwɜːkɪŋ",
            "world" to "wɜːld",
            "would" to "wʊd",
            "write" to "ɹaɪt",
            "year" to "jɪɹ",
            "years" to "jɪɹz",
            "yes" to "jɛs",
            "yesterday" to "ˈjɛstɚdeɪ",
            "you" to "juː",
            "your" to "jʊɹ",
            "you're" to "jʊɹ",
            "zero" to "ˈzɪɹoʊ",
        )
    }
}
