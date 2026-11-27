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

package com.verbaedge.assistant.storage

import android.content.Context
import android.net.Uri
import android.os.SystemClock
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.tts.VoiceRegistry
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.coroutineContext

data class VerifiedArtifactSpec(
    val id: String,
    val label: String,
    val relativePath: String,
    val url: String,
    val expectedSizeBytes: Long,
    val piperConfigUrl: String? = null,
)

data class DownloadTelemetry(
    val downloadedBytes: Long,
    val totalBytes: Long,
    val speedBytesPerSec: Long,
    val fraction: Float,
)

@Singleton
class ModelProvisioner @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    val modelsRoot: File = File(context.filesDir, "models")
    val llmDir: File = File(modelsRoot, "llm")
    val sttDir: File = File(modelsRoot, "stt")
    val vadDir: File = File(modelsRoot, "vad")
    val ttsDir: File = File(modelsRoot, "tts")

    private val json = Json { ignoreUnknownKeys = true }

    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    init {
        llmDir.mkdirs()
        sttDir.mkdirs()
        vadDir.mkdirs()
        ttsDir.mkdirs()
    }

    fun sileroVadFile(): File = File(vadDir, "silero_vad.onnx")

    fun sttModelFile(profile: ModelProfile): File = File(sttDir, profile.sttFileName)

    fun llmModelFile(profile: ModelProfile): File = File(llmDir, profile.llmFileName)

    fun scanProvisionedStatus(): ProvisionedModelsStatus {
        val hasVad = sileroVadFile().exists() && sileroVadFile().length() > 400_000L
        val hasTiny = File(sttDir, "ggml-tiny-q5_1.bin").let { it.exists() && it.length() > 25_000_000L }
        val hasBase = File(sttDir, "ggml-base-q5_1.bin").let { it.exists() && it.length() > 50_000_000L }
        val hasQwen08b = File(llmDir, ModelProfile.PROFILE_A_QWEN35_0_8B.llmFileName).let {
            it.exists() && it.length() > 400_000_000L
        }
        val hasQwen15b = File(llmDir, ModelProfile.PROFILE_B_QWEN25_1_5B.llmFileName).let {
            it.exists() && it.length() > 700_000_000L
        }
        ttsDir.listFiles()?.forEach { dir ->
            if (dir.isDirectory) {
                repairPiperTokensIfNeeded(dir)
                repairPiperOnnxMetadataIfNeeded(dir)
            }
        }
        val installedVoices = VoiceRegistry.scanInstalled(ttsDir)
            .filter { it.isInstalled }
            .map { it.locale }
            .toSet()

        val diskBytes = walkSize(modelsRoot)
        return ProvisionedModelsStatus(
            hasVad = hasVad,
            hasWhisperTiny = hasTiny,
            hasWhisperBase = hasBase,
            hasQwen08b = hasQwen08b,
            hasQwen15b = hasQwen15b,
            installedVoiceLocales = installedVoices,
            totalDiskMb = diskBytes / (1024L * 1024L),
        )
    }

    fun isSafeModelTarget(relativePath: String): Boolean {
        val lower = relativePath.lowercase()
        if (lower.contains("mmproj") || lower.contains("vision")) return false
        if (lower.startsWith("stt/") && (lower.contains(".en.") || lower.endsWith(".en.bin"))) return false
        return !relativePath.contains("..")
    }

    suspend fun importFromUri(
        uri: Uri,
        targetRelativePath: String,
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            require(isSafeModelTarget(targetRelativePath)) {
                "Rejected unsafe or unsupported model filename: $targetRelativePath"
            }
            val dest = File(modelsRoot, targetRelativePath)
            dest.parentFile?.mkdirs()
            val temp = File(dest.parentFile, "${dest.name}.tmp")
            context.contentResolver.openInputStream(uri)?.use { input ->
                temp.outputStream().use { out ->
                    input.copyTo(out, bufferSize = 65_536)
                }
            } ?: error("Cannot open selected file")
            if (dest.exists()) dest.delete()
            check(temp.renameTo(dest)) { "Failed to finalize model file" }
            dest
        }
    }

    suspend fun downloadArtifact(
        spec: VerifiedArtifactSpec,
        onProgress: (DownloadTelemetry) -> Unit,
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            require(isSafeModelTarget(spec.relativePath)) {
                "Rejected unsupported artifact: ${spec.relativePath}"
            }
            val dest = File(modelsRoot, spec.relativePath)
            dest.parentFile?.mkdirs()

            if (spec.id == "tts_en_US") {
                val jsonFile = File(dest.parentFile, "model.onnx.json")
                if (jsonFile.exists() && runCatching { jsonFile.readText(Charsets.UTF_8).contains("\"lessac\"") }.getOrDefault(false)) {
                    dest.delete()
                    jsonFile.delete()
                    File(dest.parentFile, "tokens.txt").delete()
                    File(dest.parentFile, ".sherpa_onnx_meta_v1").delete()
                    File(dest.parentFile, "${dest.name}.part").delete()
                }
            }

            val minValidBytes = (spec.expectedSizeBytes * 0.85).toLong().coerceAtLeast(10_000L)
            if (dest.exists() && dest.length() >= minValidBytes) {
                ensurePiperTokensIfNeeded(spec, dest)
                onProgress(DownloadTelemetry(dest.length(), dest.length(), 0L, 1.0f))
                return@withContext Result.success(dest)
            }
            if (dest.exists() && dest.length() < minValidBytes) {
                dest.delete()
            }

            val partFile = File(dest.parentFile, "${dest.name}.part")
            var lastError: Throwable? = null

            for (attempt in 1..4) {
                coroutineContext.ensureActive()
                try {
                    val existingBytes = if (partFile.exists()) partFile.length() else 0L
                    val reqBuilder = Request.Builder()
                        .url(spec.url)
                        .header("User-Agent", "VerbaEdge/1.0")
                        .header("Connection", "keep-alive")
                    if (existingBytes > 0L) {
                        reqBuilder.header("Range", "bytes=$existingBytes-")
                    }

                    downloadClient.newCall(reqBuilder.build()).execute().use { resp ->
                        if (resp.code == 416) {
                            // Server indicates partial offset exceeds file length; restart cleanly if mismatched.
                            if (partFile.length() >= minValidBytes) {
                                if (dest.exists()) dest.delete()
                                check(partFile.renameTo(dest)) { "Failed to commit downloaded artifact" }
                                ensurePiperTokensIfNeeded(spec, dest)
                                onProgress(DownloadTelemetry(dest.length(), dest.length(), 0L, 1.0f))
                                return@withContext Result.success(dest)
                            } else {
                                partFile.delete()
                                error("HTTP 416 invalid range for ${spec.label}")
                            }
                        }

                        check(resp.isSuccessful) { "HTTP ${resp.code} downloading ${spec.label}" }
                        val body = resp.body ?: error("Empty download body")
                        val isPartial = resp.code == 206 && existingBytes > 0L
                        val startOffset = if (isPartial) existingBytes else 0L
                        val contentLen = body.contentLength()
                        val totalBytes = when {
                            contentLen > 0L -> startOffset + contentLen
                            else -> spec.expectedSizeBytes
                        }

                        var copied = startOffset
                        var windowBytes = 0L
                        var windowStartMs = SystemClock.elapsedRealtime()
                        var lastUiEmitMs = 0L
                        val buf = ByteArray(65_536)

                        onProgress(
                            DownloadTelemetry(
                                downloadedBytes = copied,
                                totalBytes = totalBytes,
                                speedBytesPerSec = 0L,
                                fraction = (copied.toFloat() / totalBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 0.99f),
                            ),
                        )

                        body.byteStream().use { input ->
                            FileOutputStream(partFile, isPartial).use { output ->
                                while (true) {
                                    coroutineContext.ensureActive()
                                    val read = input.read(buf)
                                    if (read < 0) break
                                    output.write(buf, 0, read)
                                    copied += read
                                    windowBytes += read

                                    val now = SystemClock.elapsedRealtime()
                                    val elapsedSinceUi = now - lastUiEmitMs
                                    if (elapsedSinceUi >= 250L) {
                                        val speedElapsed = (now - windowStartMs).coerceAtLeast(1L)
                                        val speedBps = (windowBytes * 1000L) / speedElapsed
                                        if (speedElapsed >= 2_000L) {
                                            windowBytes = 0L
                                            windowStartMs = now
                                        }
                                        lastUiEmitMs = now
                                        val frac = (copied.toFloat() / totalBytes.coerceAtLeast(1L).toFloat()).coerceIn(0f, 0.99f)
                                        onProgress(DownloadTelemetry(copied, totalBytes, speedBps, frac))
                                    }
                                }
                                output.flush()
                            }
                        }

                        check(copied >= minValidBytes && (contentLen <= 0L || copied >= totalBytes - 1024L)) {
                            "Incomplete download (${copied / (1024 * 1024)} MB received); retrying…"
                        }
                    }

                    if (dest.exists()) dest.delete()
                    check(partFile.renameTo(dest)) { "Failed to commit downloaded artifact" }
                    ensurePiperTokensIfNeeded(spec, dest)
                    onProgress(DownloadTelemetry(dest.length(), dest.length(), 0L, 1.0f))
                    return@withContext Result.success(dest)
                } catch (ce: CancellationException) {
                    throw ce
                } catch (t: Throwable) {
                    lastError = t
                    if (attempt < 4) {
                        delay(1_200L * attempt)
                    }
                }
            }
            Result.failure(lastError ?: IllegalStateException("Download failed for ${spec.label}"))
        } catch (ce: CancellationException) {
            throw ce
        } catch (t: Throwable) {
            Result.failure(t)
        }
    }

    private fun ensurePiperTokensIfNeeded(spec: VerifiedArtifactSpec, modelFile: File) {
        val configUrl = spec.piperConfigUrl ?: return
        val voiceDir = modelFile.parentFile ?: return
        val jsonFile = File(voiceDir, "model.onnx.json")
        if (!jsonFile.exists() || jsonFile.length() < 32L) {
            val req = Request.Builder()
                .url(configUrl)
                .header("User-Agent", "VerbaEdge/1.0")
                .build()
            downloadClient.newCall(req).execute().use { resp ->
                check(resp.isSuccessful) { "HTTP ${resp.code} downloading voice config" }
                val rawJson = resp.body?.string() ?: error("Empty voice config")
                jsonFile.writeText(rawJson, Charsets.UTF_8)
            }
        }
        repairPiperTokensIfNeeded(voiceDir, json)
        repairPiperOnnxMetadataIfNeeded(voiceDir, json)
    }

    companion object {
        private val sharedJson = Json { ignoreUnknownKeys = true }

        /**
         * sherpa-onnx `OfflineTtsVitsModel::Init` requires ORT `metadata_props` keys
         * (`model_type`, `comment=piper`, `sample_rate`, `n_speakers`, `has_espeak`) in `model.onnx`,
         * which upstream `rhasspy/piper-voices` ONNX exports omit. Appends protobuf field 14
         * (`metadata_props`) cleanly onto `model.onnx` when absent — taking < 1 ms with zero
         * weight rewrites and keeping zero GPL dependencies.
         */
        fun repairPiperOnnxMetadataIfNeeded(
            voiceDir: File,
            jsonParser: Json = sharedJson,
        ) {
            val modelFile = File(voiceDir, "model.onnx")
            val jsonFile = File(voiceDir, "model.onnx.json")
            val markerFile = File(voiceDir, ".sherpa_onnx_meta_v1")
            if (!modelFile.exists() || modelFile.length() < 1024L || !jsonFile.exists() || markerFile.exists()) {
                return
            }

            runCatching {
                val tailLen = minOf(8192L, modelFile.length()).toInt()
                val tailBytes = ByteArray(tailLen)
                RandomAccessFile(modelFile, "r").use { raf ->
                    raf.seek(modelFile.length() - tailLen)
                    raf.readFully(tailBytes)
                }
                val markerKey = "sample_rate".encodeToByteArray()
                if (containsSubarray(tailBytes, markerKey)) {
                    markerFile.writeText("already_present\n", Charsets.UTF_8)
                    return
                }

                val root = jsonParser.parseToJsonElement(jsonFile.readText(Charsets.UTF_8)).jsonObject
                val audio = root["audio"]?.jsonObject
                val sampleRate = audio?.get("sample_rate")?.jsonPrimitive?.intOrNull ?: 22050
                val nSpeakers = root["num_speakers"]?.jsonPrimitive?.intOrNull ?: 1
                val inference = root["inference"]?.jsonObject
                val noiseScale = inference?.get("noise_scale")?.jsonPrimitive?.contentOrNull ?: "0.667"
                val noiseScaleW = inference?.get("noise_w")?.jsonPrimitive?.contentOrNull ?: "0.8"
                val lengthScale = inference?.get("length_scale")?.jsonPrimitive?.contentOrNull ?: "1.0"
                val language = root["language"]?.jsonObject?.get("name_english")?.jsonPrimitive?.contentOrNull
                    ?: "English"
                val voice = root["espeak"]?.jsonObject?.get("voice")?.jsonPrimitive?.contentOrNull ?: "en-us"
                val phonemeMap = root["phoneme_id_map"]?.jsonObject
                val padId = phonemeMap?.get("_")?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull ?: 0
                val bosId = phonemeMap?.get("^")?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull ?: 1
                val eosId = phonemeMap?.get("$")?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull ?: 2

                val props = linkedMapOf(
                    "model_type" to "vits",
                    "comment" to "piper",
                    "language" to language,
                    "voice" to voice,
                    "sample_rate" to sampleRate.toString(),
                    "n_speakers" to nSpeakers.toString(),
                    "has_espeak" to "0",
                    "add_blank" to "0",
                    "pad_id" to padId.toString(),
                    "bos_id" to bosId.toString(),
                    "eos_id" to eosId.toString(),
                    "noise_scale" to noiseScale,
                    "noise_scale_w" to noiseScaleW,
                    "length_scale" to lengthScale,
                )

                val out = ByteArrayOutputStream(512)
                for ((k, v) in props) {
                    val keyBytes = k.encodeToByteArray()
                    val valBytes = v.encodeToByteArray()
                    val entry = ByteArrayOutputStream(keyBytes.size + valBytes.size + 8)
                    // StringStringEntryProto.key = 1 (wire type 2 -> tag 0x0A)
                    entry.write(0x0A)
                    writeVarint(entry, keyBytes.size)
                    entry.write(keyBytes)
                    // StringStringEntryProto.value = 2 (wire type 2 -> tag 0x12)
                    entry.write(0x12)
                    writeVarint(entry, valBytes.size)
                    entry.write(valBytes)
                    val entryBytes = entry.toByteArray()

                    // ModelProto.metadata_props = 14 (wire type 2 -> tag (14 << 3) | 2 = 0x72)
                    out.write(0x72)
                    writeVarint(out, entryBytes.size)
                    out.write(entryBytes)
                }

                FileOutputStream(modelFile, true).use { fos ->
                    fos.write(out.toByteArray())
                    fos.flush()
                }
                markerFile.writeText("sample_rate=$sampleRate\n", Charsets.UTF_8)
            }
        }

        private fun writeVarint(out: ByteArrayOutputStream, value: Int) {
            var v = value
            while ((v and 0x7F.inv()) != 0) {
                out.write((v and 0x7F) or 0x80)
                v = v ushr 7
            }
            out.write(v and 0x7F)
        }

        private fun containsSubarray(haystack: ByteArray, needle: ByteArray): Boolean {
            if (needle.isEmpty() || haystack.size < needle.size) return false
            outer@ for (i in 0..(haystack.size - needle.size)) {
                for (j in needle.indices) {
                    if (haystack[i + j] != needle[j]) continue@outer
                }
                return true
            }
            return false
        }

        /**
         * sherpa-onnx `ReadPiperTokens` requires `tokens.txt` line count to match `num_symbols`
         * from `model.onnx.json` verbatim. Generates missing padding IDs `<pad_N> N` cleanly so
         * both newly downloaded and previously cached Piper voices pass native validation.
         */
        fun repairPiperTokensIfNeeded(
            voiceDir: File,
            jsonParser: Json = sharedJson,
        ) {
            val jsonFile = File(voiceDir, "model.onnx.json")
            val tokensFile = File(voiceDir, "tokens.txt")
            if (!jsonFile.exists() || jsonFile.length() < 32L) return

            runCatching {
                val root = jsonParser.parseToJsonElement(jsonFile.readText(Charsets.UTF_8)).jsonObject
                val map = root["phoneme_id_map"]?.jsonObject ?: return
                val numSymbols = root["num_symbols"]?.jsonPrimitive?.intOrNull ?: 0

                val idToSymbol = HashMap<Int, String>(map.size)
                var maxId = -1
                for ((symbol, idArray) in map) {
                    val id = idArray.jsonArray.firstOrNull()?.jsonPrimitive?.intOrNull ?: continue
                    if (symbol.isNotEmpty() && !symbol.contains('\n') && !symbol.contains('\r')) {
                        if (!idToSymbol.containsKey(id)) {
                            idToSymbol[id] = symbol
                        }
                        if (id > maxId) maxId = id
                    }
                }
                if (idToSymbol.isEmpty()) return

                val targetCount = maxOf(numSymbols, maxId + 1)
                val existingText = if (tokensFile.exists()) tokensFile.readText(Charsets.UTF_8) else ""
                val existingValidLines = if (existingText.isNotEmpty()) {
                    existingText.lineSequence()
                        .filter { it.isNotBlank() }
                        .toList()
                } else {
                    emptyList()
                }
                val allSingleCodepoints = existingValidLines.all { line ->
                    val sp = line.lastIndexOf(' ')
                    sp > 0 && line.substring(0, sp).let { sym ->
                        !sym.startsWith("<pad_") && sym.codePointCount(0, sym.length) == 1
                    }
                }
                if (existingValidLines.size == targetCount && allSingleCodepoints) return

                val lines = ArrayList<String>(targetCount)
                for (id in 0 until targetCount) {
                    // sherpa-onnx ReadPiperTokens strictly requires every line token to be 1 UTF-8 codepoint.
                    // Multi-codepoint phonemes (e.g. diphthongs "aɪ", "eɪ") & empty slots get unique PUA codepoints.
                    val rawSym = idToSymbol[id]
                    val sym = if (rawSym != null && rawSym.codePointCount(0, rawSym.length) == 1) {
                        rawSym
                    } else {
                        ('\uE000'.code + id).toChar().toString()
                    }
                    lines.add("$sym $id")
                }

                val tmp = File(voiceDir, "tokens.txt.tmp")
                tmp.writeText(lines.joinToString("\n") + "\n", Charsets.UTF_8)
                if (tokensFile.exists()) tokensFile.delete()
                tmp.renameTo(tokensFile)
            }
        }
    }

    fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(65_536)
        file.inputStream().use { input ->
            while (true) {
                val r = input.read(buf)
                if (r < 0) break
                digest.update(buf, 0, r)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun buildDownloadManifestForPreset(
        profile: ModelProfile,
        languages: Set<String>,
    ): List<VerifiedArtifactSpec> {
        val list = mutableListOf(
            VerifiedArtifactSpec(
                id = "silero_vad",
                label = "Silero VAD (MIT)",
                relativePath = "vad/silero_vad.onnx",
                url = "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/silero_vad.onnx",
                expectedSizeBytes = 643_854L,
            ),
            VerifiedArtifactSpec(
                id = "stt_${profile.sttFileName}",
                label = profile.sttDisplayName,
                relativePath = "stt/${profile.sttFileName}",
                url = "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/${profile.sttFileName}",
                expectedSizeBytes = if (profile.sttFileName.contains("base")) 59_700_000L else 32_152_673L,
            ),
        )

        when (profile) {
            ModelProfile.PROFILE_A_QWEN35_0_8B -> list.add(
                VerifiedArtifactSpec(
                    id = "qwen35_08b",
                    label = "Qwen3.5-0.8B Q4_K_M",
                    relativePath = "llm/${profile.llmFileName}",
                    url = "https://huggingface.co/unsloth/Qwen3.5-0.8B-GGUF/resolve/main/Qwen3.5-0.8B-Q4_K_M.gguf",
                    expectedSizeBytes = 532_517_120L,
                ),
            )
            ModelProfile.PROFILE_B_QWEN25_1_5B,
            ModelProfile.PROFILE_C_WHISPER_BASE_SWAP,
            -> list.add(
                VerifiedArtifactSpec(
                    id = "qwen25_15b",
                    label = "Qwen2.5-1.5B IQ4_XS",
                    relativePath = "llm/${profile.llmFileName}",
                    url = "https://huggingface.co/bartowski/Qwen2.5-1.5B-Instruct-GGUF/resolve/main/Qwen2.5-1.5B-Instruct-IQ4_XS.gguf",
                    expectedSizeBytes = 896_000_000L,
                ),
            )
        }

        val targetLangs = languages.ifEmpty { setOf("en") }
        for (lang in targetLangs) {
            piperSpecForLocale(VoiceRegistry.localeForLanguage(lang))?.let { list.add(it) }
        }
        return list
    }

    fun downloadSpecForVoiceLocale(locale: String): VerifiedArtifactSpec? = piperSpecForLocale(locale)

    private fun piperSpecForLocale(locale: String): VerifiedArtifactSpec? = when (locale) {
        "en_US" -> VerifiedArtifactSpec(
            id = "tts_en_US",
            label = "Amy · 20s Female Voice (22 kHz)",
            relativePath = "tts/en_US/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/medium/en_US-amy-medium.onnx",
            expectedSizeBytes = 63_201_294L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/en/en_US/amy/medium/en_US-amy-medium.onnx.json",
        )
        "es_ES" -> VerifiedArtifactSpec(
            id = "tts_es_ES",
            label = "Piper ES-ES Voice (Sharvard · Female)",
            relativePath = "tts/es_ES/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/es/es_ES/sharvard/medium/es_ES-sharvard-medium.onnx",
            expectedSizeBytes = 63_200_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/es/es_ES/sharvard/medium/es_ES-sharvard-medium.onnx.json",
        )
        "fr_FR" -> VerifiedArtifactSpec(
            id = "tts_fr_FR",
            label = "Piper FR-FR Voice",
            relativePath = "tts/fr_FR/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/fr/fr_FR/siwis/low/fr_FR-siwis-low.onnx",
            expectedSizeBytes = 52_000_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/fr/fr_FR/siwis/low/fr_FR-siwis-low.onnx.json",
        )
        "de_DE" -> VerifiedArtifactSpec(
            id = "tts_de_DE",
            label = "Piper DE-DE Voice",
            relativePath = "tts/de_DE/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/de/de_DE/thorsten/low/de_DE-thorsten-low.onnx",
            expectedSizeBytes = 54_000_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/de/de_DE/thorsten/low/de_DE-thorsten-low.onnx.json",
        )
        "pt_BR" -> VerifiedArtifactSpec(
            id = "tts_pt_BR",
            label = "Piper PT-BR Voice",
            relativePath = "tts/pt_BR/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/pt/pt_BR/faber/medium/pt_BR-faber-medium.onnx",
            expectedSizeBytes = 62_000_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/pt/pt_BR/faber/medium/pt_BR-faber-medium.onnx.json",
        )
        "it_IT" -> VerifiedArtifactSpec(
            id = "tts_it_IT",
            label = "Piper IT-IT Voice",
            relativePath = "tts/it_IT/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/it/it_IT/paola/medium/it_IT-paola-medium.onnx",
            expectedSizeBytes = 62_000_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/it/it_IT/paola/medium/it_IT-paola-medium.onnx.json",
        )
        "hi_IN" -> VerifiedArtifactSpec(
            id = "tts_hi_IN",
            label = "Piper HI-IN Voice",
            relativePath = "tts/hi_IN/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/hi/hi_IN/rohan/medium/hi_IN-rohan-medium.onnx",
            expectedSizeBytes = 63_000_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/hi/hi_IN/rohan/medium/hi_IN-rohan-medium.onnx.json",
        )
        "zh_CN" -> VerifiedArtifactSpec(
            id = "tts_zh_CN",
            label = "Piper ZH-CN Voice",
            relativePath = "tts/zh_CN/model.onnx",
            url = "https://huggingface.co/rhasspy/piper-voices/resolve/main/zh/zh_CN/huayan/medium/zh_CN-huayan-medium.onnx",
            expectedSizeBytes = 63_000_000L,
            piperConfigUrl = "https://huggingface.co/rhasspy/piper-voices/resolve/main/zh/zh_CN/huayan/medium/zh_CN-huayan-medium.onnx.json",
        )
        else -> null
    }

    private fun walkSize(dir: File): Long {
        if (!dir.exists()) return 0L
        var sum = 0L
        dir.walkTopDown().forEach { if (it.isFile) sum += it.length() }
        return sum
    }
}
