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

fun interface LlamaTokenCallback {
    fun onUtf8Bytes(bytes: ByteArray)
}

object NativeMemUtils {
    init {
        System.loadLibrary("verba_llama")
    }

    external fun nativeReadProcRssAndHwmKb(): LongArray

    fun readVmRssAndHwmMb(): Pair<Long, Long> {
        val kb = runCatching { nativeReadProcRssAndHwmKb() }.getOrNull()
        return if (kb != null && kb.size >= 2) {
            (kb[0] / 1024L) to (kb[1] / 1024L)
        } else {
            0L to 0L
        }
    }
}

class LlamaEngine : Closeable {
    companion object {
        init {
            System.loadLibrary("verba_llama")
        }
    }

    private val handle = AtomicLong(0L)
    private val engineLock = Any()

    val isLoaded: Boolean
        get() = handle.get() != 0L

    fun load(modelPath: String, nCtx: Int, nThreads: Int, nThreadsBatch: Int): Boolean = synchronized(engineLock) {
        closeInternal()
        val ptr = nativeCreate(modelPath, nCtx, nThreads, nThreadsBatch)
        handle.set(ptr)
        ptr != 0L
    }

    fun formatChatPrompt(
        roles: Array<String>,
        contents: Array<String>,
        addAssistant: Boolean = true,
        disableThinking: Boolean = true,
    ): String = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr == 0L) return ""
        val bytes = nativeFormatChatPrompt(ptr, roles, contents, addAssistant, disableThinking)
            ?: return ""
        String(bytes, Charsets.UTF_8)
    }

    fun countTokens(text: String, addSpecial: Boolean = false, parseSpecial: Boolean = true): Int = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr == 0L || text.isEmpty()) return 0
        nativeCountTokens(ptr, text.toByteArray(Charsets.UTF_8), addSpecial, parseSpecial)
    }

    fun generateStream(
        promptDelta: String,
        maxTokens: Int,
        decodeThreads: Int,
        prefillThreads: Int,
        enforceLangGrammar: Boolean = true,
        temperature: Float = 0.65f,
        topP: Float = 0.90f,
        onTokenChunk: (String) -> Unit,
    ): Int = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr == 0L) return -1
        nativeGenerateStream(
            handle = ptr,
            promptDeltaBytes = promptDelta.toByteArray(Charsets.UTF_8),
            maxTokens = maxTokens,
            decodeThreads = decodeThreads,
            prefillThreads = prefillThreads,
            enforceLangGrammar = enforceLangGrammar,
            temperature = temperature,
            topP = topP,
            callback = LlamaTokenCallback { bytes ->
                onTokenChunk(String(bytes, Charsets.UTF_8))
            },
        )
    }

    fun prefillOnly(prompt: String, prefillThreads: Int): Boolean = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr == 0L || prompt.isEmpty()) return false
        nativePrefillPrompt(ptr, prompt.toByteArray(Charsets.UTF_8), prefillThreads)
    }

    /**
     * Non-blocking signal to interrupt any ongoing generateStream or prefillPrompt.
     * Does not hold engineLock to avoid deadlocking with executing inference.
     */
    fun requestAbort() {
        val ptr = handle.get()
        if (ptr != 0L) nativeRequestAbort(ptr)
    }

    fun resetMemory() = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr != 0L) nativeResetMemory(ptr)
    }

    fun evictMiddleRange(keepPrefixTokens: Int, evictEndPos: Int): Boolean = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr == 0L) return false
        nativeEvictMiddleRange(ptr, keepPrefixTokens, evictEndPos)
    }

    fun pastTokens(): Int = synchronized(engineLock) {
        val ptr = handle.get()
        if (ptr == 0L) 0 else nativeGetPastTokens(ptr)
    }

    private fun closeInternal() {
        val ptr = handle.getAndSet(0L)
        if (ptr != 0L) nativeRelease(ptr)
    }

    override fun close() = synchronized(engineLock) {
        closeInternal()
    }

    private external fun nativeCreate(modelPath: String, nCtx: Int, nThreads: Int, nThreadsBatch: Int): Long
    private external fun nativeFormatChatPrompt(
        handle: Long,
        roles: Array<String>,
        contents: Array<String>,
        addAssistant: Boolean,
        disableThinking: Boolean,
    ): ByteArray?
    private external fun nativeCountTokens(
        handle: Long,
        textBytes: ByteArray,
        addSpecial: Boolean,
        parseSpecial: Boolean,
    ): Int
    private external fun nativeGenerateStream(
        handle: Long,
        promptDeltaBytes: ByteArray,
        maxTokens: Int,
        decodeThreads: Int,
        prefillThreads: Int,
        enforceLangGrammar: Boolean,
        temperature: Float,
        topP: Float,
        callback: LlamaTokenCallback,
    ): Int
    private external fun nativePrefillPrompt(
        handle: Long,
        promptBytes: ByteArray,
        prefillThreads: Int,
    ): Boolean
    private external fun nativeRequestAbort(handle: Long)
    private external fun nativeResetMemory(handle: Long)
    private external fun nativeEvictMiddleRange(handle: Long, keepPrefixTokens: Int, evictEndPos: Int): Boolean
    private external fun nativeGetPastTokens(handle: Long): Int
    private external fun nativeRelease(handle: Long)
}
