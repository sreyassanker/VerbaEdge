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
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import com.verbaedge.assistant.R
import com.verbaedge.assistant.core.data.voice.ModelProvisionProgress
import com.verbaedge.assistant.core.data.voice.VoiceAssistantGateway
import com.verbaedge.assistant.ui.MainActivity
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale
import javax.inject.Inject

/**
 * Dedicated DATA_SYNC Foreground Service displaying live model/voice download progress bars
 * and a quick Cancel action directly in the Android status bar and notification shade.
 */
@AndroidEntryPoint
class ModelDownloadService : Service() {
    companion object {
        const val ACTION_START_DOWNLOAD = "com.verbaedge.assistant.action.START_MODEL_DOWNLOAD"
        const val ACTION_CANCEL_DOWNLOAD = "com.verbaedge.assistant.action.CANCEL_MODEL_DOWNLOAD"
        private const val CHANNEL_ID = "verba_download_channel_v1"
        private const val NOTIFICATION_ID = 4202

        fun start(context: Context) {
            val intent = Intent(context, ModelDownloadService::class.java).apply {
                action = ACTION_START_DOWNLOAD
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                runCatching { context.startForegroundService(intent) }
            } else {
                runCatching { context.startService(intent) }
            }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, ModelDownloadService::class.java)) }
        }
    }

    @Inject lateinit var gateway: VoiceAssistantGateway

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observerJob: Job? = null
    private var lastUpdateMs: Long = 0L

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL_DOWNLOAD) {
            gateway.cancelModelDownload()
            shutdown()
            return START_NOT_STICKY
        }

        ensureChannel()
        val initial = buildProgressNotification(gateway.provisionProgress.value)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceCompat.startForeground(
                this,
                NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }
        observeProgress()
        return START_NOT_STICKY
    }

    private fun observeProgress() {
        observerJob?.cancel()
        observerJob = serviceScope.launch {
            var sawRunning = gateway.provisionProgress.value.isRunning
            gateway.provisionProgress.collect { progress ->
                val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                if (progress.isRunning) {
                    sawRunning = true
                    val now = System.currentTimeMillis()
                    if (now - lastUpdateMs >= 350L || progress.progressFraction >= 0.99f) {
                        lastUpdateMs = now
                        nm?.notify(NOTIFICATION_ID, buildProgressNotification(progress))
                    }
                } else if (sawRunning) {
                    if (!progress.isFailed && progress.progressFraction >= 0.99f) {
                        nm?.notify(
                            NOTIFICATION_ID + 1,
                            buildCompletedNotification(
                                title = progress.activeLabel.ifBlank { "Models ready" },
                                body = progress.statusMessage.ifBlank { "Offline models verified & ready." },
                            ),
                        )
                    }
                    shutdown()
                }
            }
        }
    }

    private fun shutdown() {
        observerJob?.cancel()
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun ensureChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID) == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    "VerbaEdge Model Downloads",
                    NotificationManager.IMPORTANCE_DEFAULT,
                ).apply {
                    description = "Shows live download progress bars in the status bar"
                    setShowBadge(false)
                    setSound(null, null)
                    enableVibration(false)
                    lockscreenVisibility = Notification.VISIBILITY_PUBLIC
                }
                nm.createNotificationChannel(channel)
            }
        }
    }

    private fun buildProgressNotification(progress: ModelProvisionProgress): Notification {
        val pct = (progress.progressFraction * 100f).toInt().coerceIn(0, 100)
        val openIntent = PendingIntent.getActivity(
            this,
            10,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val cancelIntent = PendingIntent.getService(
            this,
            11,
            Intent(this, ModelDownloadService::class.java).apply { action = ACTION_CANCEL_DOWNLOAD },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val detail = buildString {
            if (progress.totalBytes > 0L) {
                append(
                    String.format(
                        Locale.US,
                        "%.1f / %.1f MB · %d%%",
                        progress.downloadedBytes / (1024f * 1024f),
                        progress.totalBytes / (1024f * 1024f),
                        pct,
                    ),
                )
            } else {
                append("Preparing download…")
            }
            if (progress.speedBytesPerSec > 0L) {
                append(
                    String.format(
                        Locale.US,
                        " · %.1f MB/s",
                        progress.speedBytesPerSec / (1024f * 1024f),
                    ),
                )
            }
        }

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(progress.activeLabel.ifBlank { "Downloading VerbaEdge models…" })
            .setContentText(detail)
            .setProgress(100, pct, progress.totalBytes <= 0L)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(openIntent)
            .addAction(0, "Cancel", cancelIntent)
            .build()
    }

    private fun buildCompletedNotification(title: String, body: String): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            12,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_splash)
            .setContentTitle(title)
            .setContentText(body)
            .setAutoCancel(true)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(openIntent)
            .build()
    }

    override fun onDestroy() {
        observerJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }
}
