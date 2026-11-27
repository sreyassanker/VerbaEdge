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

import android.annotation.SuppressLint
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Process
import kotlin.math.sqrt

class AudioCaptureManager {
    companion object {
        const val SAMPLE_RATE_HZ = 16_000
        const val WINDOW_SAMPLES = 512 // 32 ms at 16 kHz
    }

    @Volatile
    private var isCapturing = false
    private var captureThread: Thread? = null

    @SuppressLint("MissingPermission")
    fun start(
        onFrame: (frame: FloatArray, rms: Float) -> Unit,
        onError: (Throwable) -> Unit = {},
    ) {
        if (isCapturing) return
        isCapturing = true

        captureThread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO)
            val minBufferBytes = AudioRecord.getMinBufferSize(
                SAMPLE_RATE_HZ,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(WINDOW_SAMPLES * 4)

            val candidateSources = intArrayOf(
                MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                MediaRecorder.AudioSource.MIC,
            )

            var recorder: AudioRecord? = null
            for (source in candidateSources) {
                try {
                    val candidate = AudioRecord(
                        source,
                        SAMPLE_RATE_HZ,
                        AudioFormat.CHANNEL_IN_MONO,
                        AudioFormat.ENCODING_PCM_16BIT,
                        minBufferBytes * 2,
                    )
                    if (candidate.state == AudioRecord.STATE_INITIALIZED) {
                        recorder = candidate
                        break
                    } else {
                        candidate.release()
                    }
                } catch (_: Exception) {
                }
            }

            if (recorder == null || recorder.state != AudioRecord.STATE_INITIALIZED) {
                isCapturing = false
                recorder?.release()
                onError(IllegalStateException("AudioRecord failed to initialize at 16 kHz"))
                return@Thread
            }

            val sessionId = recorder.audioSessionId
            val aec = if (AcousticEchoCanceler.isAvailable()) {
                runCatching { AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }.getOrNull()
            } else {
                null
            }
            val ns = if (NoiseSuppressor.isAvailable()) {
                runCatching { NoiseSuppressor.create(sessionId)?.apply { enabled = true } }.getOrNull()
            } else {
                null
            }

            // Pre-allocated buffers: zero per-frame heap allocations during capture loop.
            val pcmShort = ShortArray(WINDOW_SAMPLES)
            val pcmFloat = FloatArray(WINDOW_SAMPLES)

            try {
                recorder.startRecording()
                while (isCapturing) {
                    var readTotal = 0
                    while (readTotal < WINDOW_SAMPLES && isCapturing) {
                        val readNow = recorder.read(
                            pcmShort,
                            readTotal,
                            WINDOW_SAMPLES - readTotal,
                            AudioRecord.READ_BLOCKING,
                        )
                        if (readNow <= 0) break
                        readTotal += readNow
                    }
                    if (!isCapturing || readTotal < WINDOW_SAMPLES) continue

                    var sumSq = 0.0
                    for (i in 0 until WINDOW_SAMPLES) {
                        val normalized = pcmShort[i] / 32768.0f
                        pcmFloat[i] = normalized
                        sumSq += normalized * normalized
                    }
                    val rms = sqrt(sumSq / WINDOW_SAMPLES).toFloat()
                    onFrame(pcmFloat, rms)
                }
            } catch (t: Throwable) {
                if (isCapturing) onError(t)
            } finally {
                runCatching { recorder.stop() }
                runCatching { aec?.release() }
                runCatching { ns?.release() }
                runCatching { recorder.release() }
            }
        }, "VerbaAudioCapture").apply { start() }
    }

    fun stop() {
        isCapturing = false
        captureThread?.join(350L)
        captureThread = null
    }
}
