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

package com.verbaedge.assistant.nativebridge

import java.io.Closeable
import java.util.concurrent.atomic.AtomicLong

data class WhisperTranscriptResult(
    val detectedLanguage: String,
    val topProbability: Float,
    val secondProbability: Float,
    val transcript: String,
)

class WhisperEngine : Closeable {
    companion object {
        init {
            System.loadLibrary("verba_whisper")
        }
    }

    private val handle = AtomicLong(0L)

    val isLoaded: Boolean
        get() = handle.get() != 0L

    fun load(modelPath: String): Boolean {
        close()
        val ptr = nativeCreate(modelPath)
        handle.set(ptr)
        return ptr != 0L
    }

    fun isMultilingual(): Boolean {
        val ptr = handle.get()
        return ptr != 0L && nativeIsMultilingual(ptr)
    }

    fun transcribePoolFiltered(
        pcmFloat: FloatArray,
        nSamples: Int,
        nThreads: Int,
        allowedLanguages: Array<String>,
        sessionLangHint: String,
        allowShortContinuityHint: Boolean = true,
    ): WhisperTranscriptResult {
        val ptr = handle.get()
        if (ptr == 0L || nSamples <= 0) {
            return WhisperTranscriptResult(sessionLangHint, 0f, 0f, "")
        }
        val raw = nativeTranscribePoolFiltered(
            handle = ptr,
            pcmFloat = pcmFloat,
            nSamples = nSamples,
            nThreads = nThreads,
            allowedLangs = allowedLanguages,
            sessionLangHint = sessionLangHint,
            allowShortContinuityHint = allowShortContinuityHint,
        ) ?: return WhisperTranscriptResult(sessionLangHint, 0f, 0f, "")

        val decoded = String(raw, Charsets.UTF_8)
        val parts = decoded.split('\t', limit = 4)
        return if (parts.size == 4) {
            WhisperTranscriptResult(
                detectedLanguage = parts[0].ifBlank { sessionLangHint },
                topProbability = parts[1].toFloatOrNull() ?: 0f,
                secondProbability = parts[2].toFloatOrNull() ?: 0f,
                transcript = parts[3].trim(),
            )
        } else {
            WhisperTranscriptResult(sessionLangHint, 0f, 0f, decoded.trim())
        }
    }

    fun requestAbort() {
        val ptr = handle.get()
        if (ptr != 0L) nativeRequestAbort(ptr)
    }

    override fun close() {
        val ptr = handle.getAndSet(0L)
        if (ptr != 0L) nativeRelease(ptr)
    }

    private external fun nativeCreate(modelPath: String): Long
    private external fun nativeIsMultilingual(handle: Long): Boolean
    private external fun nativeTranscribePoolFiltered(
        handle: Long,
        pcmFloat: FloatArray,
        nSamples: Int,
        nThreads: Int,
        allowedLangs: Array<String>,
        sessionLangHint: String,
        allowShortContinuityHint: Boolean,
    ): ByteArray?
    private external fun nativeRequestAbort(handle: Long)
    private external fun nativeRelease(handle: Long)
}
