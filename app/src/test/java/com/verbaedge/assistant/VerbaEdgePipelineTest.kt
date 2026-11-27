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

package com.verbaedge.assistant

import com.google.common.truth.Truth.assertThat
import com.verbaedge.assistant.core.model.SupportedLanguages
import com.verbaedge.assistant.core.model.VerbaLicenseBom
import com.verbaedge.assistant.orchestrator.LanguageStateMachine
import com.verbaedge.assistant.orchestrator.SentenceChunker
import com.verbaedge.assistant.orchestrator.TagParser
import com.verbaedge.assistant.storage.ModelProvisioner
import com.verbaedge.assistant.tts.PermissivePhonemizer
import com.verbaedge.assistant.tts.TextNormalizer
import com.verbaedge.assistant.tts.VoiceRegistry
import com.verbaedge.assistant.web.GroundingIntent
import com.verbaedge.assistant.web.IntentRouter
import com.verbaedge.assistant.web.WebSecurityValidator
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.runBlocking
import org.junit.Test
import java.io.File
import kotlin.io.path.createTempDirectory

class VerbaEdgePipelineTest {

    @Test
    fun intentRouter_routesWeatherWikiLiveAndOfflineDeterministically() {
        val weatherEs = IntentRouter.classify("¿Qué tiempo hace hoy en Madrid?")
        assertThat(weatherEs.intent).isEqualTo(GroundingIntent.WEATHER)
        assertThat(weatherEs.extractedLocation).isEqualTo("Madrid")

        val wiki = IntentRouter.classify("Who is Ada Lovelace?")
        assertThat(wiki.intent).isEqualTo(GroundingIntent.WIKI_FACT)
        assertThat(wiki.sanitizedQuery).isEqualTo("Ada Lovelace")

        val langSwitch = IntentRouter.classify("Speak to me in Spanish from now on")
        assertThat(langSwitch.intent).isEqualTo(GroundingIntent.OFFLINE_CHAT)
        assertThat(langSwitch.isTutorRequest).isFalse()

        val tutorEs = IntentRouter.classify("Teach me Spanish")
        assertThat(tutorEs.intent).isEqualTo(GroundingIntent.OFFLINE_CHAT)
        assertThat(tutorEs.isTutorRequest).isTrue()

        val liveNews = IntentRouter.classify("What is the latest news on Android 17?")
        assertThat(liveNews.intent).isEqualTo(GroundingIntent.LIVE_WEB)
    }

    @Test
    fun webSecurityValidator_enforcesHttpsOnWanAndAllowsRfc1918WhenEnabled() {
        assertThat(WebSecurityValidator.normalizeAndValidateBaseUrl("http://public-searx.org", allowLanHttp = true))
            .isNull()
        assertThat(WebSecurityValidator.normalizeAndValidateBaseUrl("https://public-searx.org/", allowLanHttp = false))
            .isEqualTo("https://public-searx.org")
        assertThat(WebSecurityValidator.normalizeAndValidateBaseUrl("http://192.168.1.50:8080", allowLanHttp = false))
            .isNull()
        assertThat(WebSecurityValidator.normalizeAndValidateBaseUrl("http://192.168.1.50:8080", allowLanHttp = true))
            .isEqualTo("http://192.168.1.50:8080")
        assertThat(WebSecurityValidator.normalizeAndValidateBaseUrl("http://10.0.0.12:8888", allowLanHttp = true))
            .isEqualTo("http://10.0.0.12:8888")
    }

    @Test
    fun textNormalizer_andPhonemizer_expandNumbersAndProduceCodepointsWithoutEspeak() {
        val normalizedEs = TextNormalizer.normalizeForSpeech("Hoy hace 24 °C y 80% de **humedad**.", "es")
        assertThat(normalizedEs).contains("grados Celsius")
        assertThat(normalizedEs).contains("por ciento")
        assertThat(normalizedEs).doesNotContain("**")

        val phonemizer = PermissivePhonemizer()
        val codepoints = phonemizer.textToPhonemeCodepoints("Hola amigo", "es")
        assertThat(codepoints).hasLength(1)
        assertThat(codepoints[0].size).isGreaterThan(5)

        val enCps = phonemizer.textToPhonemeCodepoints("Ada Lovelace is a visionary computer programmer", "en")
        assertThat(enCps).hasLength(1)
        val enIpa = String(enCps[0], 0, enCps[0].size)
        // Must emit English IPA (schwa/rhotic/ash) rather than raw Spanish-like ASCII letters
        assertThat(enIpa).contains("ə")
        assertThat(enIpa).contains("ɚ")

        val mixedCps = phonemizer.textToPhonemeCodepoints("Hola means hi", "en")
        assertThat(mixedCps).hasLength(1)
        val mixedIpa = String(mixedCps[0], 0, mixedCps[0].size)
        // "Hola" in English context must be phonemized as native Spanish "ola" (silent 'h')
        assertThat(mixedIpa).contains("ola")
    }

    @Test
    fun tagParser_andSentenceChunker_extractLanguageEarlyAndSplitCleanClauses() = runBlocking {
        var resolvedLang = ""
        val parser = TagParser("en") { resolvedLang = it }

        val p1 = parser.acceptChunk("[lang:")
        val p2 = parser.acceptChunk("es] Hola ")
        val p3 = parser.acceptChunk("mundo. ¿Cómo estás hoy?")

        assertThat(resolvedLang).isEqualTo("es")
        assertThat(p1).isEmpty()
        assertThat(p2).isEqualTo("Hola ")

        val channel = Channel<String>(capacity = 4)
        val chunker = SentenceChunker()
        chunker.pushText(p2 + p3, channel)
        chunker.flush(channel)
        channel.close()

        val sentences = mutableListOf<String>()
        for (s in channel) {
            sentences += s
        }
        assertThat(sentences).containsExactly("Hola mundo.", "¿Cómo estás hoy?").inOrder()

        var fallbackTested = ""
        val parserXx = TagParser("en") { fallbackTested = it }
        parserXx.acceptChunk("[lang:xx] Paris is the capital")
        assertThat(fallbackTested).isEqualTo("en")
        assertThat(parserXx.resolvedLanguage).isEqualTo("en")
    }

    @Test
    fun textNormalizer_stripsEmojisAndCleansSpeech() {
        val withEmoji = TextNormalizer.normalizeForSpeech("Hello! 👋 How are you doing today? • Item 1…", "en")
        assertThat(withEmoji).doesNotContain("👋")
        assertThat(withEmoji).doesNotContain("•")
        assertThat(withEmoji).doesNotContain("…")
        assertThat(withEmoji).contains("Hello! How are you doing today?")
    }

    @Test
    fun languageStateMachine_systemPromptDirectsActiveLanguageWithoutXx() {
        val sm = LanguageStateMachine("en")
        val systemPrompt = sm.buildSystemPrompt()
        assertThat(systemPrompt).contains("[lang:en]")
        assertThat(systemPrompt).doesNotContain("[lang:xx]")
        assertThat(systemPrompt).contains("[web_facts]")

        assertThat(sm.detectTextLanguage("Hola, ¿cómo estás?")).isEqualTo("es")
        assertThat(sm.detectTextLanguage("Bonjour comment ça va")).isEqualTo("fr")
        assertThat(sm.detectTextLanguage("Switch to Spanish")).isEqualTo("es")
        assertThat(sm.detectTextLanguage("What is the weather today?")).isEqualTo("en")
        assertThat(sm.detectTextLanguage("Hola means hi")).isEqualTo("en")
        assertThat(sm.detectTextLanguage("What does gracias mean?")).isEqualTo("en")
    }

    @Test
    fun languageStateMachine_formatsContractPromptEnvelope() {
        val sm = LanguageStateMachine("en")
        val prompt = sm.wrapUserTurn(
            sttLang = "es",
            transcript = "¿Qué tiempo hace?",
            webFactsBlock = "1. [Open-Meteo] Madrid: 22 °C",
        )
        assertThat(prompt).startsWith("[stt_lang:es][session_lang:en]")
        assertThat(prompt).contains("[web_facts]")
    }

    @Test
    fun sentenceChunker_preservesDecimalsAndStripsThinkBlocksAcrossDeltas() = runBlocking {
        val channel = Channel<String>(capacity = 8)
        val chunker = SentenceChunker()
        chunker.pushText("<think>internal ", channel)
        chunker.pushText("reasoning</think>Pi equals 3.14159 approx. ", channel)
        chunker.pushText("Ready for voice output.", channel)
        chunker.flush(channel)
        channel.close()

        val sentences = mutableListOf<String>()
        for (s in channel) {
            sentences += s
        }
        assertThat(sentences).containsExactly(
            "Pi equals 3.14159 approx.",
            "Ready for voice output.",
        ).inOrder()
    }

    @Test
    fun multilingualVoices_andPermissiveLicenseBom_coverNineLanguagesWithoutGpl() {
        val phonemizer = PermissivePhonemizer()
        val registeredLanguages = VoiceRegistry.defaultSpecs.map { it.languageCode }.toSet()
        for (lang in SupportedLanguages.all) {
            assertThat(registeredLanguages).contains(lang.code)
            val cps = phonemizer.textToPhonemeCodepoints("Test 12%", lang.code)
            assertThat(cps[0].isNotEmpty()).isTrue()
        }
        for (entry in VerbaLicenseBom.entries) {
            assertThat(entry.license.uppercase()).doesNotContain("GPL")
        }
    }

    @Test
    fun repairPiperTokensIfNeeded_padsMissingVocabSlotsToMatchNumSymbols() {
        val dir = createTempDirectory("piper-token-test").toFile()
        try {
            File(dir, "model.onnx.json").writeText(
                """
                {
                  "num_symbols": 7,
                  "phoneme_id_map": {
                    "_": [0],
                    "^": [1],
                    "$": [2],
                    " ": [3],
                    "aɪ": [4]
                  }
                }
                """.trimIndent(),
            )
            // Simulate legacy truncated tokens.txt + multi-codepoint diphthong
            File(dir, "tokens.txt").writeText("_ 0\n^ 1\n$ 2\n  3\naɪ 4\n")

            ModelProvisioner.repairPiperTokensIfNeeded(dir)

            val lines = File(dir, "tokens.txt").readLines().filter { it.isNotBlank() }
            assertThat(lines).hasSize(7)
            assertThat(lines[0]).isEqualTo("_ 0")
            assertThat(lines[3]).isEqualTo("  3")
            // Multi-codepoint 'aɪ' and unmapped slots must become single PUA codepoints
            assertThat(lines[4]).isEqualTo("${'\uE004'} 4")
            assertThat(lines[5]).isEqualTo("${'\uE005'} 5")
            assertThat(lines[6]).isEqualTo("${'\uE006'} 6")

            // Verify ONNX metadata protobuf injection is idempotent and embeds sample_rate
            val fakeOnnx = File(dir, "model.onnx")
            fakeOnnx.writeBytes(ByteArray(2048) { 0x42 })
            ModelProvisioner.repairPiperOnnxMetadataIfNeeded(dir)
            val updatedSize = fakeOnnx.length()
            assertThat(updatedSize).isGreaterThan(2048L)
            assertThat(File(dir, ".sherpa_onnx_meta_v1").exists()).isTrue()

            // Calling again must not re-append
            ModelProvisioner.repairPiperOnnxMetadataIfNeeded(dir)
            assertThat(fakeOnnx.length()).isEqualTo(updatedSize)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun writingTools_andVoiceModes_haveValidContractSpecifications() {
        val tools = com.verbaedge.assistant.core.model.WritingToolType.entries
        assertThat(tools).hasSize(5)
        assertThat(tools.map { it.title }).containsExactly(
            "Proofread",
            "Professional",
            "Casual",
            "Concise",
            "Spanish",
        ).inOrder()
        assertThat(tools.map { it.badge }).containsExactly(
            "✨",
            "💼",
            "💬",
            "✂️",
            "🇪🇸",
        ).inOrder()

        val modes = com.verbaedge.assistant.core.model.AssistantVoiceMode.entries
        assertThat(modes).hasSize(2)
        assertThat(modes.map { it.title }).containsExactly("Voice Companion", "Smart Dictate").inOrder()
        assertThat(modes.map { it.badge }).containsExactly("Live", "Rambler").inOrder()

        assertThat(com.verbaedge.assistant.audio.AudioCaptureManager.SAMPLE_RATE_HZ).isEqualTo(16_000)
        assertThat(com.verbaedge.assistant.audio.AudioCaptureManager.WINDOW_SAMPLES).isEqualTo(512)
    }

    @Test
    fun ramblerCleaner_removesDisfluencies_repetitionsAndFalseStartsInstantly() {
        val cleaner = com.verbaedge.assistant.orchestrator.RamblerCleaner

        assertThat(cleaner.needsCleaning("Um uh what does Buenos Dias mean")).isTrue()
        assertThat(cleaner.clean("Um uh what does Buenos Dias mean"))
            .isEqualTo("What does Buenos Dias mean?")

        assertThat(cleaner.needsCleaning("I I think the the app is great")).isTrue()
        assertThat(cleaner.clean("I I think the the app is great"))
            .isEqualTo("I think the app is great.")

        assertThat(cleaner.clean("three tickets no wait four tickets to Madrid"))
            .isEqualTo("Four tickets to Madrid.")

        assertThat(cleaner.clean("este bueno cómo estás"))
            .isEqualTo("Cómo estás?")

        assertThat(cleaner.needsCleaning("Hello world")).isFalse()
        assertThat(cleaner.clean("Hello world"))
            .isEqualTo("Hello world.")
    }
}
