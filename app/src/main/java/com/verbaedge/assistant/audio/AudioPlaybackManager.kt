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

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import android.os.Process
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.roundToInt

class AudioPlaybackManager(
    context: Context? = null,
) : Closeable {
    data class CachedMicroAck(
        val samples: FloatArray,
        val sampleRateHz: Int,
    )

    private val audioManager: AudioManager? =
        context?.applicationContext?.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private val playbackAttributes: AudioAttributes = AudioAttributes.Builder()
        .setUsage(AudioAttributes.USAGE_MEDIA)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
        .build()
    private val focusRequest: AudioFocusRequest? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(playbackAttributes)
                .setWillPauseWhenDucked(false)
                .build()
        } else {
            null
        }

    private val trackLock = Any()
    private var audioTrack: AudioTrack? = null
    private var currentSampleRateHz = 0
    private val pcmScratchLock = Any()
    private var pcmScratch = ShortArray(4096)
    private val isMutedForAbort = AtomicBoolean(false)
    private val hasAudioFocus = AtomicBoolean(false)

    private val microAckCache = ConcurrentHashMap<String, CachedMicroAck>()

    fun ensureSampleRate(sampleRateHz: Int) {
        val safeRate = sampleRateHz.coerceIn(8_000, 48_000)
        synchronized(trackLock) {
            if (audioTrack != null && currentSampleRateHz == safeRate) return
            releaseTrackLocked()

            val minBufBytes = AudioTrack.getMinBufferSize(
                safeRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
            ).coerceAtLeast(safeRate / 10 * 2)

            val format = AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setSampleRate(safeRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                .build()

            val track = AudioTrack.Builder()
                .setAudioAttributes(playbackAttributes)
                .setAudioFormat(format)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setBufferSizeInBytes(minBufBytes * 2)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()

            track.play()
            audioTrack = track
            currentSampleRateHz = safeRate
        }
    }

    fun prepareForPlayback() {
        isMutedForAbort.set(false)
        requestTransientFocus()
        synchronized(trackLock) {
            audioTrack?.let {
                it.setVolume(1.0f)
                if (it.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    it.play()
                }
            }
        }
    }

    fun finishPlayback() {
        abandonTransientFocus()
    }

    /**
     * Returns true when audio is routed to headphones or Bluetooth rather than the built-in
     * phone loudspeaker, meaning speaker-to-mic acoustic feedback is absent and barge-in is safe.
     */
    fun isExternalOutputConnected(): Boolean {
        val am = audioManager ?: return false
        return runCatching {
            am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { dev ->
                dev.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                    dev.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                    dev.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                    dev.type == AudioDeviceInfo.TYPE_BLE_HEADSET
            }
        }.getOrDefault(false)
    }

    private fun requestTransientFocus() {
        val am = audioManager ?: return
        if (!hasAudioFocus.compareAndSet(false, true)) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                am.requestAudioFocus(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                am.requestAudioFocus(
                    null,
                    AudioManager.STREAM_MUSIC,
                    AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK,
                )
            }
        }
    }

    private fun abandonTransientFocus() {
        val am = audioManager ?: return
        if (!hasAudioFocus.compareAndSet(true, false)) return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && focusRequest != null) {
                am.abandonAudioFocusRequest(focusRequest)
            } else {
                @Suppress("DEPRECATION")
                am.abandonAudioFocus(null)
            }
        }
    }

    fun writeFloatSamples(samples: FloatArray, sampleRateHz: Int) {
        if (samples.isEmpty() || isMutedForAbort.get()) return
        ensureSampleRate(sampleRateHz)
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)

        synchronized(pcmScratchLock) {
            if (pcmScratch.size < samples.size) {
                pcmScratch = ShortArray(samples.size)
            }
            val gain = 1.0f
            for (i in samples.indices) {
                val amplified = samples[i] * gain
                val clamped = amplified.coerceIn(-1.0f, 1.0f)
                pcmScratch[i] = (clamped * 32767.0f).roundToInt().toShort()
            }

            // 64-sample (~3 ms at 22 kHz) cosine-squared micro-crossfade at chunk start
            // to ensure perfectly smooth, click-free audio transitions across streaming sentences.
            val fadeSamples = minOf(64, samples.size)
            for (i in 0 until fadeSamples) {
                val window = (0.5f * (1.0f - kotlin.math.cos(Math.PI * i / fadeSamples))).toFloat()
                pcmScratch[i] = (pcmScratch[i] * window).roundToInt().toShort()
            }

            synchronized(trackLock) {
                val track = audioTrack ?: return
                if (isMutedForAbort.get()) return
                if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    track.play()
                }
                var written = 0
                while (written < samples.size && !isMutedForAbort.get()) {
                    val count = track.write(
                        pcmScratch,
                        written,
                        samples.size - written,
                        AudioTrack.WRITE_BLOCKING,
                    )
                    if (count <= 0) break
                    written += count
                }
            }
        }
    }

    /**
     * Click-free < 25 ms barge-in stop: applies a ~10 ms linear volume ramp-down
     * before pausing and flushing the AudioTrack buffer to prevent audible pops.
     */
    fun fadeOutAndFlush() {
        isMutedForAbort.set(true)
        synchronized(trackLock) {
            val track = audioTrack ?: return@synchronized
            runCatching {
                if (track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                    val steps = 5
                    for (s in steps - 1 downTo 0) {
                        track.setVolume(s.toFloat() / steps.toFloat())
                        Thread.sleep(2L)
                    }
                    track.pause()
                }
                track.flush()
                track.setVolume(1.0f)
            }
        }
        abandonTransientFocus()
    }

    fun cacheMicroAck(langCode: String, samples: FloatArray, sampleRateHz: Int) {
        if (samples.isNotEmpty()) {
            microAckCache[langCode.lowercase()] = CachedMicroAck(samples, sampleRateHz)
        }
    }

    fun hasMicroAck(langCode: String): Boolean = microAckCache.containsKey(langCode.lowercase())

    fun playMicroAckIfCached(langCode: String) {
        val clip = microAckCache[langCode.lowercase()] ?: return
        prepareForPlayback()
        writeFloatSamples(clip.samples, clip.sampleRateHz)
    }

    private fun releaseTrackLocked() {
        audioTrack?.let {
            runCatching {
                it.pause()
                it.flush()
                it.release()
            }
        }
        audioTrack = null
        currentSampleRateHz = 0
    }

    override fun close() {
        synchronized(trackLock) {
            releaseTrackLocked()
        }
        abandonTransientFocus()
    }
}
