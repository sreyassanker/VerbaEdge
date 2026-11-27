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

package com.verbaedge.assistant.feature.models.impl

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.verbaedge.assistant.core.designsystem.component.VerbaGlassCard
import com.verbaedge.assistant.core.designsystem.icon.VerbaIcons
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.SupportedLanguages
import com.verbaedge.assistant.core.model.VoicePackSpec
import java.util.Locale

@Composable
fun ModelsRoute(
    modifier: Modifier = Modifier,
    viewModel: ModelsViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    ModelsScreen(
        state = state,
        onSelectProfile = viewModel::selectProfile,
        onDownloadPreset = viewModel::downloadPreset,
        onDownloadVoicePack = viewModel::downloadVoicePack,
        onCancelDownload = viewModel::cancelDownload,
        onImportArtifact = viewModel::importArtifact,
        modifier = modifier,
    )
}

@Composable
fun ModelsScreen(
    state: ModelsScreenUiState,
    onSelectProfile: (ModelProfile) -> Unit,
    onDownloadPreset: (ModelProfile) -> Unit,
    onDownloadVoicePack: (String) -> Unit,
    onCancelDownload: () -> Unit,
    onImportArtifact: (String, String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var pendingTargetPath by remember { mutableStateOf("llm/qwen3.5-0.8b-q4_k_m.gguf") }
    val pickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            onImportArtifact(uri.toString(), pendingTargetPath)
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Offline Models",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Text(
                    text = "Strict < 1,800 MB RAM · Resumable downloads · Zero GPL",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Provisioning Progress & Resume Banner
        item {
            AnimatedVisibility(visible = state.progress.isRunning || state.progress.statusMessage.isNotBlank()) {
                VerbaGlassCard(
                    borderColor = if (state.progress.isFailed) {
                        MaterialTheme.colorScheme.error.copy(alpha = 0.6f)
                    } else {
                        MaterialTheme.colorScheme.outline
                    },
                    contentPadding = 16.dp,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = state.progress.activeLabel.ifBlank { state.progress.statusMessage },
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 8.dp),
                            )
                            if (state.progress.isRunning) {
                                TextButton(
                                    onClick = onCancelDownload,
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text("Cancel")
                                }
                            } else if (state.progress.isFailed) {
                                TextButton(
                                    onClick = { onDownloadPreset(state.preferences.activeProfile) },
                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                ) {
                                    Text("Resume")
                                }
                            }
                        }

                        if (state.progress.isRunning) {
                            LinearProgressIndicator(
                                progress = { state.progress.progressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(RoundedCornerShape(999.dp)),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )

                            val pct = (state.progress.progressFraction * 100f).toInt().coerceIn(0, 100)
                            val detailText = buildString {
                                if (state.progress.totalBytes > 0L) {
                                    append(
                                        String.format(
                                            Locale.US,
                                            "%.1f / %.1f MB · %d%%",
                                            state.progress.downloadedBytes / (1024f * 1024f),
                                            state.progress.totalBytes / (1024f * 1024f),
                                            pct,
                                        ),
                                    )
                                } else {
                                    append("$pct%")
                                }
                                if (state.progress.speedBytesPerSec > 0L) {
                                    append(
                                        String.format(
                                            Locale.US,
                                            " · %.1f MB/s",
                                            state.progress.speedBytesPerSec / (1024f * 1024f),
                                        ),
                                    )
                                }
                            }
                            Text(
                                text = detailText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }

                        if (state.progress.statusMessage.isNotBlank() && !state.progress.isRunning) {
                            Text(
                                text = state.progress.statusMessage,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (state.progress.isFailed) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                            )
                        }
                    }
                }
            }
        }

        // Preset Cards (A, B, C)
        items(ModelProfile.entries, key = { it.id }) { profile ->
            val selected = state.preferences.activeProfile == profile
            val ready = state.status.isReadyForProfile(profile)
            val ramRatio = (profile.estimatedPeakRamMb.toFloat() / 1800f).coerceIn(0f, 1f)

            VerbaGlassCard(
                onClick = { onSelectProfile(profile) },
                containerColor = if (selected) {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                } else {
                    MaterialTheme.colorScheme.surfaceContainer
                },
                borderColor = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                contentPadding = 16.dp,
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        ) {
                            Text(
                                text = profile.title,
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = profile.subtitle,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.surface
                            },
                            border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = if (selected) "Selected" else profile.badgeText,
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) {
                                    MaterialTheme.colorScheme.onPrimary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = "Peak RAM: ~${profile.estimatedPeakRamMb} / 1800 MB",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 8.dp),
                        )
                        Text(
                            text = "Disk: ~${profile.diskSizeMb} MB · ctx=${profile.defaultContextTokens}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    LinearProgressIndicator(
                        progress = { ramRatio },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surface,
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { onDownloadPreset(profile) },
                            enabled = !state.progress.isRunning,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Icon(
                                imageVector = if (ready) VerbaIcons.Check else VerbaIcons.Download,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = if (ready) "Verify Pack" else "Download Pack",
                                style = MaterialTheme.typography.labelMedium,
                            )
                        }

                        OutlinedButton(
                            onClick = {
                                pendingTargetPath = "llm/${profile.llmFileName}"
                                pickerLauncher.launch(arrayOf("*/*"))
                            },
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Icon(VerbaIcons.Upload, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Import GGUF", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // Core Speech Binary Checklist & Local Import
        item {
            VerbaGlassCard(contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Installed Weights (${state.status.totalDiskMb} MB on device)",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    ArtifactStatusRow(
                        label = "Silero VAD (silero_vad.onnx)",
                        installed = state.status.hasVad,
                        onImport = {
                            pendingTargetPath = "vad/silero_vad.onnx"
                            pickerLauncher.launch(arrayOf("*/*"))
                        },
                    )
                    ArtifactStatusRow(
                        label = "Whisper Tiny Multilingual (ggml-tiny-q5_1.bin)",
                        installed = state.status.hasWhisperTiny,
                        onImport = {
                            pendingTargetPath = "stt/ggml-tiny-q5_1.bin"
                            pickerLauncher.launch(arrayOf("*/*"))
                        },
                    )
                    ArtifactStatusRow(
                        label = "Whisper Base Multilingual (ggml-base-q5_1.bin)",
                        installed = state.status.hasWhisperBase,
                        onImport = {
                            pendingTargetPath = "stt/ggml-base-q5_1.bin"
                            pickerLauncher.launch(arrayOf("*/*"))
                        },
                    )
                    ArtifactStatusRow(
                        label = "Qwen3.5-0.8B Q4_K_M (GGUF)",
                        installed = state.status.hasQwen08b,
                        onImport = {
                            pendingTargetPath = "llm/qwen3.5-0.8b-q4_k_m.gguf"
                            pickerLauncher.launch(arrayOf("*/*"))
                        },
                    )
                    ArtifactStatusRow(
                        label = "Qwen2.5-1.5B IQ4_XS (GGUF)",
                        installed = state.status.hasQwen15b,
                        onImport = {
                            pendingTargetPath = "llm/qwen2.5-1.5b-instruct-iq4_xs.gguf"
                            pickerLauncher.launch(arrayOf("*/*"))
                        },
                    )
                }
            }
        }

        // Piper VITS Voice Packs
        item {
            VerbaGlassCard(contentPadding = 16.dp) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Voice Library", style = MaterialTheme.typography.titleMedium)
                            Text(
                                text = "On-device Piper neural voices · Zero GPL",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            val installedCount = state.voicePacks.count { it.isInstalled }
                            Text(
                                text = "$installedCount/${state.voicePacks.size} ready",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }

                    state.voicePacks.forEachIndexed { index, pack ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        VoicePackRow(
                            pack = pack,
                            downloadDisabled = state.progress.isRunning,
                            onDownload = { onDownloadVoicePack(pack.locale) },
                            onImport = {
                                pendingTargetPath = "tts/${pack.locale}/model.onnx"
                                pickerLauncher.launch(arrayOf("*/*"))
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VoicePackRow(
    pack: VoicePackSpec,
    downloadDisabled: Boolean,
    onDownload: () -> Unit,
    onImport: () -> Unit,
) {
    val langInfo = SupportedLanguages.byCode(pack.languageCode)
    val supportsDirectDownload = pack.locale != "ja_JP"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                modifier = Modifier.size(34.dp),
                shape = CircleShape,
                color = if (pack.isInstalled) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                },
                contentColor = if (pack.isInstalled) {
                    MaterialTheme.colorScheme.onPrimary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                border = if (pack.isInstalled) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text(
                        text = langInfo.shortBadge,
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }

            Column {
                Text(
                    text = "${langInfo.displayName} (${langInfo.nativeName})",
                    style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Text(
                    text = "${pack.voiceName} · ${pack.sampleRateHz / 1000} kHz · ~${pack.estimatedSizeMb} MB",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (pack.isInstalled) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = MaterialTheme.colorScheme.primary,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = VerbaIcons.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = "Ready",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                    }
                }
            } else if (supportsDirectDownload) {
                OutlinedButton(
                    onClick = onDownload,
                    enabled = !downloadDisabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Icon(
                        imageVector = VerbaIcons.Download,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Download", style = MaterialTheme.typography.labelSmall)
                }
            } else {
                OutlinedButton(
                    onClick = onImport,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(999.dp),
                ) {
                    Text("Import", style = MaterialTheme.typography.labelSmall)
                }
            }

            if (supportsDirectDownload) {
                IconButton(
                    onClick = onImport,
                    modifier = Modifier.size(32.dp),
                ) {
                    Icon(
                        imageVector = VerbaIcons.Upload,
                        contentDescription = "Import local ${pack.locale} model",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ArtifactStatusRow(
    label: String,
    installed: Boolean,
    onImport: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .padding(end = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = if (installed) VerbaIcons.Check else VerbaIcons.ModelsBorder,
                contentDescription = null,
                tint = if (installed) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        OutlinedButton(
            onClick = onImport,
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            shape = RoundedCornerShape(999.dp),
        ) {
            Text(if (installed) "Replace" else "Import", style = MaterialTheme.typography.labelSmall)
        }
    }
}
