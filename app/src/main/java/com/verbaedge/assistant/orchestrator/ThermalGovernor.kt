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

package com.verbaedge.assistant.orchestrator

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import android.os.SystemClock
import androidx.core.content.getSystemService
import com.verbaedge.assistant.core.model.ThermalTier
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class ThermalPolicy(
    val tier: ThermalTier,
    val headroom: Float,
    val isCharging: Boolean,
    val isPowerSaveMode: Boolean,
    val decodeThreads: Int,
    val prefillThreads: Int,
    val sttThreads: Int,
    val maxTokens: Int,
    val waveformFps: Int,
    val maxWebSnippets: Int,
    val skipOptionalWeb: Boolean,
)

@Singleton
class ThermalGovernor @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val powerManager: PowerManager? = context.getSystemService()

    @Volatile
    private var lastPollElapsedMs: Long = 0L

    @Volatile
    private var cachedHeadroom: Float = 0.0f

    @Volatile
    private var cachedLightThreshold: Float = 0.70f

    @Volatile
    private var cachedModerateThreshold: Float = 0.78f

    @Volatile
    private var cachedSevereThreshold: Float = 0.85f

    fun samplePolicy(): ThermalPolicy {
        val pm = powerManager
        val powerSave = pm?.isPowerSaveMode == true
        val charging = isDeviceCharging()

        val now = SystemClock.elapsedRealtime()
        if (pm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
            (now - lastPollElapsedMs >= 12_000L || lastPollElapsedMs == 0L)
        ) {
            lastPollElapsedMs = now
            val raw = runCatching { pm.getThermalHeadroom(10) }.getOrDefault(Float.NaN)
            if (!raw.isNaN() && raw >= 0.0f) {
                cachedHeadroom = raw
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                val thresholds = runCatching { pm.thermalHeadroomThresholds }.getOrNull()
                if (thresholds != null) {
                    thresholds[PowerManager.THERMAL_STATUS_LIGHT]?.takeIf { !it.isNaN() }?.let {
                        cachedLightThreshold = it
                    }
                    thresholds[PowerManager.THERMAL_STATUS_MODERATE]?.takeIf { !it.isNaN() }?.let {
                        cachedModerateThreshold = it
                    }
                    thresholds[PowerManager.THERMAL_STATUS_SEVERE]?.takeIf { !it.isNaN() }?.let {
                        cachedSevereThreshold = it
                    }
                }
            }
        }

        val thermalStatus = if (pm != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            runCatching { pm.currentThermalStatus }.getOrDefault(PowerManager.THERMAL_STATUS_NONE)
        } else {
            PowerManager.THERMAL_STATUS_NONE
        }

        val tier = when {
            powerSave ||
                thermalStatus >= PowerManager.THERMAL_STATUS_SEVERE ||
                cachedHeadroom >= cachedSevereThreshold -> ThermalTier.HOT
            thermalStatus >= PowerManager.THERMAL_STATUS_MODERATE ||
                cachedHeadroom >= cachedModerateThreshold -> ThermalTier.WARM
            else -> ThermalTier.COOL
        }

        return when (tier) {
            ThermalTier.COOL -> ThermalPolicy(
                tier = tier,
                headroom = cachedHeadroom,
                isCharging = charging,
                isPowerSaveMode = powerSave,
                decodeThreads = 4,
                prefillThreads = 4,
                sttThreads = 4,
                maxTokens = 64,
                waveformFps = 24,
                maxWebSnippets = 2,
                skipOptionalWeb = false,
            )
            ThermalTier.WARM -> ThermalPolicy(
                tier = tier,
                headroom = cachedHeadroom,
                isCharging = charging,
                isPowerSaveMode = powerSave,
                decodeThreads = 3,
                prefillThreads = 4,
                sttThreads = 3,
                maxTokens = 48,
                waveformFps = 15,
                maxWebSnippets = 2,
                skipOptionalWeb = false,
            )
            ThermalTier.HOT -> ThermalPolicy(
                tier = tier,
                headroom = cachedHeadroom,
                isCharging = charging,
                isPowerSaveMode = powerSave,
                decodeThreads = 2,
                prefillThreads = 2,
                sttThreads = 2,
                maxTokens = 48,
                waveformFps = 0, // Static UI in HOT tier
                maxWebSnippets = 1,
                skipOptionalWeb = true,
            )
        }
    }

    private fun isDeviceCharging(): Boolean {
        val batteryIntent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull() ?: return false
        val plugged = batteryIntent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
        return plugged != 0
    }
}
