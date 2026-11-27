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

package com.verbaedge.assistant.feature.settings.impl

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.verbaedge.assistant.core.designsystem.component.VerbaGlassCard
import com.verbaedge.assistant.core.designsystem.icon.VerbaIcons
import com.verbaedge.assistant.core.model.DarkThemeConfig
import com.verbaedge.assistant.core.model.SupportedLanguages
import com.verbaedge.assistant.core.model.ThemeBrand
import com.verbaedge.assistant.core.model.VerbaLicenseBom
import com.verbaedge.assistant.core.model.VerbaUserPreferences

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsDialog(
    onDismiss: () -> Unit,
    viewModel: SettingsViewModel = hiltViewModel(),
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
    ) {
        when (val state = uiState) {
            SettingsUiState.Loading -> {
                Text(
                    "Loading settings…",
                    modifier = Modifier.padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            is SettingsUiState.Success -> {
                SettingsContent(
                    prefs = state.preferences,
                    onToggleLiveWeb = viewModel::setLiveWebGrounding,
                    onSaveSearxng = viewModel::saveSearxngEndpoint,
                    onResolveCity = viewModel::resolveHomeCity,
                    onToggleCoarseLocation = viewModel::setUseCoarseLocation,
                    onToggleLanguage = viewModel::toggleEnabledLanguage,
                    onToggleHandsFreeScreenOff = viewModel::setHandsFreeScreenOff,
                    onSelectBrand = viewModel::setThemeBrand,
                    onSelectDarkConfig = viewModel::setDarkThemeConfig,
                    onToggleDynamicColor = viewModel::setDynamicColor,
                    onClose = onDismiss,
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SettingsContent(
    prefs: VerbaUserPreferences,
    onToggleLiveWeb: (Boolean) -> Unit,
    onSaveSearxng: (String, Boolean) -> Unit,
    onResolveCity: (String) -> Unit,
    onToggleCoarseLocation: (Boolean) -> Unit,
    onToggleLanguage: (String) -> Unit,
    onToggleHandsFreeScreenOff: (Boolean) -> Unit,
    onSelectBrand: (ThemeBrand) -> Unit,
    onSelectDarkConfig: (DarkThemeConfig) -> Unit,
    onToggleDynamicColor: (Boolean) -> Unit,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    var cityInput by remember(prefs.homeCityName) { mutableStateOf(prefs.homeCityName) }
    var searxUrlInput by remember(prefs.searxngBaseUrl) { mutableStateOf(prefs.searxngBaseUrl) }
    var allowLanHttp by remember(prefs.allowLanHttp) { mutableStateOf(prefs.allowLanHttp) }
    var showLicenses by rememberSaveable { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ -> }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("VerbaEdge Settings", style = MaterialTheme.typography.headlineSmall)
            TextButton(onClick = onClose) { Text("Done") }
        }

        // 1. Connectivity & Grounding Mode
        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hybrid Live Web Grounding", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "On-demand keyless Open-Meteo, Wikipedia & SearXNG JSON (zero background polling).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.liveWebGroundingEnabled,
                        onCheckedChange = onToggleLiveWeb,
                    )
                }

                AnimatedVisibility(visible = prefs.liveWebGroundingEnabled) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OutlinedTextField(
                            value = searxUrlInput,
                            onValueChange = { searxUrlInput = it },
                            label = { Text("Self-Hosted SearXNG / RustXNG URL (optional)") },
                            placeholder = { Text("https://search.example.com or http://192.168.1.20:8080") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                "Allow RFC1918 LAN HTTP (WAN stays HTTPS-only)",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.weight(1f),
                            )
                            Switch(
                                checked = allowLanHttp,
                                onCheckedChange = { allowLanHttp = it },
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilledTonalButton(onClick = { onSaveSearxng(searxUrlInput, allowLanHttp) }) {
                                Text("Save Endpoint")
                            }
                            if (Build.VERSION.SDK_INT >= 37) {
                                FilledTonalButton(
                                    onClick = {
                                        permissionLauncher.launch("android.permission.ACCESS_LOCAL_NETWORK")
                                    },
                                ) {
                                    Text("Grant LAN Permission")
                                }
                            }
                        }
                    }
                }
            }
        }

        // 2. Zero-GNSS Weather City
        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Weather Home City (Zero-GPS)", style = MaterialTheme.typography.titleMedium)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedTextField(
                        value = cityInput,
                        onValueChange = { cityInput = it },
                        label = { Text("City") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(16.dp),
                    )
                    FilledTonalButton(onClick = { onResolveCity(cityInput) }) {
                        Text("Geocode")
                    }
                }
                Text(
                    "Saved: ${prefs.homeCityName} (${"%.2f".format(prefs.homeCityLat)}, ${"%.2f".format(prefs.homeCityLon)})",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text("Use 4h cached coarse location", style = MaterialTheme.typography.bodySmall)
                    Switch(
                        checked = prefs.useCoarseLocation,
                        onCheckedChange = { enabled ->
                            if (enabled) permissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                            onToggleCoarseLocation(enabled)
                        },
                    )
                }
            }
        }

        // 3. Enabled Whisper Language Pool
        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Whisper Language Pool", style = MaterialTheme.typography.titleMedium)
                Text(
                    "Restricting auto-detect to active languages prevents 1-word misclassification.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SupportedLanguages.all.forEach { lang ->
                        val selected = lang.code in prefs.enabledLanguages
                        FilterChip(
                            selected = selected,
                            onClick = { onToggleLanguage(lang.code) },
                            label = { Text("${lang.shortBadge} · ${lang.displayName}") },
                        )
                    }
                }
            }
        }

        // 4. Power & Theme Preferences
        VerbaGlassCard(contentPadding = 14.dp) {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Hands-Free Screen-Off Lock", style = MaterialTheme.typography.titleSmall)
                        Text(
                            "Keep listening past 20s IDLE auto-sleep (higher battery use).",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = prefs.handsFreeScreenOff,
                        onCheckedChange = onToggleHandsFreeScreenOff,
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Text("Appearance (Monochrome)", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DarkThemeConfig.entries.forEach { cfg ->
                        FilterChip(
                            selected = prefs.darkThemeConfig == cfg,
                            onClick = {
                                onSelectBrand(ThemeBrand.OBSIDIAN)
                                onToggleDynamicColor(false)
                                onSelectDarkConfig(cfg)
                            },
                            label = {
                                Text(
                                    when (cfg) {
                                        DarkThemeConfig.LIGHT -> "White"
                                        DarkThemeConfig.DARK -> "Black (OLED)"
                                        DarkThemeConfig.FOLLOW_SYSTEM -> "System"
                                    },
                                )
                            },
                        )
                    }
                }
            }
        }

        // 5. Permissive Apache-2.0 / MIT BOM Audit Viewer
        VerbaGlassCard(
            onClick = { showLicenses = !showLicenses },
            borderColor = MaterialTheme.colorScheme.outlineVariant,
            contentPadding = 14.dp,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            VerbaIcons.Verified,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Permissive License BOM (Zero GPL)", style = MaterialTheme.typography.titleSmall)
                    }
                    Text(
                        if (showLicenses) "Hide" else "Inspect",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                AnimatedVisibility(visible = showLicenses) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(Modifier.height(4.dp))
                        VerbaLicenseBom.entries.forEach { entry ->
                            Surface(
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(10.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(entry.component, style = MaterialTheme.typography.labelLarge)
                                        Text(
                                            "${entry.version} · ${entry.license}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        entry.purpose,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
