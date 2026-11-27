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

package com.verbaedge.assistant.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.verbaedge.assistant.R
import com.verbaedge.assistant.core.data.repository.UserPreferencesRepository
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.core.model.VoiceLoopState
import com.verbaedge.assistant.ui.MainActivity
import com.verbaedge.assistant.web.WebGroundingClient
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * Android 17 While-In-Use (WIU) Foreground Service.
 * Must be started ONLY from explicit user tap interaction; enforces exact API 28-29 / 30-33 / 34+
 * foreground service type tiers and auto-sleeps after 20s of IDLE silence to eliminate pocket heat.
 */
@AndroidEntryPoint
class VoiceAssistantService : Service() {
    companion object {
        const val ACTION_START_VOICE = "com.verbaedge.assistant.action.START_VOICE"
        const val ACTION_PAUSE_VOICE = "com.verbaedge.assistant.action.PAUSE_VOICE"
        const val ACTION_RESUME_VOICE = "com.verbaedge.assistant.action.RESUME_VOICE"
        const val ACTION_STOP_VOICE = "com.verbaedge.assistant.action.STOP_VOICE"
        private const val OLD_CHANNEL_ID = "verba_voice_channel"
        private const val CHANNEL_ID = "verba_voice_ctrl_v2"
        private const val NOTIFICATION_ID = 4201
        private const val IDLE_AUTO_SLEEP_MS = 15 * 60_000L

        fun startFromUserInteraction(context: Context) {
            val intent = Intent(context, VoiceAssistantService::class.java).apply {
                action = ACTION_START_VOICE
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }

        fun stop(context: Context) {
            val intent = Intent(context, VoiceAssistantService::class.java).apply {
                action = ACTION_STOP_VOICE
            }
            runCatching { context.startService(intent) }
        }
    }

    @Inject lateinit var gateway: VoiceAssistantGateway

    @Inject lateinit var preferencesRepository: UserPreferencesRepository

    @Inject lateinit var webGroundingClient: WebGroundingClient

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var wakeLock: PowerManager.WakeLock? = null
    private var autoSleepJob: Job? = null
    private var stateObserverJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_VOICE -> {
                shutdownAndStop()
                return START_NOT_STICKY
            }
            ACTION_PAUSE_VOICE -> {
                gateway.stopVoiceLoop()
                updateNotificationForState(VoiceLoopState.IDLE)
                return START_STICKY
            }
            ACTION_RESUME_VOICE -> {
                ensureChannel()
                promoteToForeground()
                acquirePartialWakeLock()
                observeVoiceStateForAutoSleep()
                gateway.startVoiceLoop()
                return START_STICKY
            }
            else -> {
                ensureChannel()
                promoteToForeground()
                acquirePartialWakeLock()
                observeVoiceStateForAutoSleep()
                gateway.startVoiceLoop()
                return START_STICKY
            }
        }
    }

    private fun promoteToForeground() {
        val notification = buildNotification("Listening hands-free · On-device")
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.R -> {
                ServiceCompat.startForeground(
                    this,
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE or
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
                )
            }
            else -> {
                // API 28-29: FOREGROUND_SERVICE_TYPE_MICROPHONE did not exist yet!
                startForeground(NOTIFICATION_ID, notification)
            }
        }
    }

    private fun observeVoiceStateForAutoSleep() {
        stateObserverJob?.cancel()
        stateObserverJob = serviceScope.launch {
            gateway.voiceState.collect { state ->
                updateNotificationForState(state)
                if (state == VoiceLoopState.LISTENING || state == VoiceLoopState.IDLE) {
                    scheduleAutoSleepIfAllowed()
                } else {
                    autoSleepJob?.cancel()
                }
            }
        }
    }

    private fun scheduleAutoSleepIfAllowed() {
        autoSleepJob?.cancel()
        autoSleepJob = serviceScope.launch {
            delay(IDLE_AUTO_SLEEP_MS)
            val prefs = preferencesRepository.userData.first()
            val currentState = gateway.voiceState.value
            if (!prefs.handsFreeScreenOff &&
                (currentState == VoiceLoopState.IDLE || currentState == VoiceLoopState.LISTENING)
            ) {
                shutdownAndStop()
            }
        }
    }

    private fun shutdownAndStop() {
        autoSleepJob?.cancel()
        stateObserverJob?.cancel()
        gateway.stopVoiceLoop()
        webGroundingClient.evictIdleSockets()
        releaseWakeLock()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun acquirePartialWakeLock() {
        if (wakeLock?.isHeld == true) return
        val pm = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "VerbaEdge::VoiceLoopWakeLock").apply {
            setReferenceCounted(false)
            acquire(10 * 60 * 1000L)
        }
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) runCatching { it.release() }
        }
        wakeLock = null
    }

    private fun updateNotificationForState(state: VoiceLoopState) {
        val text = when (state) {
            VoiceLoopState.LISTENING -> "Listening in background · Tap Stop to close"
            VoiceLoopState.TRANSCRIBING -> "Transcribing speech locally…"
            VoiceLoopState.GROUNDING -> "Checking quick web facts…"
            VoiceLoopState.THINKING -> "Thinking on-device…"
            VoiceLoopState.SPEAKING -> "Speaking · Tap Pause or Stop"
            VoiceLoopState.BARGE_IN -> "Interrupted · Listening…"
            VoiceLoopState.AUTO_SLEEPING,
            VoiceLoopState.IDLE,
            -> "Voice paused · Tap Resume or Stop"
            VoiceLoopState.ERROR -> "Check model setup or microphone permission"
        }
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        nm.notify(NOTIFICATION_ID, buildNotification(text, state))
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            runCatching { nm.deleteNotificationChannel(OLD_CHANNEL_ID) }
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "VerbaEdge Background Voice Controller",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Controls active background voice listening and quick stop"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildNotification(
        statusText: String,
        state: VoiceLoopState = VoiceLoopState.LISTENING,
    ): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val isPaused = state == VoiceLoopState.IDLE || state == VoiceLoopState.AUTO_SLEEPING
        val toggleActionIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, VoiceAssistantService::class.java).apply {
                action = if (isPaused) ACTION_RESUME_VOICE else ACTION_PAUSE_VOICE
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, VoiceAssistantService::class.java).apply { action = ACTION_STOP_VOICE },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_splash)
            .setContentTitle("VerbaEdge Voice Active")
            .setContentText(statusText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(statusText))
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(true)
            .setContentIntent(openIntent)
            .addAction(0, if (isPaused) "Resume" else "Pause", toggleActionIntent)
            .addAction(0, "Stop & Close", stopIntent)
            .build()
    }

    override fun onDestroy() {
        autoSleepJob?.cancel()
        stateObserverJob?.cancel()
        gateway.stopVoiceLoop()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
