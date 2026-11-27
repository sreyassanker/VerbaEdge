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

import android.app.Application
import com.verbaedge.assistant.orchestrator.MemoryWatchdog
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject

@HiltAndroidApp
class VerbaEdgeApp : Application() {
    @Inject
    lateinit var memoryWatchdog: MemoryWatchdog

    override fun onCreate() {
        super.onCreate()
        // Pre-warm ApplicationExitInfo off the Main thread to keep first-frame startup crisp.
        Thread(
            { memoryWatchdog.previousExitWasMemoryLimiter },
            "VerbaEdge-ExitInfoInit",
        ).start()
    }
}
