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

package com.verbaedge.assistant.feature.voice.impl

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.verbaedge.assistant.core.designsystem.component.OrbVisualMode
import com.verbaedge.assistant.core.designsystem.component.VerbaVoiceOrb
import com.verbaedge.assistant.core.designsystem.icon.VerbaIcons
import com.verbaedge.assistant.core.model.AssistantVoiceMode
import com.verbaedge.assistant.core.model.SupportedLanguages
import com.verbaedge.assistant.core.model.ThermalTier
import com.verbaedge.assistant.core.model.TurnRole
import com.verbaedge.assistant.core.model.VoiceLoopState
import com.verbaedge.assistant.core.model.VoiceTurn
import com.verbaedge.assistant.core.model.WritingToolType
import com.verbaedge.assistant.core.ui.ConversationTurnBubble
import kotlinx.coroutines.flow.StateFlow

@Composable
fun VoiceRoute(
    sessionId: String?,
    onStartForegroundVoiceService: () -> Unit,
    onStopForegroundVoiceService: () -> Unit,
    onOpenModelsSetup: () -> Unit,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
    viewModel: VoiceViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(sessionId) {
        if (!sessionId.isNullOrBlank()) {
            viewModel.openSession(sessionId)
        }
    }

    VoiceScreen(
        state = state,
        micAmplitudeFlow = viewModel.micAmplitude,
        onStartVoice = onStartForegroundVoiceService,
        onStopVoiceCompletely = {
            viewModel.stopVoiceCompletely()
            onStopForegroundVoiceService()
        },
        onOrbInterruptOrStop = {
            val stopped = viewModel.onOrbStopOrBargeIn()
            if (stopped) {
                onStopForegroundVoiceService()
            }
        },
        onSubmitText = viewModel::submitTextPrompt,
        onSelectLanguage = viewModel::switchLanguage,
        onSelectVoiceMode = viewModel::setVoiceMode,
        onApplyWritingTool = viewModel::applyWritingTool,
        onReplayTurn = viewModel::replayTurn,
        onNewSession = viewModel::startNewSession,
        onToggleMode = viewModel::toggleLiveWebMode,
        onOpenModelsSetup = onOpenModelsSetup,
        onDismissError = viewModel::clearError,
        modifier = modifier,
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun VoiceScreen(
    state: VoiceScreenUiState,
    micAmplitudeFlow: StateFlow<Float>,
    onStartVoice: () -> Unit,
    onStopVoiceCompletely: () -> Unit,
    onOrbInterruptOrStop: () -> Unit,
    onSubmitText: (String) -> Unit,
    onSelectLanguage: (String) -> Unit,
    onSelectVoiceMode: (AssistantVoiceMode) -> Unit,
    onApplyWritingTool: (String, WritingToolType, (String) -> Unit) -> Unit,
    onReplayTurn: (VoiceTurn) -> Unit,
    onNewSession: () -> Unit,
    onToggleMode: () -> Unit,
    onOpenModelsSetup: () -> Unit,
    onDismissError: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var textPrompt by rememberSaveable { mutableStateOf("") }
    var previousTextPrompt by rememberSaveable { mutableStateOf<String?>(null) }
    var showQuickOptions by rememberSaveable { mutableStateOf(false) }
    var showChatDuringVoice by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.streaming.partialTranscript) {
        if (state.voiceMode == AssistantVoiceMode.SMART_DICTATE && state.streaming.partialTranscript.isNotBlank()) {
            val transcript = state.streaming.partialTranscript.trim()
            if (transcript.isNotEmpty()) {
                textPrompt = if (textPrompt.isBlank()) transcript else "$textPrompt $transcript"
            }
        }
    }

    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions(),
    ) { results ->
        val micGranted = results[Manifest.permission.RECORD_AUDIO] == true ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.RECORD_AUDIO,
            ) == PackageManager.PERMISSION_GRANTED
        if (micGranted) {
            onStartVoice()
        }
    }

    val modelsReady = state.modelsStatus.isReadyForProfile(state.preferences.activeProfile)
    val isVoiceActive = state.voiceState != VoiceLoopState.IDLE &&
        state.voiceState != VoiceLoopState.AUTO_SLEEPING &&
        state.voiceState != VoiceLoopState.ERROR

    LaunchedEffect(isVoiceActive) {
        if (!isVoiceActive) {
            showChatDuringVoice = false
        }
    }

    val onVoiceAction = {
        if (isVoiceActive) {
            onOrbInterruptOrStop()
        } else if (!modelsReady) {
            onOpenModelsSetup()
        } else {
            val needed = buildList {
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.RECORD_AUDIO)
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
                ) {
                    add(Manifest.permission.POST_NOTIFICATIONS)
                }
            }
            if (needed.isEmpty()) {
                onStartVoice()
            } else {
                permissionsLauncher.launch(needed.toTypedArray())
            }
        }
    }

    val targetFps = when (state.diagnostics.thermalTier) {
        ThermalTier.COOL -> 24
        ThermalTier.WARM -> 15
        ThermalTier.HOT -> 0
    }

    val orbMode = when (state.voiceState) {
        VoiceLoopState.IDLE, VoiceLoopState.AUTO_SLEEPING -> OrbVisualMode.IDLE
        VoiceLoopState.LISTENING -> OrbVisualMode.LISTENING
        VoiceLoopState.TRANSCRIBING,
        VoiceLoopState.GROUNDING,
        VoiceLoopState.THINKING,
        -> OrbVisualMode.PROCESSING
        VoiceLoopState.SPEAKING -> OrbVisualMode.SPEAKING
        VoiceLoopState.BARGE_IN -> OrbVisualMode.BARGE_IN
        VoiceLoopState.ERROR -> OrbVisualMode.ERROR
    }

    if (showQuickOptions) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showQuickOptions = false },
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text("Assistant Controls", style = MaterialTheme.typography.titleLarge)

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Live Web Grounding", style = MaterialTheme.typography.titleSmall)
                        Text(
                            if (state.preferences.liveWebGroundingEnabled) {
                                "Keyless Open-Meteo & Wikipedia active"
                            } else {
                                "100% offline on-device mode"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = state.preferences.liveWebGroundingEnabled,
                        onCheckedChange = { onToggleMode() },
                    )
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Language", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    SupportedLanguages.all.forEach { lang ->
                        val active = lang.code.equals(state.streaming.activeLanguage, ignoreCase = true)
                        FilterChip(
                            selected = active,
                            onClick = {
                                onSelectLanguage(lang.code)
                                showQuickOptions = false
                            },
                            label = { Text("${lang.shortBadge} · ${lang.displayName}") },
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Text("Quick Prompts", style = MaterialTheme.typography.titleSmall)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(
                        "Speak to me in Spanish",
                        "What's the weather today?",
                        "Who is Ada Lovelace?",
                    ).forEach { prompt ->
                        Surface(
                            onClick = {
                                showQuickOptions = false
                                onSubmitText(prompt)
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Text(
                                text = prompt,
                                style = MaterialTheme.typography.labelMedium,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                if (state.turns.isNotEmpty()) {
                    TextButton(
                        onClick = {
                            onNewSession()
                            showQuickOptions = false
                        },
                    ) {
                        Icon(VerbaIcons.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Start New Conversation")
                    }
                }
            }
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
            .padding(horizontal = 16.dp),
    ) {
        AnimatedVisibility(visible = state.lastError != null) {
            state.lastError?.let { err ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = err,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        IconButton(onClick = onDismissError, modifier = Modifier.size(24.dp)) {
                            Icon(
                                imageVector = VerbaIcons.Close,
                                contentDescription = "Dismiss",
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                }
            }
        }

        val hasConversation = state.turns.isNotEmpty() || state.streaming.partialReply.isNotEmpty()
        val showCenteredOrbStage = !hasConversation || (isVoiceActive && !showChatDuringVoice)

        if (showCenteredOrbStage) {
            // Centered reference-matched Hero Voice Studio
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    // Unified Companion Badge with Smart Dictate built in
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                VerbaIcons.Sparkle,
                                contentDescription = null,
                                modifier = Modifier.size(15.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            Text(
                                "Voice Companion",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                "·",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                "Smart Dictate Active",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }

                    LiveVoiceOrb(
                        mode = orbMode,
                        micAmplitudeFlow = micAmplitudeFlow,
                        targetFps = targetFps,
                        onClick = onVoiceAction,
                        size = if (isVoiceActive) 168.dp else 124.dp,
                    )

                    Spacer(Modifier.height(4.dp))

                    val titleText = when {
                        state.provisionProgress.isRunning -> "Downloading Models"
                        !modelsReady && state.voiceState == VoiceLoopState.IDLE -> "Set Up Offline Voice"
                        state.voiceState == VoiceLoopState.LISTENING -> "Listening..."
                        state.voiceState == VoiceLoopState.TRANSCRIBING -> "Transcribing..."
                        state.voiceState == VoiceLoopState.GROUNDING -> "Checking Web Facts..."
                        state.voiceState == VoiceLoopState.THINKING -> "Thinking..."
                        state.voiceState == VoiceLoopState.SPEAKING -> "Speaking · Talk to interrupt"
                        else -> "Meet VerbaEdge Voice"
                    }

                    Text(
                        text = titleText,
                        style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        textAlign = TextAlign.Center,
                    )

                    val liveCaption = state.streaming.partialReply.trim()
                    val subtitleText = when {
                        state.provisionProgress.isRunning -> {
                            val pct = (state.provisionProgress.progressFraction * 100).toInt()
                            "${state.provisionProgress.activeLabel} · $pct%"
                        }
                        isVoiceActive && liveCaption.isNotEmpty() -> liveCaption
                        isVoiceActive -> "Speak naturally anytime — filler words and stutters are removed automatically."
                        !modelsReady -> "Download compact offline speech and language weights once to talk privately."
                        else -> "Silky-smooth conversational AI with on-device Rambler speech cleanup."
                    }

                    Text(
                        text = subtitleText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = if (isVoiceActive && liveCaption.isNotEmpty()) 4 else 3,
                        modifier = Modifier.widthIn(max = 310.dp),
                    )

                    if (state.provisionProgress.isRunning) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            LinearProgressIndicator(
                                progress = { state.provisionProgress.progressFraction.coerceIn(0f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp),
                                color = MaterialTheme.colorScheme.primary,
                                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                            )
                            val speedMb = state.provisionProgress.speedBytesPerSec / (1024f * 1024f)
                            val dlMb = state.provisionProgress.downloadedBytes / (1024f * 1024f)
                            val totMb = state.provisionProgress.totalBytes / (1024f * 1024f)
                            val statsLine = if (totMb > 0f) {
                                String.format(java.util.Locale.US, "%.1f / %.1f MB · %.1f MB/s", dlMb, totMb, speedMb)
                            } else {
                                "Downloading..."
                            }
                            Text(
                                text = statsLine,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    Spacer(Modifier.height(4.dp))

                    if (isVoiceActive) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (hasConversation) {
                                Surface(
                                    onClick = { showChatDuringVoice = true },
                                    shape = RoundedCornerShape(999.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    contentColor = MaterialTheme.colorScheme.onSurface,
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                ) {
                                    Text(
                                        text = "Show Chat",
                                        style = MaterialTheme.typography.labelLarge,
                                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                    )
                                }
                            }
                            Surface(
                                onClick = onStopVoiceCompletely,
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                shadowElevation = 4.dp,
                            ) {
                                Text(
                                    text = "End Voice",
                                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                )
                            }
                        }
                    } else {
                        val ctaLabel = when {
                            state.provisionProgress.isRunning -> "View Progress"
                            !modelsReady -> "Download Models"
                            else -> "Start Voice"
                        }

                        Surface(
                            onClick = {
                                when {
                                    state.provisionProgress.isRunning || !modelsReady ->
                                        onOpenModelsSetup()
                                    else -> onVoiceAction()
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surface,
                            contentColor = MaterialTheme.colorScheme.onSurface,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shadowElevation = 4.dp,
                        ) {
                            Text(
                                text = ctaLabel,
                                style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                            )
                        }
                    }
                }
            }
        } else {
            // Active Conversation Feed: enable back gesture and dedicated navigation back to Voice Orb
            BackHandler(enabled = showChatDuringVoice) {
                showChatDuringVoice = false
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.surfaceContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 8.dp),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    // Back to Voice Orb Button
                    Surface(
                        onClick = { showChatDuringVoice = false },
                        shape = RoundedCornerShape(999.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Icon(
                                imageVector = VerbaIcons.ArrowBack,
                                contentDescription = "Return to Voice Orb",
                                modifier = Modifier.size(18.dp),
                                tint = MaterialTheme.colorScheme.primary,
                            )
                            LiveVoiceOrb(
                                mode = orbMode,
                                micAmplitudeFlow = micAmplitudeFlow,
                                targetFps = targetFps,
                                onClick = { showChatDuringVoice = false },
                                size = 22.dp,
                            )
                            Text(
                                text = "Voice Orb",
                                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }

                    // Live Status Indicator
                    Text(
                        text = when (state.voiceState) {
                            VoiceLoopState.LISTENING -> "Listening…"
                            VoiceLoopState.SPEAKING -> "Speaking"
                            VoiceLoopState.THINKING -> "Thinking…"
                            VoiceLoopState.TRANSCRIBING -> "Transcribing…"
                            VoiceLoopState.GROUNDING -> "Searching…"
                            else -> if (isVoiceActive) "Voice Active" else "Offline"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )

                    // End Voice or Start Voice CTA
                    if (isVoiceActive) {
                        Surface(
                            onClick = onStopVoiceCompletely,
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.85f),
                            contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = VerbaIcons.Stop,
                                    contentDescription = "End Voice",
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "End",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    } else {
                        Surface(
                            onClick = {
                                showChatDuringVoice = false
                                onStartVoice()
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary,
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = VerbaIcons.Voice,
                                    contentDescription = "Start Voice",
                                    modifier = Modifier.size(13.dp),
                                )
                                Text(
                                    text = "Start Voice",
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                                )
                            }
                        }
                    }
                }
            }

            ConversationFeedList(
                state = state,
                onReplayTurn = onReplayTurn,
                modifier = Modifier.weight(1f),
            )
        }

        Spacer(Modifier.height(8.dp))

        // On-Device AI Writing Tools Strip (Proofread, Professional, Casual, Concise, Spanish)
        AnimatedVisibility(
            visible = textPrompt.isNotBlank() || state.isTransforming,
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 6.dp),
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                if (state.isTransforming) {
                    item {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.height(32.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                                Text(
                                    "Rewriting with Qwen...",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                )
                            }
                        }
                    }
                } else {
                    if (previousTextPrompt != null) {
                        item {
                            Surface(
                                onClick = {
                                    val restore = previousTextPrompt
                                    previousTextPrompt = null
                                    if (restore != null) textPrompt = restore
                                },
                                shape = RoundedCornerShape(999.dp),
                                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.height(32.dp),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Icon(
                                        imageVector = VerbaIcons.Undo,
                                        contentDescription = "Undo rewrite",
                                        modifier = Modifier.size(13.dp),
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                    Text("Undo", style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                    }

                    items(WritingToolType.entries) { tool ->
                        Surface(
                            onClick = {
                                previousTextPrompt = textPrompt
                                onApplyWritingTool(textPrompt, tool) { rewritten ->
                                    textPrompt = rewritten
                                }
                            },
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.height(32.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(tool.badge, style = MaterialTheme.typography.labelSmall)
                                Text(
                                    tool.title,
                                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }
                }
            }
        }

        FloatingPillComposer(
            value = textPrompt,
            onValueChange = { textPrompt = it },
            hintText = if (state.voiceMode == AssistantVoiceMode.SMART_DICTATE) "Dictate or type message..." else "Ask VerbaEdge",
            isVoiceActive = isVoiceActive,
            onPlusClick = { showQuickOptions = true },
            onMicClick = onVoiceAction,
            onPrimaryCircleClick = {
                if (textPrompt.isNotBlank()) {
                    onSubmitText(textPrompt)
                    textPrompt = ""
                } else {
                    onVoiceAction()
                }
            },
        )

        Spacer(Modifier.height(12.dp))
    }
}

@Composable
private fun LiveVoiceOrb(
    mode: OrbVisualMode,
    micAmplitudeFlow: StateFlow<Float>,
    targetFps: Int,
    onClick: () -> Unit,
    size: Dp,
) {
    val amplitudeState = micAmplitudeFlow.collectAsStateWithLifecycle()
    VerbaVoiceOrb(
        mode = mode,
        amplitudeProvider = { amplitudeState.value },
        targetFps = targetFps,
        onClick = onClick,
        size = size,
    )
}

@Composable
private fun ConversationFeedList(
    state: VoiceScreenUiState,
    onReplayTurn: (VoiceTurn) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(state.turns.size) {
        if (state.turns.isNotEmpty()) {
            listState.animateScrollToItem(state.turns.size - 1)
        }
    }
    LaunchedEffect(state.streaming.partialReply.length / 80) {
        if (state.streaming.partialReply.isNotEmpty()) {
            listState.scrollToItem(state.turns.size)
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 8.dp),
    ) {
        items(state.turns, key = { it.id }) { turn ->
            ConversationTurnBubble(
                turn = turn,
                onReplayClick = onReplayTurn,
            )
        }

        if (state.streaming.partialReply.isNotEmpty()) {
            item(key = "streaming_reply") {
                ConversationTurnBubble(
                    turn = VoiceTurn(
                        id = -1L,
                        sessionId = "streaming",
                        role = TurnRole.ASSISTANT,
                        text = state.streaming.partialReply + " ▍",
                        detectedLanguage = state.streaming.activeLanguage,
                        targetLanguage = state.streaming.activeLanguage,
                        timestampEpochMs = System.currentTimeMillis(),
                        citations = state.streaming.citations,
                    ),
                    onReplayClick = {},
                )
            }
        }
    }
}

@Composable
private fun FloatingPillComposer(
    value: String,
    onValueChange: (String) -> Unit,
    hintText: String = "Ask VerbaEdge",
    isVoiceActive: Boolean,
    onPlusClick: () -> Unit,
    onMicClick: () -> Unit,
    onPrimaryCircleClick: () -> Unit,
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 54.dp),
        shape = RoundedCornerShape(999.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = 2.dp,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = onPlusClick,
                modifier = Modifier.size(40.dp),
            ) {
                Icon(
                    imageVector = VerbaIcons.Add,
                    contentDescription = "Session options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
            }

            Box(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                contentAlignment = Alignment.CenterStart,
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = hintText,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(
                        color = MaterialTheme.colorScheme.onSurface,
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { onPrimaryCircleClick() }),
                )
            }

            IconButton(
                onClick = onMicClick,
                modifier = Modifier.size(38.dp),
            ) {
                Icon(
                    imageVector = VerbaIcons.Mic,
                    contentDescription = "Voice input",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
            }

            Spacer(Modifier.width(4.dp))

            Surface(
                onClick = onPrimaryCircleClick,
                modifier = Modifier.size(40.dp),
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary,
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = when {
                            value.isNotBlank() -> VerbaIcons.ArrowUp
                            isVoiceActive -> VerbaIcons.Stop
                            else -> VerbaIcons.Voice
                        },
                        contentDescription = if (value.isNotBlank()) "Send" else "Start Voice",
                        modifier = Modifier.size(20.dp),
                    )
                }
            }
        }
    }
}
