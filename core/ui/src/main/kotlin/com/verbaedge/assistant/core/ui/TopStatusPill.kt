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

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.verbaedge.assistant.core.designsystem.icon.VerbaIcons
import com.verbaedge.assistant.core.designsystem.theme.ThermalCool
import com.verbaedge.assistant.core.designsystem.theme.ThermalHot
import com.verbaedge.assistant.core.designsystem.theme.ThermalWarm
import com.verbaedge.assistant.core.model.MemoryWatermark
import com.verbaedge.assistant.core.model.ThermalTier

@Composable
fun TopStatusPill(
    liveWebEnabled: Boolean,
    isOnline: Boolean,
    activeLanguageCode: String,
    thermalTier: ThermalTier,
    vmRssMb: Long,
    memoryWatermark: MemoryWatermark,
    onModeClick: () -> Unit,
    onLanguageClick: () -> Unit,
    onDiagnosticsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val isLiveActive = liveWebEnabled && isOnline
    val modeLabel = when {
        isLiveActive -> "Live Web"
        liveWebEnabled -> "Offline (Fallback)"
        else -> "Offline Private"
    }
    val modeAccent = if (isLiveActive) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondary

    val thermalColor = when (thermalTier) {
        ThermalTier.COOL -> ThermalCool
        ThermalTier.WARM -> ThermalWarm
        ThermalTier.HOT -> ThermalHot
    }

    val memColor = when (memoryWatermark) {
        MemoryWatermark.GREEN -> ThermalCool
        MemoryWatermark.YELLOW -> ThermalWarm
        MemoryWatermark.RED -> ThermalHot
    }

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.88f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            // Mode Pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .clickable(onClick = onModeClick)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(modeAccent),
                )
                Spacer(Modifier.width(6.dp))
                Icon(
                    imageVector = if (isLiveActive) VerbaIcons.Globe else VerbaIcons.Lock,
                    contentDescription = null,
                    tint = modeAccent,
                    modifier = Modifier.size(14.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = modeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                // Active Language Badge
                Surface(
                    onClick = onLanguageClick,
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                ) {
                    Text(
                        text = activeLanguageCode.uppercase(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                    )
                }

                // Thermal + VmRSS Diagnostics Trigger
                Surface(
                    onClick = onDiagnosticsClick,
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    border = BorderStroke(1.dp, thermalColor.copy(alpha = 0.35f)),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            imageVector = VerbaIcons.Thermostat,
                            contentDescription = "Diagnostics",
                            tint = thermalColor,
                            modifier = Modifier.size(13.dp),
                        )
                        Spacer(Modifier.width(3.dp))
                        Text(
                            text = thermalTier.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = thermalColor,
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "${vmRssMb}M",
                            style = MaterialTheme.typography.labelSmall,
                            color = memColor,
                        )
                    }
                }
            }
        }
    }
}
