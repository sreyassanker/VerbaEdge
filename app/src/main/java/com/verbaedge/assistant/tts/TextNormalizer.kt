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

import java.util.Locale

object TextNormalizer {
    private val markdownRegex = Regex("[*_`~#>]+")
    private val urlRegex = Regex("https?://\\S+")
    private val multiSpaceRegex = Regex("\\s+")
    private val langTagRegex = Regex("\\[lang:[a-zA-Z]{2}\\]\\s*")
    private val thinkBlockRegex = Regex("<think>.*?</think>", RegexOption.DOT_MATCHES_ALL)
    private val emojiRegex = Regex("[\\x{1F000}-\\x{1FAFF}]|[\\x{2600}-\\x{27BF}]")
    private val bulletRegex = Regex("[•·]|(?:^|\\s)[\\-–—]\\s+")
    private val quoteRegex = Regex("[\"“”«»]")
    private val ellipsisRegex = Regex("\\.{3,}|…")
    private val percentRegex = Regex("(\\d+(?:[.,]\\d+)?)\\s*%")
    private val tempCRegex = Regex("(-?\\d+(?:[.,]\\d+)?)\\s*°\\s*[Cc]\\b")
    private val tempFRegex = Regex("(-?\\d+(?:[.,]\\d+)?)\\s*°\\s*[Ff]\\b")
    private val currencyUsdRegex = Regex("\\$\\s*(\\d+(?:[.,]\\d+)?)")
    private val currencyEurRegex = Regex("€\\s*(\\d+(?:[.,]\\d+)?)")
    private val integerRegex = Regex("\\b\\d{1,6}\\b")

    fun normalizeForSpeech(rawText: String, langCode: String): String {
        val lang = langCode.lowercase(Locale.ROOT)
        var text = rawText
            .replace(thinkBlockRegex, " ")
            .replace(langTagRegex, "")
            .replace(urlRegex, "")
            .replace(ellipsisRegex, ".")

        text = tempCRegex.replace(text) { m ->
            val unit = when (lang) {
                "es" -> "grados Celsius"
                "fr" -> "degrés Celsius"
                "de" -> "Grad Celsius"
                "pt" -> "graus Celsius"
                "it" -> "gradi Celsius"
                else -> "degrees Celsius"
            }
            "${m.groupValues[1]} $unit"
        }

        text = tempFRegex.replace(text) { m ->
            val unit = when (lang) {
                "es" -> "grados Fahrenheit"
                "fr" -> "degrés Fahrenheit"
                "de" -> "Grad Fahrenheit"
                else -> "degrees Fahrenheit"
            }
            "${m.groupValues[1]} $unit"
        }

        text = text
            .replace(emojiRegex, "")
            .replace(markdownRegex, " ")
            .replace(quoteRegex, "")
            .replace(bulletRegex, " ")

        text = percentRegex.replace(text) { m ->
            val unit = when (lang) {
                "es" -> "por ciento"
                "fr" -> "pour cent"
                "de" -> "Prozent"
                "pt" -> "por cento"
                "it" -> "per cento"
                else -> "percent"
            }
            "${m.groupValues[1]} $unit"
        }

        text = currencyUsdRegex.replace(text) { m ->
            val unit = when (lang) {
                "es" -> "dólares"
                "fr" -> "dollars"
                "de" -> "Dollar"
                else -> "dollars"
            }
            "${m.groupValues[1]} $unit"
        }

        text = currencyEurRegex.replace(text) { m ->
            val unit = when (lang) {
                "es" -> "euros"
                "fr" -> "euros"
                "de" -> "Euro"
                else -> "euros"
            }
            "${m.groupValues[1]} $unit"
        }

        text = integerRegex.replace(text) { m ->
            val n = m.value.toIntOrNull() ?: return@replace m.value
            if (n in 0..9999) numberToWords(n, lang) else m.value
        }

        return text.replace(multiSpaceRegex, " ").trim()
    }

    private fun numberToWords(n: Int, lang: String): String = when (lang) {
        "es" -> spanishNumber(n)
        "fr" -> frenchNumber(n)
        "de" -> germanNumber(n)
        else -> englishNumber(n)
    }

    private fun englishNumber(n: Int): String {
        val ones = arrayOf(
            "zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine",
            "ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen",
            "seventeen", "eighteen", "nineteen",
        )
        val tens = arrayOf("", "", "twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")
        return when {
            n < 20 -> ones[n]
            n < 100 -> tens[n / 10] + if (n % 10 != 0) " ${ones[n % 10]}" else ""
            n < 1000 -> "${ones[n / 100]} hundred" + if (n % 100 != 0) " ${englishNumber(n % 100)}" else ""
            else -> "${englishNumber(n / 1000)} thousand" + if (n % 1000 != 0) " ${englishNumber(n % 1000)}" else ""
        }
    }

    private fun spanishNumber(n: Int): String {
        val ones = arrayOf(
            "cero", "uno", "dos", "tres", "cuatro", "cinco", "seis", "siete", "ocho", "nueve",
            "diez", "once", "doce", "trece", "catorce", "quince", "dieciséis",
            "diecisiete", "dieciocho", "diecinueve",
        )
        val tens = arrayOf("", "", "veinte", "treinta", "cuarenta", "cincuenta", "sesenta", "setenta", "ochenta", "noventa")
        return when {
            n < 20 -> ones[n]
            n == 20 -> "veinte"
            n < 30 -> "veinti${ones[n % 10]}"
            n < 100 -> tens[n / 10] + if (n % 10 != 0) " y ${ones[n % 10]}" else ""
            n == 100 -> "cien"
            n < 1000 -> {
                val hundreds = arrayOf("", "ciento", "doscientos", "trescientos", "cuatrocientos", "quinientos", "seiscientos", "setecientos", "ochocientos", "novecientos")
                hundreds[n / 100] + if (n % 100 != 0) " ${spanishNumber(n % 100)}" else ""
            }
            else -> if (n / 1000 == 1) {
                "mil" + if (n % 1000 != 0) " ${spanishNumber(n % 1000)}" else ""
            } else {
                "${spanishNumber(n / 1000)} mil" + if (n % 1000 != 0) " ${spanishNumber(n % 1000)}" else ""
            }
        }
    }

    private fun frenchNumber(n: Int): String {
        val ones = arrayOf(
            "zéro", "un", "deux", "trois", "quatre", "cinq", "six", "sept", "huit", "neuf",
            "dix", "onze", "douze", "treize", "quatorze", "quinze", "seize", "dix-sept", "dix-huit", "dix-neuf",
        )
        val tens = arrayOf("", "", "vingt", "trente", "quarante", "cinquante", "soixante", "soixante", "quatre-vingt", "quatre-vingt")
        return when {
            n < 20 -> ones[n]
            n < 70 -> tens[n / 10] + if (n % 10 != 0) " ${ones[n % 10]}" else ""
            n < 80 -> "soixante-${ones[n - 60]}"
            n < 100 -> "quatre-vingt" + if (n % 20 != 0) "-${ones[n % 20]}" else ""
            else -> n.toString()
        }
    }

    private fun germanNumber(n: Int): String {
        val ones = arrayOf(
            "null", "eins", "zwei", "drei", "vier", "fünf", "sechs", "sieben", "acht", "neun",
            "zehn", "elf", "zwölf", "dreizehn", "vierzehn", "fünfzehn", "sechzehn", "siebzehn", "achtzehn", "neunzehn",
        )
        val tens = arrayOf("", "", "zwanzig", "dreißig", "vierzig", "fünfzig", "sechzig", "siebzig", "achtzig", "neunzig")
        return when {
            n < 20 -> ones[n]
            n < 100 -> if (n % 10 == 0) tens[n / 10] else "${ones[n % 10]}und${tens[n / 10]}"
            else -> n.toString()
        }
    }
}
