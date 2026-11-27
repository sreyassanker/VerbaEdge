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

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Build
import androidx.core.content.getSystemService
import com.verbaedge.assistant.core.model.MemoryWatermark
import com.verbaedge.assistant.nativebridge.NativeMemUtils
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class MemoryStatus(
    val vmRssMb: Long,
    val vmHwmMb: Long,
    val availMemMb: Long,
    val watermark: MemoryWatermark,
    val previousExitWasMemoryLimiter: Boolean,
)

@Singleton
class MemoryWatchdog @Inject constructor(
    @ApplicationContext private val context: Context,
) : ComponentCallbacks2 {
    private val activityManager: ActivityManager? = context.getSystemService()

    @Volatile
    private var legacyTrimLevel: Int = 0

    val previousExitWasMemoryLimiter: Boolean by lazy {
        detectMemoryLimiterExit()
    }

    init {
        context.registerComponentCallbacks(this)
    }

    private fun detectMemoryLimiterExit(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) return false
        val am = activityManager ?: return false
        return runCatching {
            val reasons = am.getHistoricalProcessExitReasons(context.packageName, 0, 5)
            reasons.any { info ->
                val desc = info.description.orEmpty()
                desc.contains("MemoryLimiter:AnonSwap", ignoreCase = true) ||
                    desc.contains("MemoryLimiter", ignoreCase = true)
            }
        }.getOrDefault(false)
    }

    fun inspect(): MemoryStatus {
        val (rssMb, hwmMb) = NativeMemUtils.readVmRssAndHwmMb()
        val memInfo = ActivityManager.MemoryInfo()
        activityManager?.getMemoryInfo(memInfo)
        val availMb = memInfo.availMem / (1024L * 1024L)

        val watermark = when {
            rssMb > 1680L || (availMb in 1L..199L) || memInfo.lowMemory -> MemoryWatermark.RED
            rssMb >= 1450L || (availMb in 1L..349L) ||
                (
                    Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE &&
                        legacyTrimLevel >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
                    ) -> MemoryWatermark.YELLOW
            else -> MemoryWatermark.GREEN
        }

        return MemoryStatus(
            vmRssMb = rssMb,
            vmHwmMb = hwmMb,
            availMemMb = availMb,
            watermark = watermark,
            previousExitWasMemoryLimiter = previousExitWasMemoryLimiter,
        )
    }

    fun recommendedContextCap(defaultCtx: Int, isTiny08b: Boolean): Int {
        if (!previousExitWasMemoryLimiter) return defaultCtx
        return if (isTiny08b) minOf(defaultCtx, 1024) else minOf(defaultCtx, 768)
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            legacyTrimLevel = level
        }
    }

    override fun onConfigurationChanged(newConfig: Configuration) = Unit

    @Deprecated("Deprecated in Java")
    override fun onLowMemory() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            legacyTrimLevel = ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL
        }
    }
}
