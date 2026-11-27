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
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import com.verbaedge.assistant.audio.AudioCaptureManager
import com.verbaedge.assistant.audio.AudioPlaybackManager
import com.verbaedge.assistant.audio.VadDetector
import com.verbaedge.assistant.core.common.network.Dispatcher
import com.verbaedge.assistant.core.common.network.VerbaDispatchers.Default
import com.verbaedge.assistant.core.common.network.VerbaDispatchers.IO
import com.verbaedge.assistant.core.common.network.di.ApplicationScope
import com.verbaedge.assistant.core.data.repository.ConversationRepository
import com.verbaedge.assistant.core.data.repository.UserPreferencesRepository
import com.verbaedge.assistant.core.data.util.NetworkMonitor
import com.verbaedge.assistant.core.data.voice.ModelProvisionProgress
import com.verbaedge.assistant.core.data.voice.StreamingAssistantState
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.core.model.AssistantVoiceMode
import com.verbaedge.assistant.core.model.DiagnosticsSnapshot
import com.verbaedge.assistant.core.model.MemoryWatermark
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ProvisionedModelsStatus
import com.verbaedge.assistant.core.model.SupportedLanguages
import com.verbaedge.assistant.core.model.ThermalTier
import com.verbaedge.assistant.core.model.TurnRole
import com.verbaedge.assistant.core.model.VoiceLoopState
import com.verbaedge.assistant.core.model.VoicePackSpec
import com.verbaedge.assistant.core.model.VoiceTurn
import com.verbaedge.assistant.core.model.WebCitation
import com.verbaedge.assistant.core.model.WritingToolType
import com.verbaedge.assistant.nativebridge.LlamaEngine
import com.verbaedge.assistant.nativebridge.WhisperEngine
import com.verbaedge.assistant.service.ModelDownloadService
import com.verbaedge.assistant.storage.ModelProvisioner
import com.verbaedge.assistant.tts.PiperVoiceManager
import com.verbaedge.assistant.tts.VoiceRegistry
import com.verbaedge.assistant.web.GroundingIntent
import com.verbaedge.assistant.web.IntentRouter
import com.verbaedge.assistant.web.WebGroundingClient
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VoiceLoopOrchestrator @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val appScope: CoroutineScope,
    @Dispatcher(IO) private val ioDispatcher: CoroutineDispatcher,
    @Dispatcher(Default) private val defaultDispatcher: CoroutineDispatcher,
    private val preferencesRepository: UserPreferencesRepository,
    private val conversationRepository: ConversationRepository,
    private val networkMonitor: NetworkMonitor,
    private val memoryWatchdog: MemoryWatchdog,
    private val thermalGovernor: ThermalGovernor,
    private val modelProvisioner: ModelProvisioner,
    private val webGroundingClient: WebGroundingClient,
) : VoiceAssistantGateway {
    private val audioCapture = AudioCaptureManager()
    private val audioPlayback = AudioPlaybackManager(context)
    private val vadDetector = VadDetector()
    private val llamaEngine = LlamaEngine()
    private val whisperEngine = WhisperEngine()
    private val piperVoiceManager = PiperVoiceManager(modelProvisioner.ttsDir, appScope)
    private val contextWindowManager = ContextWindowManager()
    private val languageStateMachine = LanguageStateMachine()

    private val turnMutex = Mutex()
    private val isTurnAborted = AtomicBoolean(false)
    private val isVoiceSessionRunning = AtomicBoolean(false)

    @Volatile
    private var suppressVadUntilElapsedMs: Long = 0L

    @Volatile
    private var lastAssistantSpokenText: String = ""

    @Volatile
    private var lastAssistantSpeechEndMs: Long = 0L

    private var activeTurnJob: Job? = null
    private var provisionJob: Job? = null
    private var loadedProfile: ModelProfile? = null
    private var activeCtxTokens: Int = 2048

    private val _voiceState = MutableStateFlow(VoiceLoopState.IDLE)
    override val voiceState: StateFlow<VoiceLoopState> = _voiceState.asStateFlow()

    private val _voiceMode = MutableStateFlow(AssistantVoiceMode.COMPANION)
    override val voiceMode: StateFlow<AssistantVoiceMode> = _voiceMode.asStateFlow()

    private val _micAmplitude = MutableStateFlow(0f)
    override val micAmplitude: StateFlow<Float> = _micAmplitude.asStateFlow()

    private val _activeSessionId = MutableStateFlow(UUID.randomUUID().toString())
    override val activeSessionId: StateFlow<String> = _activeSessionId.asStateFlow()

    private val _streamingState = MutableStateFlow(StreamingAssistantState())
    override val streamingState: StateFlow<StreamingAssistantState> = _streamingState.asStateFlow()

    private val _diagnostics = MutableStateFlow(DiagnosticsSnapshot())
    override val diagnostics: StateFlow<DiagnosticsSnapshot> = _diagnostics.asStateFlow()

    private val _modelsStatus = MutableStateFlow(ProvisionedModelsStatus())
    override val modelsStatus: StateFlow<ProvisionedModelsStatus> = _modelsStatus.asStateFlow()

    private val _voicePacks = MutableStateFlow(VoiceRegistry.scanInstalled(modelProvisioner.ttsDir))
    override val voicePacks: StateFlow<List<VoicePackSpec>> = _voicePacks.asStateFlow()

    private val _provisionProgress = MutableStateFlow(ModelProvisionProgress())
    override val provisionProgress: StateFlow<ModelProvisionProgress> = _provisionProgress.asStateFlow()

    private val _lastError = MutableStateFlow<String?>(null)
    override val lastError: StateFlow<String?> = _lastError.asStateFlow()

    init {
        appScope.launch(ioDispatcher) {
            refreshDiagnosticsAndModels()
            kotlinx.coroutines.delay(500L)
            prewarmActiveModelsIfHealthy()
        }
    }

    private suspend fun prewarmActiveModelsIfHealthy() {
        val prefs = preferencesRepository.userData.first()
        val mem = memoryWatchdog.inspect()
        val thermal = thermalGovernor.samplePolicy()
        if (mem.watermark == MemoryWatermark.RED || thermal.tier == ThermalTier.HOT) return

        val profile = if (prefs.useWhisperBaseSwap) {
            ModelProfile.PROFILE_C_WHISPER_BASE_SWAP
        } else {
            prefs.activeProfile
        }
        val lang = prefs.sessionLanguage.ifBlank { "en" }
        piperVoiceManager.prepareLanguageAsync(
            langCode = lang,
            allowDualCache = profile == ModelProfile.PROFILE_A_QWEN35_0_8B &&
                mem.watermark == MemoryWatermark.GREEN,
            memoryWatermark = mem.watermark,
        )
        val llmFile = modelProvisioner.llmModelFile(profile)
        if (llmFile.exists() && mem.watermark == MemoryWatermark.GREEN) {
            turnMutex.withLock {
                if (ensureLlmLoaded(profile, thermal.decodeThreads, thermal.prefillThreads)) {
                    contextWindowManager.prewarmSystemPrompt(
                        prompt = languageStateMachine.buildSystemPrompt(),
                        llamaEngine = llamaEngine,
                        prefillThreads = thermal.prefillThreads,
                    )
                }
            }
        }
    }

    override fun startVoiceLoop() {
        appScope.launch(ioDispatcher) {
            val prefs = preferencesRepository.userData.first()
            languageStateMachine.updateSessionLanguage(prefs.sessionLanguage)
            refreshDiagnosticsAndModels()

            val vadFile = modelProvisioner.sileroVadFile()
            if (vadFile.exists()) {
                if (!vadDetector.isReady) {
                    vadDetector.initialize(vadFile.absolutePath)
                }
                vadDetector.resetState()
                suppressVadUntilElapsedMs = 0L
                isVoiceSessionRunning.set(true)
                _voiceState.value = VoiceLoopState.LISTENING
                audioCapture.start(
                    onFrame = { frame, rms ->
                        val state = _voiceState.value
                        val nowMs = SystemClock.elapsedRealtime()
                        val externalHeadset = audioPlayback.isExternalOutputConnected()
                        val inCooldown = nowMs < suppressVadUntilElapsedMs
                        val isAssistantSpeaking = state == VoiceLoopState.SPEAKING
                        val halfDuplexBlocked = !externalHeadset && (
                            (inCooldown && !isAssistantSpeaking) ||
                                state == VoiceLoopState.TRANSCRIBING ||
                                state == VoiceLoopState.GROUNDING ||
                                state == VoiceLoopState.THINKING
                            )

                        if (halfDuplexBlocked) {
                            _micAmplitude.value = 0f
                            return@start
                        }

                        _micAmplitude.value = (rms * 4.5f).coerceIn(0f, 1f)
                        vadDetector.processFrame(
                            frame = frame,
                            rms = rms,
                            isAssistantSpeaking = isAssistantSpeaking,
                            isExternalOutput = externalHeadset,
                            onBargeIn = { triggerBargeIn() },
                            onUtteranceReady = { samples ->
                                launchUtteranceTurn(samples)
                            },
                        )
                    },
                    onError = { err ->
                        isVoiceSessionRunning.set(false)
                        _lastError.value = err.message ?: "Microphone capture error"
                        _voiceState.value = VoiceLoopState.IDLE
                    },
                )
            } else {
                isVoiceSessionRunning.set(false)
                _lastError.value = "Speech models not downloaded yet. Tap Download Models to set up voice."
                _voiceState.value = VoiceLoopState.IDLE
            }
        }
    }

    override fun stopVoiceLoop() {
        isVoiceSessionRunning.set(false)
        audioCapture.stop()
        _micAmplitude.value = 0f
        triggerBargeInInternal(enterListeningAfter = false)
        _voiceState.value = VoiceLoopState.IDLE
        webGroundingClient.evictIdleSockets()
        refreshDiagnosticsSnapshot()
    }

    override fun triggerBargeIn() {
        triggerBargeInInternal(enterListeningAfter = true)
    }

    override fun setVoiceMode(mode: AssistantVoiceMode) {
        _voiceMode.value = mode
    }

    private fun triggerBargeInInternal(enterListeningAfter: Boolean) {
        isTurnAborted.set(true)
        _voiceState.value = VoiceLoopState.BARGE_IN
        audioPlayback.fadeOutAndFlush()
        webGroundingClient.cancelActiveCalls()
        llamaEngine.requestAbort()
        whisperEngine.requestAbort()
        piperVoiceManager.requestAbort()
        activeTurnJob?.cancel()
        activeTurnJob = null
        _streamingState.value = _streamingState.value.copy(partialReply = "")
        if (enterListeningAfter) {
            suppressVadUntilElapsedMs = 0L
            _voiceState.value = VoiceLoopState.LISTENING
        }
    }

    override fun submitTextPrompt(text: String) {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return
        _lastError.value = null
        val prevJob = activeTurnJob
        if (prevJob?.isActive == true) {
            triggerBargeInInternal(enterListeningAfter = false)
        }
        activeTurnJob = appScope.launch(defaultDispatcher) {
            prevJob?.cancelAndJoin()
            turnMutex.withLock {
                executeAssistantTurn(
                    utterancePcm = null,
                    explicitText = cleaned,
                    sttMs = 0L,
                )
            }
        }
    }

    private fun launchUtteranceTurn(samples: FloatArray) {
        if (samples.isEmpty()) return
        val curState = _voiceState.value
        if (curState == VoiceLoopState.TRANSCRIBING ||
            curState == VoiceLoopState.GROUNDING ||
            curState == VoiceLoopState.THINKING ||
            curState == VoiceLoopState.SPEAKING
        ) {
            return
        }
        val prevJob = activeTurnJob
        if (prevJob?.isActive == true) {
            triggerBargeInInternal(enterListeningAfter = false)
        }
        activeTurnJob = appScope.launch(defaultDispatcher) {
            prevJob?.cancelAndJoin()
            turnMutex.withLock {
                executeAssistantTurn(
                    utterancePcm = samples,
                    explicitText = null,
                    sttMs = 0L,
                )
            }
        }
    }

    private suspend fun executeAssistantTurn(
        utterancePcm: FloatArray?,
        explicitText: String?,
        sttMs: Long,
    ) {
        isTurnAborted.set(false)
        val prefs = preferencesRepository.userData.first()
        val memStatus = memoryWatchdog.inspect()
        val thermal = thermalGovernor.samplePolicy()

        if (memStatus.watermark == MemoryWatermark.RED) {
            llamaEngine.resetMemory()
            whisperEngine.close()
            piperVoiceManager.close()
            _lastError.value = "Memory ceiling approached (${memStatus.vmRssMb} MB). Caches reset safely."
            _voiceState.value = VoiceLoopState.IDLE
            refreshDiagnosticsSnapshot()
            return
        }

        val profile = if (prefs.useWhisperBaseSwap) {
            ModelProfile.PROFILE_C_WHISPER_BASE_SWAP
        } else {
            prefs.activeProfile
        }
        val allowDualTts = profile == ModelProfile.PROFILE_A_QWEN35_0_8B &&
            memStatus.watermark == MemoryWatermark.GREEN

        // Phase 1: Speech Recognition (or direct text input)
        var transcript = explicitText.orEmpty()
        var detectedLang = if (!explicitText.isNullOrBlank()) {
            languageStateMachine.detectTextLanguage(explicitText)
        } else {
            prefs.sessionLanguage
        }
        var measuredSttMs = sttMs

        if (utterancePcm != null) {
            _voiceState.value = VoiceLoopState.TRANSCRIBING
            val sttFile = modelProvisioner.sttModelFile(profile)
            if (!sttFile.exists()) {
                _lastError.value = "Missing STT model: ${profile.sttFileName}"
                _voiceState.value = VoiceLoopState.ERROR
                return
            }

            val isPhaseSwap = profile == ModelProfile.PROFILE_C_WHISPER_BASE_SWAP
            val t0 = SystemClock.elapsedRealtime()
            if (!whisperEngine.isLoaded) {
                whisperEngine.load(sttFile.absolutePath)
            }
            if (!whisperEngine.isMultilingual()) {
                _lastError.value = "Rejected non-multilingual Whisper model (.en)."
                whisperEngine.close()
                _voiceState.value = VoiceLoopState.ERROR
                return
            }

            val preprocessedPcm = normalizeSpeechForWhisper(utterancePcm)
            val sttResult = whisperEngine.transcribePoolFiltered(
                pcmFloat = preprocessedPcm,
                nSamples = preprocessedPcm.size,
                nThreads = thermal.sttThreads,
                allowedLanguages = prefs.enabledLanguages.toTypedArray(),
                sessionLangHint = languageStateMachine.sessionLanguage,
            )
            measuredSttMs = SystemClock.elapsedRealtime() - t0
            transcript = sttResult.transcript
            detectedLang = sttResult.detectedLanguage

            // Phase-swap or thermal throttling: free Whisper immediately before LLM decode!
            if (isPhaseSwap || thermal.tier != ThermalTier.COOL) {
                whisperEngine.close()
            }
        }

        if (transcript.isBlank() || isTurnAborted.get()) {
            vadDetector.resetState()
            vadDetector.resetState()
            _voiceState.value = if (isVoiceSessionRunning.get()) VoiceLoopState.LISTENING else VoiceLoopState.IDLE
            return
        }

        if (utterancePcm != null && (isResidualSelfEcho(transcript) || isWhisperHallucination(transcript))) {
            Log.i("VerbaOrchestrator", "Dropped residual acoustic echo / repetitive hallucination transcript: '$transcript'")
            vadDetector.resetState()
            vadDetector.resetState()
            _voiceState.value = if (isVoiceSessionRunning.get()) VoiceLoopState.LISTENING else VoiceLoopState.IDLE
            return
        }

        // Smart Dictate in Companion:
        // Automatically clean speech disfluencies, filler words (um, uh, like), and stutters from user speech!
        val effectiveTranscript = if (RamblerCleaner.needsCleaning(transcript)) {
            val polished = RamblerCleaner.clean(transcript)
            Log.i("VerbaOrchestrator", "Rambler Smart Dictate cleaned in companion: '$transcript' -> '$polished'")
            polished
        } else {
            transcript
        }

        languageStateMachine.updateSessionLanguage(detectedLang)
        Log.i("VerbaOrchestrator", "User turn STT transcribed ($measuredSttMs ms, lang=$detectedLang): '$effectiveTranscript'")
        _streamingState.value = StreamingAssistantState(
            partialTranscript = effectiveTranscript,
            partialReply = "",
            activeLanguage = detectedLang,
        )

        val sessionId = _activeSessionId.value
        val nowMs = System.currentTimeMillis()
        conversationRepository.recordTurn(
            sessionTitle = effectiveTranscript,
            turn = VoiceTurn(
                sessionId = sessionId,
                role = TurnRole.USER,
                text = effectiveTranscript,
                detectedLanguage = detectedLang,
                targetLanguage = detectedLang,
                timestampEpochMs = nowMs,
                sttMs = measuredSttMs,
            ),
        )

        if (_voiceMode.value == AssistantVoiceMode.SMART_DICTATE) {
            vadDetector.resetState()
            _voiceState.value = if (isVoiceSessionRunning.get()) VoiceLoopState.LISTENING else VoiceLoopState.IDLE
            refreshDiagnosticsSnapshot(lastSttMs = measuredSttMs)
            return
        }

        // Phase 2: Zero-Token Intent Router + Staggered Online Grounding (BEFORE LLM!)
        val isOnline = networkMonitor.isOnline.first()
        val routed = IntentRouter.classify(effectiveTranscript)
        var webFactsBlock: String? = null
        var citations: List<WebCitation> = emptyList()
        var webMs = 0L
        var webCacheHit = false

        val shouldGround = prefs.liveWebGroundingEnabled &&
            isOnline &&
            routed.intent != GroundingIntent.OFFLINE_CHAT &&
            !(thermal.skipOptionalWeb && routed.intent == GroundingIntent.LIVE_WEB)

        if (shouldGround) {
            _voiceState.value = VoiceLoopState.GROUNDING
            // Play cached micro-ack immediately with 0 TTS startup delay
            appScope.launch(ioDispatcher) {
                audioPlayback.playMicroAckIfCached(detectedLang)
            }
            val grounding = webGroundingClient.fetchGroundingIfNeeded(
                routed = routed,
                prefs = prefs,
                langCode = detectedLang,
                maxSnippets = thermal.maxWebSnippets,
            )
            if (grounding != null) {
                webFactsBlock = grounding.formattedFactsBlock
                citations = grounding.citations
                webMs = grounding.latencyMs
                webCacheHit = grounding.cacheHit
            }
        }

        if (isTurnAborted.get()) return

        // Phase 3: LLM Decode + TagParser + SentenceChunker -> Piper Streaming TTS
        _voiceState.value = VoiceLoopState.THINKING
        _streamingState.value = _streamingState.value.copy(citations = citations)

        val llmFile = modelProvisioner.llmModelFile(profile)
        val hasRealLlm = llmFile.exists()

        val replyStartMs = SystemClock.elapsedRealtime()
        var ttftMs = 0L
        var generatedTokens = 0
        var targetReplyLang = detectedLang
        val fullReplyBuilder = StringBuilder(256)
        var cleanedAssistantText = ""

        if (hasRealLlm) {
            if (!ensureLlmLoaded(profile, thermal.decodeThreads, thermal.prefillThreads)) {
                _lastError.value = "Failed to load ${profile.llmDisplayName} engine."
                vadDetector.resetState()
                _voiceState.value = if (isVoiceSessionRunning.get()) VoiceLoopState.LISTENING else VoiceLoopState.IDLE
                return
            }
            val effectiveMaxTokens = if (routed.isTutorRequest) {
                minOf(thermal.maxTokens, 42)
            } else {
                minOf(thermal.maxTokens, 32)
            }
            val systemPrompt = languageStateMachine.buildSystemPrompt(isTutorMode = routed.isTutorRequest)
            contextWindowManager.setSystemPrompt(systemPrompt, llamaEngine)
            val wrappedTurn = languageStateMachine.wrapUserTurn(
                sttLang = detectedLang,
                transcript = effectiveTranscript,
                webFactsBlock = webFactsBlock,
                isTutorMode = routed.isTutorRequest,
            )
            val promptDelta = contextWindowManager.preparePromptDelta(
                llamaEngine = llamaEngine,
                profile = profile,
                nCtx = activeCtxTokens,
                maxGenTokens = effectiveMaxTokens,
                incomingUserContent = wrappedTurn,
                watermark = memStatus.watermark,
            )

            val sentenceChannel = Channel<String>(capacity = 16)
            val playbackChannel = Channel<Pair<String, Pair<FloatArray, Int>>>(capacity = 12)
            var ttsFailure = false
            val revealedTextBuilder = StringBuilder(256)
            val wordSplitRegex = Regex("\\S+\\s*")

            val playbackJob = appScope.launch(ioDispatcher) {
                var spokeAny = false
                try {
                    for ((clauseText, audioData) in playbackChannel) {
                        val (samples, sampleRateHz) = audioData
                        if (isTurnAborted.get()) continue
                        if (samples.isNotEmpty() && !ttsFailure) {
                            spokeAny = true
                            _voiceState.value = VoiceLoopState.SPEAKING
                            audioPlayback.prepareForPlayback()

                            val basePrefix = if (revealedTextBuilder.isEmpty()) {
                                ""
                            } else {
                                "${revealedTextBuilder.toString().trimEnd()} "
                            }
                            val durationMs = ((samples.size.toLong() * 1000L) / sampleRateHz.coerceAtLeast(1))
                                .coerceAtLeast(180L)
                            val revealJob = appScope.launch {
                                val tokens = wordSplitRegex.findAll(clauseText).map { it.value }.toList()
                                if (tokens.isEmpty()) {
                                    _streamingState.value = _streamingState.value.copy(
                                        partialReply = basePrefix + clauseText,
                                    )
                                    return@launch
                                }
                                val stepMs = (durationMs * 0.90 / tokens.size).toLong().coerceIn(45L, 420L)
                                val partialClause = StringBuilder(clauseText.length)
                                for (token in tokens) {
                                    if (isTurnAborted.get()) break
                                    partialClause.append(token)
                                    _streamingState.value = _streamingState.value.copy(
                                        partialReply = basePrefix + partialClause.toString(),
                                    )
                                    kotlinx.coroutines.delay(stepMs)
                                }
                            }
                            audioPlayback.writeFloatSamples(samples, sampleRateHz)
                            revealJob.cancel()
                            if (revealedTextBuilder.isNotEmpty()) {
                                revealedTextBuilder.append(' ')
                            }
                            revealedTextBuilder.append(clauseText)
                            lastAssistantSpokenText = revealedTextBuilder.toString()
                            lastAssistantSpeechEndMs = SystemClock.elapsedRealtime()
                            _streamingState.value = _streamingState.value.copy(
                                partialReply = lastAssistantSpokenText,
                            )
                        } else {
                            if (revealedTextBuilder.isNotEmpty()) {
                                revealedTextBuilder.append(' ')
                            }
                            revealedTextBuilder.append(clauseText)
                            _streamingState.value = _streamingState.value.copy(
                                partialReply = revealedTextBuilder.toString(),
                            )
                        }
                    }
                } finally {
                    audioPlayback.finishPlayback()
                    if (!isTurnAborted.get()) {
                        if (spokeAny) {
                            // Wait for hardware AudioTrack DMA buffer + room echo decay before re-enabling mic VAD.
                            lastAssistantSpeechEndMs = SystemClock.elapsedRealtime()
                            val decayMs = if (audioPlayback.isExternalOutputConnected()) 80L else 950L
                            suppressVadUntilElapsedMs = lastAssistantSpeechEndMs + decayMs
                        } else {
                            suppressVadUntilElapsedMs = SystemClock.elapsedRealtime() + 150L
                        }
                        vadDetector.resetState()
                    }
                }
            }

            val synthJob = appScope.launch(ioDispatcher) {
                try {
                    for (sentence in sentenceChannel) {
                        if (isTurnAborted.get()) continue
                        if (ttsFailure) {
                            playbackChannel.send(sentence to (FloatArray(0) to 22_050))
                            continue
                        }
                        var emittedAudio = false
                        val spoke = piperVoiceManager.synthesizeStreaming(
                            text = sentence,
                            langCode = targetReplyLang,
                            allowDualCache = allowDualTts,
                            memoryWatermark = memoryWatchdog.inspect().watermark,
                        ) { chunk, sampleRateHz ->
                            if (!isTurnAborted.get() && chunk.isNotEmpty()) {
                                emittedAudio = true
                                kotlinx.coroutines.runBlocking {
                                    playbackChannel.send(sentence to (chunk to sampleRateHz))
                                }
                            }
                        }
                        if ((!spoke || !emittedAudio) && !isTurnAborted.get()) {
                            Log.w("VerbaOrchestrator", "TTS returned false for locale=$targetReplyLang")
                            ttsFailure = true
                            playbackChannel.send(sentence to (FloatArray(0) to 22_050))
                        }
                    }
                } finally {
                    playbackChannel.close()
                }
            }

            val isExplicitSwitch = effectiveTranscript.lowercase().let {
                it.contains("switch to") || it.contains("speak in") || it.contains("talk in") ||
                    it.contains("habla en") || it.contains("háblame en")
            }
            val preferredVoiceLang = if (!isExplicitSwitch && (prefs.sessionLanguage == "en" || detectedLang == "en")) {
                "en"
            } else {
                detectedLang
            }
            val shouldLockVoice = (prefs.sessionLanguage == "en" || detectedLang == "en") && !isExplicitSwitch
            val chunker = SentenceChunker()
            val tagParser = TagParser(
                fallbackLang = preferredVoiceLang,
                lockToFallback = shouldLockVoice,
            ) { resolvedCode ->
                targetReplyLang = resolvedCode
                languageStateMachine.updateSessionLanguage(resolvedCode)
                _streamingState.value = _streamingState.value.copy(activeLanguage = resolvedCode)
                // Overlap eMMC Piper model load while Sentence 1 continues generating!
                piperVoiceManager.prepareLanguageAsync(
                    langCode = resolvedCode,
                    allowDualCache = allowDualTts,
                    memoryWatermark = memStatus.watermark,
                )
            }

            generatedTokens = withContext(ioDispatcher) {
                llamaEngine.generateStream(
                    promptDelta = promptDelta,
                    maxTokens = effectiveMaxTokens,
                    decodeThreads = thermal.decodeThreads,
                    prefillThreads = thermal.prefillThreads,
                    enforceLangGrammar = false,
                ) { tokenUtf8 ->
                    if (isTurnAborted.get()) return@generateStream
                    if (ttftMs == 0L) {
                        ttftMs = SystemClock.elapsedRealtime() - replyStartMs
                    }
                    val cleanDelta = tagParser.acceptChunk(tokenUtf8)
                    if (cleanDelta.isNotEmpty()) {
                        fullReplyBuilder.append(cleanDelta)
                        chunker.pushTextNonBlocking(cleanDelta, sentenceChannel)
                    }
                }
            }

            if (generatedTokens < 0 && !isTurnAborted.get()) {
                _lastError.value = "On-device response generation stopped (code $generatedTokens)."
            }

            val tail = tagParser.flushRemaining()
            if (tail.isNotEmpty() && !isTurnAborted.get()) {
                fullReplyBuilder.append(tail)
                chunker.pushText(tail, sentenceChannel)
            }
            chunker.flush(sentenceChannel)
            sentenceChannel.close()
            synthJob.join()
            playbackJob.join()

            val finalText = fullReplyBuilder.toString()
                .replace(Regex("(?s)<think>.*?</think>"), "")
                .replace("</think>", "")
                .replace(Regex("^\\[lang:[a-zA-Z]{2}\\]\\s*"), "")
                .replace(Regex("[*_`~#\\p{So}]|[\\uD83C-\\uDBFF][\\uDC00-\\uDFFF]"), "")
                .trim()
            cleanedAssistantText = finalText
            if (finalText.isNotEmpty() && !isTurnAborted.get()) {
                contextWindowManager.recordCompletedTurn(
                    userContent = wrappedTurn,
                    assistantContent = "[lang:$targetReplyLang] $finalText",
                    llamaEngine = llamaEngine,
                )
            }
        } else {
            _lastError.value = "Offline weights (${profile.llmFileName}) not downloaded yet. Tap Download Models."
            _voiceState.value = VoiceLoopState.IDLE
            return
        }

        val totalMs = (SystemClock.elapsedRealtime() - replyStartMs).coerceAtLeast(1L)
        val tokPerSec = if (generatedTokens > 0) {
            (generatedTokens.toFloat() * 1000f) / totalMs.toFloat()
        } else {
            0f
        }

        val finalReply = if (cleanedAssistantText.isNotBlank()) cleanedAssistantText else fullReplyBuilder.toString().trim()
        if (finalReply.isNotEmpty() && !isTurnAborted.get()) {
            Log.i("VerbaOrchestrator", "Assistant turn completed: TTFT=${ttftMs}ms, totalMs=${totalMs}ms, tok/s=$tokPerSec, reply='$finalReply'")
            lastAssistantSpokenText = finalReply
            conversationRepository.recordTurn(
                sessionTitle = transcript,
                turn = VoiceTurn(
                    sessionId = sessionId,
                    role = TurnRole.ASSISTANT,
                    text = finalReply,
                    detectedLanguage = detectedLang,
                    targetLanguage = targetReplyLang,
                    timestampEpochMs = System.currentTimeMillis(),
                    sttMs = measuredSttMs,
                    webMs = webMs,
                    llmTtftMs = ttftMs,
                    tokensPerSec = tokPerSec,
                    piperSwapMs = piperVoiceManager.lastSwapMs,
                    citations = citations,
                ),
            )
            if (targetReplyLang in prefs.enabledLanguages) {
                preferencesRepository.setSessionLanguage(targetReplyLang)
            }
        }

        _streamingState.value = _streamingState.value.copy(
            partialReply = "",
            activeLanguage = targetReplyLang,
        )
        vadDetector.resetState()
        _voiceState.value = if (isVoiceSessionRunning.get()) VoiceLoopState.LISTENING else VoiceLoopState.IDLE
        refreshDiagnosticsSnapshot(
            lastSttMs = measuredSttMs,
            lastWebMs = webMs,
            webCacheHit = webCacheHit,
            lastTtftMs = ttftMs,
            lastTokPerSec = tokPerSec,
        )
    }

    private fun normalizeSpeechForWhisper(pcm: FloatArray): FloatArray {
        if (pcm.isEmpty()) return pcm
        var sum = 0.0
        for (sample in pcm) {
            sum += sample
        }
        val mean = (sum / pcm.size).toFloat()

        var maxAbs = 0f
        val centered = FloatArray(pcm.size)
        for (i in pcm.indices) {
            val s = pcm[i] - mean
            centered[i] = s
            val absVal = kotlin.math.abs(s)
            if (absVal > maxAbs) maxAbs = absVal
        }

        // Adaptive speech leveler matching Pixel Rambler dynamics:
        // Amplifies soft voices and quiet pronunciations (down to 0.003f) smoothly up to 12.0x,
        // ensuring Whisper hears every syllable clearly without digital clipping.
        if (maxAbs in 0.003f..0.75f) {
            val gain = (0.85f / maxAbs).coerceIn(1.0f, 12.0f)
            for (i in centered.indices) {
                centered[i] = (centered[i] * gain).coerceIn(-1.0f, 1.0f)
            }
        }
        return centered
    }

    override suspend fun rewriteTextWithTool(text: String, tool: WritingToolType): String = turnMutex.withLock {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return@withLock ""
        val prefs = preferencesRepository.userData.first()
        val profile = if (prefs.useWhisperBaseSwap) {
            ModelProfile.PROFILE_C_WHISPER_BASE_SWAP
        } else {
            prefs.activeProfile
        }
        val thermal = thermalGovernor.samplePolicy()
        if (!ensureLlmLoaded(profile, thermal.decodeThreads, thermal.prefillThreads)) {
            return@withLock trimmed
        }
        val instruction = when (tool) {
            WritingToolType.PROOFREAD ->
                "Fix all grammar, spelling, and punctuation errors in the text while preserving its exact tone and meaning. Output ONLY the corrected text without preamble, explanations, or quotes."
            WritingToolType.PROFESSIONAL ->
                "Rewrite the text in a polished, articulate, professional, and courteous tone suitable for business or workplace communication. Output ONLY the rewritten text without preamble, explanations, or quotes."
            WritingToolType.CASUAL ->
                "Rewrite the text in a natural, friendly, warm, and casual conversational tone. Output ONLY the rewritten text without preamble, explanations, or quotes."
            WritingToolType.CONCISE ->
                "Rewrite the text to be clear, crisp, and concise, eliminating fluff and wordiness while keeping the essential message. Output ONLY the condensed text without preamble, explanations, or quotes."
            WritingToolType.SPANISH ->
                "Translate and rewrite the text into natural, fluent, native Spanish. Output ONLY the Spanish translation without preamble, explanations, or quotes."
        }
        val prompt = llamaEngine.formatChatPrompt(
            roles = arrayOf("system", "user"),
            contents = arrayOf(instruction, trimmed),
            addAssistant = true,
            disableThinking = true,
        )
        if (prompt.isEmpty()) return@withLock trimmed
        val resultBuilder = StringBuilder(trimmed.length + 64)
        try {
            llamaEngine.resetMemory()
            contextWindowManager.markNeedsRebuild()
            withContext(ioDispatcher) {
                llamaEngine.generateStream(
                    promptDelta = prompt,
                    maxTokens = 256,
                    decodeThreads = thermal.decodeThreads,
                    prefillThreads = thermal.prefillThreads,
                    enforceLangGrammar = false,
                    temperature = 0.3f,
                    topP = 0.90f,
                ) { chunk ->
                    resultBuilder.append(chunk)
                }
            }
        } finally {
            llamaEngine.resetMemory()
            contextWindowManager.markNeedsRebuild()
        }
        val clean = resultBuilder.toString()
            .replace(Regex("<think>[\\s\\S]*?</think>"), "")
            .replace(Regex("[*_`~#]"), "")
            .trim()
            .trim('"', '\'')
        if (clean.isNotBlank()) clean else trimmed
    }

    private fun isResidualSelfEcho(transcript: String): Boolean {
        val elapsedSinceSpeechMs = SystemClock.elapsedRealtime() - lastAssistantSpeechEndMs
        if (elapsedSinceSpeechMs < 0L || elapsedSinceSpeechMs > 7_000L) return false
        val spokenWords = lastAssistantSpokenText.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
            .toSet()
        if (spokenWords.isEmpty()) return false
        val heardWords = transcript.lowercase()
            .split(Regex("[^a-z0-9]+"))
            .filter { it.length >= 3 }
        if (heardWords.isEmpty()) return false
        val overlap = heardWords.count { it in spokenWords }
        return (overlap.toFloat() / heardWords.size.toFloat()) >= 0.55f
    }

    private fun isWhisperHallucination(transcript: String): Boolean {
        val lower = transcript.trim().lowercase()
        if (lower.contains("thank you for watching") ||
            lower.contains("thanks for watching") ||
            lower.contains("subtitles by") ||
            lower.contains("subscribe") ||
            lower.contains("amara.org") ||
            lower.contains("captioned by")
        ) {
            return true
        }
        val words = lower.split(Regex("[^a-z0-9]+")).filter { it.isNotBlank() }
        if (words.size >= 3) {
            val unique = words.toSet()
            if (unique.size == 1) return true
            if (words.size >= 4 && unique.size <= 2) return true
        }
        return false
    }

    private fun ensureLlmLoaded(profile: ModelProfile, decodeThreads: Int, prefillThreads: Int): Boolean {
        if (llamaEngine.isLoaded && loadedProfile == profile) return true
        llamaEngine.close()
        val llmFile = modelProvisioner.llmModelFile(profile)
        val is08b = profile == ModelProfile.PROFILE_A_QWEN35_0_8B
        activeCtxTokens = memoryWatchdog.recommendedContextCap(profile.defaultContextTokens, is08b)
        val ok = llamaEngine.load(
            modelPath = llmFile.absolutePath,
            nCtx = activeCtxTokens,
            nThreads = decodeThreads,
            nThreadsBatch = prefillThreads,
        )
        if (ok) {
            loadedProfile = profile
        }
        return ok
    }

    override fun switchLanguage(languageCode: String) {
        appScope.launch(ioDispatcher) {
            languageStateMachine.updateSessionLanguage(languageCode)
            preferencesRepository.setSessionLanguage(languageCode)
            val mem = memoryWatchdog.inspect()
            val prefs = preferencesRepository.userData.first()
            val allowDual = prefs.activeProfile == ModelProfile.PROFILE_A_QWEN35_0_8B &&
                mem.watermark == MemoryWatermark.GREEN
            piperVoiceManager.prepareLanguageAsync(languageCode, allowDual, mem.watermark)
            _streamingState.value = _streamingState.value.copy(activeLanguage = languageCode)
            refreshDiagnosticsSnapshot()
        }
    }

    override fun replayTurn(turn: VoiceTurn) {
        appScope.launch(ioDispatcher) {
            val mem = memoryWatchdog.inspect()
            val prefs = preferencesRepository.userData.first()
            val allowDual = prefs.activeProfile == ModelProfile.PROFILE_A_QWEN35_0_8B &&
                mem.watermark == MemoryWatermark.GREEN
            lastAssistantSpokenText = turn.text
            _voiceState.value = VoiceLoopState.SPEAKING
            suppressVadUntilElapsedMs = Long.MAX_VALUE
            audioPlayback.prepareForPlayback()
            try {
                piperVoiceManager.synthesizeStreaming(
                    text = turn.text,
                    langCode = turn.targetLanguage,
                    allowDualCache = allowDual,
                    memoryWatermark = mem.watermark,
                ) { chunk, rate ->
                    audioPlayback.writeFloatSamples(chunk, rate)
                }
            } finally {
                audioPlayback.finishPlayback()
                lastAssistantSpeechEndMs = SystemClock.elapsedRealtime()
                suppressVadUntilElapsedMs = lastAssistantSpeechEndMs + 950L
            }
            vadDetector.resetState()
            _voiceState.value = if (isVoiceSessionRunning.get()) VoiceLoopState.LISTENING else VoiceLoopState.IDLE
        }
    }

    override fun startNewSession() {
        stopVoiceLoop()
        contextWindowManager.clearHistory()
        llamaEngine.resetMemory()
        _activeSessionId.value = UUID.randomUUID().toString()
        _streamingState.value = StreamingAssistantState(activeLanguage = languageStateMachine.sessionLanguage)
        appScope.launch(ioDispatcher) {
            if (llamaEngine.isLoaded) {
                val thermal = thermalGovernor.samplePolicy()
                contextWindowManager.prewarmSystemPrompt(
                    prompt = languageStateMachine.buildSystemPrompt(),
                    llamaEngine = llamaEngine,
                    prefillThreads = thermal.prefillThreads,
                )
            }
        }
    }

    override fun openSession(sessionId: String) {
        stopVoiceLoop()
        _activeSessionId.value = sessionId
        _streamingState.value = StreamingAssistantState(activeLanguage = languageStateMachine.sessionLanguage)
        appScope.launch(ioDispatcher) {
            contextWindowManager.clearHistory()
            llamaEngine.resetMemory()
            val turns = conversationRepository.observeTurns(sessionId).first().takeLast(6)
            var idx = 0
            while (idx + 1 < turns.size) {
                val u = turns[idx]
                val a = turns[idx + 1]
                if (u.role == TurnRole.USER && a.role == TurnRole.ASSISTANT) {
                    contextWindowManager.recordCompletedTurn(
                        userContent = "[stt_lang:${u.detectedLanguage}][session_lang:${u.targetLanguage}] ${u.text}",
                        assistantContent = "[lang:${a.targetLanguage}] ${a.text}",
                        llamaEngine = llamaEngine,
                    )
                    idx += 2
                } else {
                    idx += 1
                }
            }
        }
    }

    override fun refreshDiagnosticsAndModels() {
        _modelsStatus.value = modelProvisioner.scanProvisionedStatus()
        _voicePacks.value = VoiceRegistry.scanInstalled(modelProvisioner.ttsDir)
        refreshDiagnosticsSnapshot()
    }

    override fun downloadVoicePack(locale: String) {
        val spec = modelProvisioner.downloadSpecForVoiceLocale(locale) ?: run {
            _lastError.value = "Use Import for $locale custom ONNX voice weights."
            return
        }
        provisionJob?.cancel()
        ModelDownloadService.start(context)
        provisionJob = appScope.launch(ioDispatcher) {
            val totalExpected = spec.expectedSizeBytes.coerceAtLeast(1L)
            try {
                _provisionProgress.value = ModelProvisionProgress(
                    activeLabel = "Downloading ${spec.label}",
                    progressFraction = 0f,
                    downloadedBytes = 0L,
                    totalBytes = totalExpected,
                    isRunning = true,
                )
                val res = modelProvisioner.downloadArtifact(spec) { telemetry ->
                    _provisionProgress.value = ModelProvisionProgress(
                        activeLabel = "Downloading ${spec.label}",
                        progressFraction = telemetry.fraction,
                        downloadedBytes = telemetry.downloadedBytes,
                        totalBytes = telemetry.totalBytes,
                        speedBytesPerSec = telemetry.speedBytesPerSec,
                        isRunning = true,
                    )
                }
                if (res.isSuccess) {
                    if (locale == "en_US") {
                        piperVoiceManager.reloadCachedVoices()
                    }
                    _provisionProgress.value = ModelProvisionProgress(
                        activeLabel = "${spec.label} ready",
                        progressFraction = 1f,
                        downloadedBytes = res.getOrNull()?.length() ?: totalExpected,
                        totalBytes = res.getOrNull()?.length() ?: totalExpected,
                        isRunning = false,
                        isFailed = false,
                        statusMessage = "${spec.label} downloaded & tokenized.",
                    )
                } else {
                    val msg = res.exceptionOrNull()?.message ?: "Download failed for ${spec.label}"
                    _provisionProgress.value = ModelProvisionProgress(
                        activeLabel = spec.label,
                        isRunning = false,
                        isFailed = true,
                        statusMessage = "$msg — Tap Download to resume.",
                    )
                    _lastError.value = msg
                }
            } catch (_: CancellationException) {
                _provisionProgress.value = _provisionProgress.value.copy(
                    isRunning = false,
                    isFailed = true,
                    statusMessage = "Voice download paused.",
                )
            } finally {
                refreshDiagnosticsAndModels()
            }
        }
    }

    override fun selectModelProfile(profile: ModelProfile) {
        appScope.launch(ioDispatcher) {
            preferencesRepository.setActiveProfile(profile)
            preferencesRepository.setUseWhisperBaseSwap(profile == ModelProfile.PROFILE_C_WHISPER_BASE_SWAP)
            if (loadedProfile != profile) {
                llamaEngine.close()
                whisperEngine.close()
                loadedProfile = null
            }
            refreshDiagnosticsAndModels()
        }
    }

    override fun importModelFile(uriString: String, targetRelativePath: String) {
        provisionJob?.cancel()
        ModelDownloadService.start(context)
        provisionJob = appScope.launch(ioDispatcher) {
            _provisionProgress.value = ModelProvisionProgress(
                activeLabel = "Importing $targetRelativePath…",
                progressFraction = 0.25f,
                isRunning = true,
            )
            val result = modelProvisioner.importFromUri(Uri.parse(uriString), targetRelativePath)
            result.fold(
                onSuccess = { file ->
                    _provisionProgress.value = ModelProvisionProgress(
                        activeLabel = "Imported ${file.name}",
                        progressFraction = 1.0f,
                        isRunning = false,
                        statusMessage = "SHA-256 verified: ${modelProvisioner.computeSha256(file).take(12)}…",
                    )
                    refreshDiagnosticsAndModels()
                },
                onFailure = { err ->
                    _provisionProgress.value = ModelProvisionProgress(
                        isRunning = false,
                        statusMessage = err.message ?: "Import failed",
                    )
                    _lastError.value = err.message
                },
            )
        }
    }

    override fun cancelModelDownload() {
        provisionJob?.cancel()
        provisionJob = null
        ModelDownloadService.stop(context)
    }

    override fun downloadRecommendedPack(profile: ModelProfile, languages: Set<String>) {
        provisionJob?.cancel()
        ModelDownloadService.start(context)
        provisionJob = appScope.launch(ioDispatcher) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            val wakeLock = pm?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VerbaEdge::ModelDownload")?.apply {
                setReferenceCounted(false)
                runCatching { acquire(30 * 60 * 1000L) }
            }
            val wm = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager

            @Suppress("DEPRECATION")
            val wifiLock = wm?.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "VerbaEdge::ModelDownloadWifi")?.apply {
                setReferenceCounted(false)
                runCatching { acquire() }
            }

            try {
                val manifest = modelProvisioner.buildDownloadManifestForPreset(profile, languages)
                val totalItems = manifest.size.coerceAtLeast(1)
                val totalExpectedBytes = manifest.sumOf { it.expectedSizeBytes }.coerceAtLeast(1L)
                var completedBytes = 0L

                for ((idx, spec) in manifest.withIndex()) {
                    _provisionProgress.value = ModelProvisionProgress(
                        activeLabel = "Downloading ${spec.label} (${idx + 1}/$totalItems)",
                        progressFraction = (completedBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 0.99f),
                        downloadedBytes = completedBytes,
                        totalBytes = totalExpectedBytes,
                        isRunning = true,
                    )
                    val res = modelProvisioner.downloadArtifact(spec) { telemetry ->
                        val overallDownloaded = completedBytes + telemetry.downloadedBytes
                        val overallFraction = (overallDownloaded.toFloat() / totalExpectedBytes.toFloat())
                            .coerceIn(0f, 0.99f)
                        _provisionProgress.value = ModelProvisionProgress(
                            activeLabel = "Downloading ${spec.label} (${idx + 1}/$totalItems)",
                            progressFraction = overallFraction,
                            downloadedBytes = overallDownloaded,
                            totalBytes = totalExpectedBytes,
                            speedBytesPerSec = telemetry.speedBytesPerSec,
                            isRunning = true,
                        )
                    }
                    if (res.isFailure) {
                        val msg = res.exceptionOrNull()?.message ?: "Download failed for ${spec.label}"
                        _provisionProgress.value = ModelProvisionProgress(
                            activeLabel = spec.label,
                            progressFraction = (completedBytes.toFloat() / totalExpectedBytes.toFloat()).coerceIn(0f, 0.99f),
                            downloadedBytes = completedBytes,
                            totalBytes = totalExpectedBytes,
                            isRunning = false,
                            isFailed = true,
                            statusMessage = "$msg — Tap Resume to continue.",
                        )
                        _lastError.value = msg
                        refreshDiagnosticsAndModels()
                        return@launch
                    }
                    completedBytes += res.getOrNull()?.length() ?: spec.expectedSizeBytes
                }

                preferencesRepository.setActiveProfile(profile)
                preferencesRepository.setEnabledLanguages(languages)
                preferencesRepository.setOnboardingCompleted(true)
                _provisionProgress.value = ModelProvisionProgress(
                    activeLabel = "All models ready",
                    progressFraction = 1.0f,
                    downloadedBytes = completedBytes,
                    totalBytes = completedBytes,
                    isRunning = false,
                    isFailed = false,
                    statusMessage = "Preset downloaded, tokenized & verified.",
                )
                refreshDiagnosticsAndModels()
                appScope.launch(ioDispatcher) {
                    precacheMicroAcks(languages)
                }
            } catch (_: CancellationException) {
                _provisionProgress.value = _provisionProgress.value.copy(
                    isRunning = false,
                    isFailed = true,
                    statusMessage = "Download paused. Tap Resume to continue.",
                )
                refreshDiagnosticsAndModels()
            } finally {
                runCatching { if (wifiLock?.isHeld == true) wifiLock.release() }
                runCatching { if (wakeLock?.isHeld == true) wakeLock.release() }
            }
        }
    }

    private suspend fun precacheMicroAcks(languages: Set<String>) {
        val mem = memoryWatchdog.inspect()
        for (lang in languages) {
            val option = SupportedLanguages.byCode(lang)
            val synthesized = piperVoiceManager.synthesizeOnce(
                text = option.microAckText,
                langCode = option.code,
                allowDualCache = false,
                memoryWatermark = mem.watermark,
            )
            if (synthesized != null) {
                audioPlayback.cacheMicroAck(option.code, synthesized.first, synthesized.second)
            }
        }
    }

    override fun resolveCityCoordinates(cityName: String) {
        val trimmed = cityName.trim()
        if (trimmed.isEmpty()) return
        appScope.launch(ioDispatcher) {
            val prefs = preferencesRepository.userData.first()
            val resolved = webGroundingClient.geocodeHomeCity(trimmed, prefs.sessionLanguage)
            if (resolved != null) {
                preferencesRepository.setHomeCity(resolved.cityLabel, resolved.latitude, resolved.longitude)
            } else {
                _lastError.value = "Could not resolve city '$trimmed' (check network or try again)."
            }
        }
    }

    override fun clearError() {
        _lastError.value = null
    }

    private fun refreshDiagnosticsSnapshot(
        lastSttMs: Long = _diagnostics.value.lastSttMs,
        lastWebMs: Long = _diagnostics.value.lastWebMs,
        webCacheHit: Boolean = _diagnostics.value.webCacheHit,
        lastTtftMs: Long = _diagnostics.value.lastLlmTtftMs,
        lastTokPerSec: Float = _diagnostics.value.lastTokensPerSec,
    ) {
        val mem = memoryWatchdog.inspect()
        val thermal = thermalGovernor.samplePolicy()
        appScope.launch(ioDispatcher) {
            val prefs = preferencesRepository.userData.first()
            val profile = if (prefs.useWhisperBaseSwap) {
                ModelProfile.PROFILE_C_WHISPER_BASE_SWAP
            } else {
                prefs.activeProfile
            }
            _diagnostics.value = DiagnosticsSnapshot(
                vmRssMb = mem.vmRssMb,
                vmHwmMb = mem.vmHwmMb,
                availMemMb = mem.availMemMb,
                memoryWatermark = mem.watermark,
                thermalHeadroom = thermal.headroom,
                thermalTier = thermal.tier,
                isCharging = thermal.isCharging,
                isPowerSaveMode = thermal.isPowerSaveMode,
                activeModelProfile = profile,
                activeLlmName = profile.llmDisplayName,
                activeSttName = profile.sttDisplayName,
                activeVoiceLocale = piperVoiceManager.currentLocale()
                    .ifBlank { VoiceRegistry.localeForLanguage(prefs.sessionLanguage) },
                activeContextTokens = llamaEngine.pastTokens(),
                maxContextTokens = activeCtxTokens,
                deltaNetResets = contextWindowManager.deltaNetResetCount,
                lastSttMs = lastSttMs,
                lastWebMs = lastWebMs,
                webCacheHit = webCacheHit,
                lastLlmTtftMs = lastTtftMs,
                lastTokensPerSec = lastTokPerSec,
                lastPiperSwapMs = piperVoiceManager.lastSwapMs,
                previousExitWasMemoryLimiter = mem.previousExitWasMemoryLimiter,
            )
        }
    }
}
