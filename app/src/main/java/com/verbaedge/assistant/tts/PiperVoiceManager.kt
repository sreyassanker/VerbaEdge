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

import android.os.SystemClock
import android.util.Log
import com.k2fsa.sherpa.onnx.GenerationConfig
import com.k2fsa.sherpa.onnx.OfflineTts
import com.k2fsa.sherpa.onnx.OfflineTtsConfig
import com.k2fsa.sherpa.onnx.OfflineTtsModelConfig
import com.k2fsa.sherpa.onnx.OfflineTtsVitsModelConfig
import com.verbaedge.assistant.core.model.MemoryWatermark
import com.verbaedge.assistant.storage.ModelProvisioner
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.io.Closeable
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

class PiperVoiceManager(
    private val ttsRootDir: File,
    private val ioScope: CoroutineScope,
) : Closeable {
    private val ttsMutex = Mutex()
    private val phonemizer = PermissivePhonemizer()
    private val abortFlag = AtomicBoolean(false)

    // Strict LRU-1 default; optional LRU-2 only when Profile A + GREEN watermark
    private val loadedVoices = LinkedHashMap<String, OfflineTts>(2, 0.75f, true)
    private var activeLocale: String = ""
    private var prewarmJob: Job? = null

    @Volatile
    var lastSwapMs: Long = 0L
        private set

    fun currentLocale(): String = activeLocale

    fun prepareLanguageAsync(
        langCode: String,
        allowDualCache: Boolean,
        memoryWatermark: MemoryWatermark,
    ) {
        val locale = VoiceRegistry.localeForLanguage(langCode)
        if (locale == activeLocale && loadedVoices.containsKey(locale)) return
        prewarmJob?.cancel()
        prewarmJob = ioScope.launch(Dispatchers.IO) {
            ensureVoiceLoaded(locale, allowDualCache, memoryWatermark)
        }
    }

    suspend fun ensureVoiceLoaded(
        locale: String,
        allowDualCache: Boolean,
        memoryWatermark: MemoryWatermark,
    ): OfflineTts? = ttsMutex.withLock {
        val targetLocale = resolveAvailableLocale(locale) ?: return@withLock null
        loadedVoices[targetLocale]?.let { existing ->
            activeLocale = targetLocale
            return@withLock existing
        }

        val startMs = SystemClock.elapsedRealtime()
        val maxCached = if (allowDualCache && memoryWatermark == MemoryWatermark.GREEN) 2 else 1

        // Always release oldest voice BEFORE allocating next OfflineTts when at capacity.
        while (loadedVoices.size >= maxCached && loadedVoices.isNotEmpty()) {
            val oldestKey = loadedVoices.entries.first().key
            val evicted = loadedVoices.remove(oldestKey)
            evicted?.release()
        }

        val voiceDir = File(ttsRootDir, targetLocale)
        ModelProvisioner.repairPiperTokensIfNeeded(voiceDir)
        ModelProvisioner.repairPiperOnnxMetadataIfNeeded(voiceDir)
        val modelFile = File(voiceDir, "model.onnx")
        val tokensFile = File(voiceDir, "tokens.txt")
        val lexiconFile = File(voiceDir, "lexicon.txt").takeIf { it.exists() }
        if (!modelFile.exists() || !tokensFile.exists()) {
            Log.w("VerbaPiper", "Missing Piper files in ${voiceDir.absolutePath}")
            return@withLock null
        }

        phonemizer.loadModelLexiconAndTokens(tokensFile, lexiconFile)

        val vitsConfig = OfflineTtsVitsModelConfig(
            model = modelFile.absolutePath,
            lexicon = lexiconFile?.absolutePath ?: "",
            tokens = tokensFile.absolutePath,
            dataDir = "", // Strictly zero GPL espeak-ng dataDir!
            noiseScale = 0.333f, // Silky smooth, warm natural voice matching Gemini Live / ChatGPT
            noiseScaleW = 0.8f, // Natural phoneme duration cadence
            lengthScale = 1.0f,
        )
        val config = OfflineTtsConfig(
            model = OfflineTtsModelConfig(
                vits = vitsConfig,
                numThreads = 3,
                debug = false,
                provider = "cpu",
            ),
            maxNumSentences = 1,
            silenceScale = 0.20f,
        )

        val tts = try {
            OfflineTts(assetManager = null, config = config)
        } catch (t: Throwable) {
            Log.e("VerbaPiper", "Failed to initialize OfflineTts for $targetLocale", t)
            null
        }
        if (tts != null) {
            loadedVoices[targetLocale] = tts
            activeLocale = targetLocale
            lastSwapMs = SystemClock.elapsedRealtime() - startMs
            Log.i("VerbaPiper", "Loaded OfflineTts $targetLocale sampleRate=${tts.sampleRate()} swapMs=$lastSwapMs")
        }
        tts
    }

    suspend fun synthesizeStreaming(
        text: String,
        langCode: String,
        allowDualCache: Boolean,
        memoryWatermark: MemoryWatermark,
        speed: Float = 1.05f,
        onSamplesChunk: (samples: FloatArray, sampleRateHz: Int) -> Unit,
    ): Boolean {
        abortFlag.set(false)
        val locale = VoiceRegistry.localeForLanguage(langCode)
        val tts = ensureVoiceLoaded(locale, allowDualCache, memoryWatermark) ?: return false
        val rate = tts.sampleRate()
        val voiceDir = File(ttsRootDir, activeLocale)
        val hasLexicon = File(voiceDir, "lexicon.txt").exists()

        val genConfig = if (hasLexicon && langCode in setOf("ja", "zh")) {
            GenerationConfig(speed = speed, sid = 0)
        } else {
            val codepoints = phonemizer.textToPhonemeCodepoints(text, langCode)
            if (codepoints.isEmpty()) {
                Log.w("VerbaPiper", "Empty phonemeCodepoints for lang=$langCode textLen=${text.length}")
                return false
            }
            GenerationConfig(
                speed = speed,
                sid = 0,
                phonemeCodepoints = codepoints,
            )
        }

        val inputArg = if (genConfig.phonemeCodepoints != null) "" else TextNormalizer.normalizeForSpeech(text, langCode)
        val synthStartMs = SystemClock.elapsedRealtime()
        var emittedSamples = 0
        try {
            val audio = tts.generateWithConfig(
                text = inputArg,
                config = genConfig,
            )
            if (!abortFlag.get()) {
                val samples = audio.samples
                val outRate = if (audio.sampleRate > 0) audio.sampleRate else rate
                if (samples.isNotEmpty()) {
                    emittedSamples = samples.size
                    onSamplesChunk(samples, outRate)
                    Log.i(
                        "VerbaPiper",
                        "Synthesized ${samples.size} samples at ${outRate}Hz in ${SystemClock.elapsedRealtime() - synthStartMs}ms ($activeLocale)",
                    )
                }
            }
        } catch (t: Throwable) {
            Log.e("VerbaPiper", "Piper synthesis failed for locale=$activeLocale", t)
            return false
        }
        if (emittedSamples == 0 && !abortFlag.get()) {
            Log.w("VerbaPiper", "Piper produced 0 samples for locale=$activeLocale text='$text'")
        }
        return !abortFlag.get() && emittedSamples > 0
    }

    suspend fun synthesizeOnce(
        text: String,
        langCode: String,
        allowDualCache: Boolean,
        memoryWatermark: MemoryWatermark,
    ): Pair<FloatArray, Int>? {
        val locale = VoiceRegistry.localeForLanguage(langCode)
        val tts = ensureVoiceLoaded(locale, allowDualCache, memoryWatermark) ?: return null
        val rate = tts.sampleRate()
        val codepoints = phonemizer.textToPhonemeCodepoints(text, langCode)
        val audio = tts.generateWithConfig(
            text = "",
            config = GenerationConfig(speed = 1.05f, phonemeCodepoints = codepoints, sid = 0),
        )
        return audio.samples to rate
    }

    suspend fun reloadCachedVoices() = ttsMutex.withLock {
        loadedVoices.values.forEach { it.release() }
        loadedVoices.clear()
        activeLocale = ""
    }

    fun requestAbort() {
        abortFlag.set(true)
    }

    private fun resolveAvailableLocale(preferred: String): String? {
        if (File(ttsRootDir, "$preferred/model.onnx").exists()) return preferred
        if (File(ttsRootDir, "en_US/model.onnx").exists()) return "en_US"
        val firstDir = ttsRootDir.listFiles()?.firstOrNull { File(it, "model.onnx").exists() }
        return firstDir?.name
    }

    override fun close() {
        prewarmJob?.cancel()
        loadedVoices.values.forEach { runCatching { it.release() } }
        loadedVoices.clear()
        activeLocale = ""
    }
}
