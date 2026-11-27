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

package com.verbaedge.assistant.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.verbaedge.assistant.core.designsystem.component.VerbaGlassCard
import com.verbaedge.assistant.core.model.ModelProfile

@Composable
fun FirstRunOnboardingDialog(
    onCompleteAndProvision: (ModelProfile, Boolean) -> Unit,
    onSkipOfflinePreview: (ModelProfile, Boolean) -> Unit,
) {
    var selectedProfile by remember { mutableStateOf(ModelProfile.PROFILE_A_QWEN35_0_8B) }
    var enableLiveWeb by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = { onSkipOfflinePreview(selectedProfile, enableLiveWeb) }) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text("Welcome to VerbaEdge", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Choose an on-device voice profile tuned to your device memory budget (< 1,800 MB peak RSS).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                listOf(
                    ModelProfile.PROFILE_A_QWEN35_0_8B,
                    ModelProfile.PROFILE_B_QWEN25_1_5B,
                ).forEach { profile ->
                    val selected = selectedProfile == profile
                    VerbaGlassCard(
                        onClick = { selectedProfile = profile },
                        containerColor = if (selected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.32f)
                        } else {
                            MaterialTheme.colorScheme.surfaceContainer
                        },
                        borderColor = if (selected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outlineVariant
                        },
                        contentPadding = 12.dp,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(profile.title, style = MaterialTheme.typography.titleSmall)
                            Text(profile.subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Text(
                                "~${profile.estimatedPeakRamMb} MB peak RAM · ~${profile.diskSizeMb} MB flash",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hybrid Live Web Grounding", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Keyless Open-Meteo, Wikipedia & SearXNG JSON on demand",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Switch(checked = enableLiveWeb, onCheckedChange = { enableLiveWeb = it })
                }

                Spacer(Modifier.height(4.dp))

                Button(
                    onClick = { onCompleteAndProvision(selectedProfile, enableLiveWeb) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text("Download & Setup Selected Preset")
                }

                OutlinedButton(
                    onClick = { onSkipOfflinePreview(selectedProfile, enableLiveWeb) },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text("Import Local Models / Continue")
                }
            }
        }
    }
}
