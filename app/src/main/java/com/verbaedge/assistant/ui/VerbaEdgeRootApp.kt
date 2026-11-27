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
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.ui.NavDisplay
import com.verbaedge.assistant.core.designsystem.component.VerbaBackground
import com.verbaedge.assistant.core.designsystem.icon.VerbaIcons
import com.verbaedge.assistant.core.model.ConversationSession
import com.verbaedge.assistant.core.model.DiagnosticsSnapshot
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.core.navigation.Navigator
import com.verbaedge.assistant.core.navigation.toEntries
import com.verbaedge.assistant.core.ui.DiagnosticsBottomSheet
import com.verbaedge.assistant.feature.history.api.navigation.HistoryNavKey
import com.verbaedge.assistant.feature.history.impl.navigation.historyEntry
import com.verbaedge.assistant.feature.models.api.navigation.ModelsNavKey
import com.verbaedge.assistant.feature.models.impl.navigation.modelsEntry
import com.verbaedge.assistant.feature.settings.impl.SettingsDialog
import com.verbaedge.assistant.feature.voice.api.navigation.VoiceNavKey
import com.verbaedge.assistant.feature.voice.impl.navigation.voiceEntry
import com.verbaedge.assistant.service.VoiceAssistantService
import kotlinx.coroutines.launch

@Composable
fun VerbaEdgeRootApp(
    appState: VerbaAppState,
    darkTheme: Boolean,
    activeProfile: ModelProfile,
    diagnostics: DiagnosticsSnapshot,
    modelsStatus: ProvisionedModelsStatus,
    recentSessions: List<ConversationSession>,
    onNewSession: () -> Unit,
    onToggleTheme: () -> Unit,
    onOpenSession: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    var showSettingsDialog by rememberSaveable { mutableStateOf(false) }
    var showDiagnosticsSheet by rememberSaveable { mutableStateOf(false) }
    var showOverflowMenu by remember { mutableStateOf(false) }

    val navigator = remember(appState.navigationState) {
        Navigator(appState.navigationState)
    }

    val currentKey = appState.navigationState.currentTopLevelKey
    val modelsReady = modelsStatus.isReadyForProfile(activeProfile)

    VerbaBackground(modifier = modifier) {
        if (showSettingsDialog) {
            SettingsDialog(onDismiss = { showSettingsDialog = false })
        }

        if (showDiagnosticsSheet) {
            DiagnosticsBottomSheet(
                snapshot = diagnostics,
                onDismiss = { showDiagnosticsSheet = false },
            )
        }

        ModalNavigationDrawer(
            drawerState = drawerState,
            drawerContent = {
                ModalDrawerSheet(
                    modifier = Modifier.width(308.dp),
                    drawerContainerColor = MaterialTheme.colorScheme.surface,
                    drawerContentColor = MaterialTheme.colorScheme.onSurface,
                    drawerShape = RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxHeight()
                            .statusBarsPadding()
                            .navigationBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                    ) {
                        // Brand Header
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 4.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Surface(
                                    modifier = Modifier.size(36.dp),
                                    shape = CircleShape,
                                    color = MaterialTheme.colorScheme.primary,
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = VerbaIcons.Voice,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                                Column {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        Text(
                                            text = "VerbaEdge",
                                            style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold),
                                        )
                                        Surface(
                                            shape = RoundedCornerShape(999.dp),
                                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                        ) {
                                            Text(
                                                text = "1.0",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 1.dp),
                                            )
                                        }
                                    }
                                    Text(
                                        text = if (modelsReady) "Offline AI ready" else "Models not set up",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(12.dp))

                        // Primary New Chat CTA
                        Button(
                            onClick = {
                                scope.launch { drawerState.close() }
                                VoiceAssistantService.stop(context)
                                onNewSession()
                                navigator.navigate(VoiceNavKey())
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp),
                            contentPadding = PaddingValues(vertical = 11.dp),
                        ) {
                            Icon(
                                imageVector = VerbaIcons.Add,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "New Conversation",
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }

                        Spacer(Modifier.height(16.dp))

                        // Scrollable Navigation & Recent History
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            DrawerSectionLabel("WORKSPACE")

                            DrawerNavRow(
                                icon = VerbaIcons.Voice,
                                label = "Voice Studio",
                                selected = currentKey is VoiceNavKey,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    navigator.navigate(VoiceNavKey())
                                },
                            )

                            DrawerNavRow(
                                icon = VerbaIcons.Models,
                                label = "Models & Voices",
                                badgeText = if (modelsReady) "Ready" else "Setup",
                                selected = currentKey == ModelsNavKey,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    navigator.navigate(ModelsNavKey)
                                },
                            )

                            DrawerNavRow(
                                icon = VerbaIcons.History,
                                label = "History",
                                selected = currentKey == HistoryNavKey,
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    navigator.navigate(HistoryNavKey)
                                },
                            )

                            if (recentSessions.isNotEmpty()) {
                                Spacer(Modifier.height(14.dp))
                                DrawerSectionLabel("RECENT")

                                recentSessions.forEach { session ->
                                    Surface(
                                        onClick = {
                                            scope.launch { drawerState.close() }
                                            VoiceAssistantService.stop(context)
                                            onOpenSession(session.id)
                                            navigator.navigate(VoiceNavKey(sessionId = session.id))
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        shape = RoundedCornerShape(12.dp),
                                        color = Color.Transparent,
                                    ) {
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .padding(horizontal = 12.dp, vertical = 9.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                        ) {
                                            Text(
                                                text = session.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurface,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .padding(end = 8.dp),
                                            )
                                            Text(
                                                text = session.primaryLanguage.uppercase(),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        Spacer(Modifier.height(10.dp))

                        // Pinned Footer: Diagnostics + Appearance + Settings
                        Surface(
                            onClick = {
                                scope.launch { drawerState.close() }
                                showDiagnosticsSheet = true
                            },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = VerbaIcons.Thermostat,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "Thermals & Memory",
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                }
                                Text(
                                    text = "${diagnostics.vmRssMb}M · ${diagnostics.thermalTier.name}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            OutlinedButton(
                                onClick = onToggleTheme,
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = VerbaIcons.Sparkle,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (darkTheme) "White" else "Black",
                                    style = MaterialTheme.typography.labelMedium,
                                )
                            }

                            OutlinedButton(
                                onClick = {
                                    scope.launch { drawerState.close() }
                                    showSettingsDialog = true
                                },
                                modifier = Modifier.weight(1f),
                                shape = RoundedCornerShape(12.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            ) {
                                Icon(
                                    imageVector = VerbaIcons.Settings,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Settings", style = MaterialTheme.typography.labelMedium)
                            }
                        }
                    }
                }
            },
        ) {
            Scaffold(
                containerColor = Color.Transparent,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    val canGoBack = currentKey !is VoiceNavKey
                    MinimalTopHeader(
                        canGoBack = canGoBack,
                        onBackClick = { navigator.goBack() },
                        title = when (currentKey) {
                            ModelsNavKey -> "Models & Voices"
                            HistoryNavKey -> "History"
                            else -> ""
                        },
                        onMenuClick = { scope.launch { drawerState.open() } },
                        overflowExpanded = showOverflowMenu,
                        onOverflowClick = { showOverflowMenu = true },
                        onDismissOverflow = { showOverflowMenu = false },
                        onNewChat = {
                            showOverflowMenu = false
                            onNewSession()
                            navigator.navigate(VoiceNavKey())
                        },
                        onOpenModels = {
                            showOverflowMenu = false
                            navigator.navigate(ModelsNavKey)
                        },
                        onOpenDiagnostics = {
                            showOverflowMenu = false
                            showDiagnosticsSheet = true
                        },
                        onToggleTheme = {
                            showOverflowMenu = false
                            onToggleTheme()
                        },
                        darkTheme = darkTheme,
                        diagnosticsLabel = "${diagnostics.vmRssMb} MB · ${diagnostics.thermalTier.name}",
                        onOpenSettings = {
                            showOverflowMenu = false
                            showSettingsDialog = true
                        },
                    )
                },
            ) { padding ->
                val entryProvider = entryProvider<NavKey> {
                    voiceEntry(
                        onStartForegroundVoiceService = {
                            VoiceAssistantService.startFromUserInteraction(context)
                        },
                        onStopForegroundVoiceService = {
                            VoiceAssistantService.stop(context)
                        },
                        onOpenModelsSetup = {
                            navigator.navigate(ModelsNavKey)
                        },
                        onOpenSettings = {
                            showSettingsDialog = true
                        },
                    )
                    modelsEntry()
                    historyEntry(
                        onOpenSession = { sessionId ->
                            VoiceAssistantService.stop(context)
                            onOpenSession(sessionId)
                            navigator.navigate(VoiceNavKey(sessionId = sessionId))
                        },
                    )
                }

                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                ) {
                    NavDisplay(
                        entries = appState.navigationState.toEntries(entryProvider),
                        onBack = { navigator.goBack() },
                    )
                }
            }
        }
    }
}

@Composable
private fun DrawerSectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
    )
}

@Composable
private fun DrawerNavRow(
    icon: ImageVector,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    badgeText: String? = null,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        color = if (selected) MaterialTheme.colorScheme.surfaceContainerHigh else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant) else null,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 11.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    ),
                    color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (!badgeText.isNullOrBlank()) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = if (badgeText == "Ready") {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainer
                    },
                ) {
                    Text(
                        text = badgeText,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (badgeText == "Ready") {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun MinimalTopHeader(
    title: String,
    canGoBack: Boolean = false,
    onBackClick: () -> Unit = {},
    onMenuClick: () -> Unit,
    overflowExpanded: Boolean,
    onOverflowClick: () -> Unit,
    onDismissOverflow: () -> Unit,
    onNewChat: () -> Unit,
    onOpenModels: () -> Unit,
    onOpenDiagnostics: () -> Unit,
    onToggleTheme: () -> Unit,
    darkTheme: Boolean,
    diagnosticsLabel: String,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        if (canGoBack) {
            FloatingCircleIconButton(
                onClick = onBackClick,
                contentDescription = "Back",
            ) {
                Icon(
                    imageVector = VerbaIcons.ArrowBack,
                    contentDescription = "Back",
                    modifier = Modifier.size(20.dp),
                )
            }
        } else {
            FloatingCircleIconButton(
                onClick = onMenuClick,
                contentDescription = "Open navigation menu",
            ) {
                Icon(
                    imageVector = VerbaIcons.Menu,
                    contentDescription = "Menu",
                    modifier = Modifier.size(20.dp),
                )
            }
        }

        if (title.isNotBlank()) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onBackground,
            )
        } else {
            Spacer(Modifier.width(1.dp))
        }

        Box {
            FloatingCircleIconButton(
                onClick = onOverflowClick,
                contentDescription = "More options",
            ) {
                Icon(
                    imageVector = VerbaIcons.More,
                    contentDescription = "More options",
                    modifier = Modifier.size(20.dp),
                )
            }

            DropdownMenu(
                expanded = overflowExpanded,
                onDismissRequest = onDismissOverflow,
                containerColor = MaterialTheme.colorScheme.surface,
            ) {
                DropdownMenuItem(
                    text = { Text("New Conversation") },
                    leadingIcon = { Icon(VerbaIcons.Add, contentDescription = null) },
                    onClick = onNewChat,
                )
                DropdownMenuItem(
                    text = { Text("Models & Voices") },
                    leadingIcon = { Icon(VerbaIcons.Models, contentDescription = null) },
                    onClick = onOpenModels,
                )
                DropdownMenuItem(
                    text = { Text("Diagnostics ($diagnosticsLabel)") },
                    leadingIcon = { Icon(VerbaIcons.Thermostat, contentDescription = null) },
                    onClick = onOpenDiagnostics,
                )
                DropdownMenuItem(
                    text = { Text(if (darkTheme) "Switch to White UI" else "Switch to Black UI") },
                    leadingIcon = { Icon(VerbaIcons.Sparkle, contentDescription = null) },
                    onClick = onToggleTheme,
                )
                DropdownMenuItem(
                    text = { Text("Settings") },
                    leadingIcon = { Icon(VerbaIcons.Settings, contentDescription = null) },
                    onClick = onOpenSettings,
                )
            }
        }
    }
}

@Composable
private fun FloatingCircleIconButton(
    onClick: () -> Unit,
    contentDescription: String,
    content: @Composable () -> Unit,
) {
    Surface(
        onClick = onClick,
        modifier = Modifier.size(44.dp),
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}
