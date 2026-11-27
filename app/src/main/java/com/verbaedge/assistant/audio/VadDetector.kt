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

package com.verbaedge.assistant.audio

import android.util.Log
import com.k2fsa.sherpa.onnx.SileroVadModelConfig
import com.k2fsa.sherpa.onnx.Vad
import com.k2fsa.sherpa.onnx.VadModelConfig
import java.io.Closeable
import kotlin.math.max

class VadDetector : Closeable {
    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val WINDOW_SIZE = 512
        private const val BARGE_IN_CONSECUTIVE_FRAMES = 8 // ~256 ms sustained speech to prevent speaker echo self-barge-in
    }

    private var vad: Vad? = null
    private var consecutiveSpeechFrames = 0
    private var adaptiveBleedFloor = 0.025f

    fun initialize(sileroVadModelPath: String): Boolean {
        close()
        val config = VadModelConfig(
            sileroVadModelConfig = SileroVadModelConfig(
                model = sileroVadModelPath,
                threshold = 0.50f,
                minSilenceDuration = 0.40f, // 400ms pause triggers instant end-of-speech segment finalization
                minSpeechDuration = 0.20f,
                windowSize = WINDOW_SIZE,
                maxSpeechDuration = 20.0f,
            ),
            sampleRate = SAMPLE_RATE_HZ,
            numThreads = 1,
            provider = "cpu",
            debug = false,
        )
        return runCatching {
            vad = Vad(assetManager = null, config = config)
            Log.i("VerbaVad", "Initialized Silero VAD (threshold=0.50, minSilence=0.40s)")
            true
        }.getOrElse { err ->
            Log.e("VerbaVad", "Failed to initialize Silero VAD", err)
            vad = null
            false
        }
    }

    val isReady: Boolean
        get() = vad != null

    fun resetState() {
        vad?.reset()
        vad?.clear()
        consecutiveSpeechFrames = 0
    }

    fun processFrame(
        frame: FloatArray,
        rms: Float,
        isAssistantSpeaking: Boolean,
        isExternalOutput: Boolean = true,
        onBargeIn: () -> Unit,
        onUtteranceReady: (FloatArray) -> Unit,
    ) {
        val activeVad = vad ?: return

        activeVad.acceptWaveform(frame)

        if (isAssistantSpeaking) {
            // Track ambient + speaker-bleed RMS floor while assistant speaks
            adaptiveBleedFloor = adaptiveBleedFloor * 0.92f + rms * 0.08f
            val bargeInRmsGate = if (isExternalOutput) {
                max(0.032f, adaptiveBleedFloor * 1.45f)
            } else {
                max(0.28f, adaptiveBleedFloor * 3.5f)
            }
            if (rms >= bargeInRmsGate) {
                consecutiveSpeechFrames++
                if (consecutiveSpeechFrames >= BARGE_IN_CONSECUTIVE_FRAMES) {
                    consecutiveSpeechFrames = 0
                    Log.i("VerbaVad", "Barge-in triggered (rms=$rms >= gate=$bargeInRmsGate)")
                    onBargeIn()
                }
            } else {
                consecutiveSpeechFrames = 0
            }
            // Discard VAD segments while assistant speaks to prevent speaker bleed echoing into turn
            while (!activeVad.empty()) {
                activeVad.pop()
            }
            return
        }

        consecutiveSpeechFrames = 0

        while (!activeVad.empty()) {
            val segment = activeVad.front()
            activeVad.pop()
            if (segment.samples.isNotEmpty()) {
                Log.i("VerbaVad", "Speech segment finalized: ${segment.samples.size} samples (${segment.samples.size / 16} ms)")
                onUtteranceReady(segment.samples)
            }
        }
    }

    override fun close() {
        vad?.release()
        vad = null
    }
}
