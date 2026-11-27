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

package com.verbaedge.assistant.core.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.verbaedge.assistant.core.designsystem.component.VerbaGlassCard
import com.verbaedge.assistant.core.designsystem.theme.ThermalCool
import com.verbaedge.assistant.core.designsystem.theme.ThermalHot
import com.verbaedge.assistant.core.designsystem.theme.ThermalWarm
import com.verbaedge.assistant.core.model.DiagnosticsSnapshot
import com.verbaedge.assistant.core.model.MemoryWatermark
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsBottomSheet(
    snapshot: DiagnosticsSnapshot,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        DiagnosticsPanelContent(
            snapshot = snapshot,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
        )
    }
}

@Composable
fun DiagnosticsPanelContent(
    snapshot: DiagnosticsSnapshot,
    modifier: Modifier = Modifier,
) {
    val ceilingMb = 1800f
    val rssRatio = (snapshot.vmRssMb.toFloat() / ceilingMb).coerceIn(0f, 1f)
    val memColor = when (snapshot.memoryWatermark) {
        MemoryWatermark.GREEN -> ThermalCool
        MemoryWatermark.YELLOW -> ThermalWarm
        MemoryWatermark.RED -> ThermalHot
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "Runtime & Thermal Diagnostics",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = memColor.copy(alpha = 0.16f),
            ) {
                Text(
                    text = "${snapshot.memoryWatermark.name} · ${snapshot.thermalTier.name}",
                    style = MaterialTheme.typography.labelMedium,
                    color = memColor,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }

        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "Process VmRSS vs 1,800 MB Ceiling",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                    )
                    Text(
                        "${snapshot.vmRssMb} / 1800 MB",
                        style = MaterialTheme.typography.labelLarge,
                        color = memColor,
                    )
                }
                LinearProgressIndicator(
                    progress = { rssRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = memColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        "VmHWM Peak: ${snapshot.vmHwmMb} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "System Avail: ${snapshot.availMemMb} MB",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (snapshot.previousExitWasMemoryLimiter) {
                    Text(
                        "Android 17 MemoryLimiter guard active: n_ctx auto-capped.",
                        style = MaterialTheme.typography.labelSmall,
                        color = ThermalWarm,
                    )
                }
            }
        }

        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Engines & Context Window", style = MaterialTheme.typography.titleSmall)
                DiagnosticRow("LLM Engine", snapshot.activeLlmName)
                DiagnosticRow("STT Engine", snapshot.activeSttName)
                DiagnosticRow("Active Piper TTS", snapshot.activeVoiceLocale)
                DiagnosticRow(
                    "Context Window",
                    "${snapshot.activeContextTokens} / ${snapshot.maxContextTokens} tok (Resets: ${snapshot.deltaNetResets})",
                )
                DiagnosticRow(
                    "ADPF Thermal Headroom",
                    String.format(
                        Locale.US,
                        "%.2f · Charging: %s · Saver: %s",
                        snapshot.thermalHeadroom,
                        if (snapshot.isCharging) "Yes" else "No",
                        if (snapshot.isPowerSaveMode) "On" else "Off",
                    ),
                )
            }
        }

        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Last Turn Pipeline Telemetry", style = MaterialTheme.typography.titleSmall)
                DiagnosticRow("Whisper STT", "${snapshot.lastSttMs} ms")
                DiagnosticRow(
                    "Web Grounding",
                    "${snapshot.lastWebMs} ms (${if (snapshot.webCacheHit) "15m Cache Hit" else "Live Fetch"})",
                )
                DiagnosticRow(
                    "LLM Decode",
                    String.format(
                        Locale.US,
                        "TTFT %d ms · %.1f tok/s",
                        snapshot.lastLlmTtftMs,
                        snapshot.lastTokensPerSec,
                    ),
                )
                DiagnosticRow("Piper Voice Swap", "${snapshot.lastPiperSwapMs} ms")
            }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
