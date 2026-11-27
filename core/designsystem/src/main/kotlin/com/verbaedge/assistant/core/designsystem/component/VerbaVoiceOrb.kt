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

package com.verbaedge.assistant.core.designsystem.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.verbaedge.assistant.core.designsystem.theme.OrbCloudMist
import com.verbaedge.assistant.core.designsystem.theme.OrbSkyDeep
import com.verbaedge.assistant.core.designsystem.theme.OrbSkyMid
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class OrbVisualMode {
    IDLE,
    LISTENING,
    PROCESSING,
    SPEAKING,
    BARGE_IN,
    ERROR,
}

/**
 * Minimalist atmospheric cloud-sphere orb modeled for ultra-low GPU/CPU thermal overhead.
 * Reads [phase] and [amplitudeProvider] strictly inside the Canvas draw pass so parent
 * composables never recompose at 30 Hz during voice capture or idle drift.
 */
@Composable
fun VerbaVoiceOrb(
    mode: OrbVisualMode,
    amplitudeProvider: () -> Float,
    targetFps: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 128.dp,
) {
    var phase by remember { mutableFloatStateOf(0.8f) }

    LaunchedEffect(mode, targetFps) {
        if (targetFps <= 0 || mode == OrbVisualMode.IDLE || mode == OrbVisualMode.ERROR) {
            return@LaunchedEffect
        }
        val minStepMs = (1000L / targetFps.coerceIn(10, 30)).coerceAtLeast(32L)
        val angularSpeedRadPerSec = when (mode) {
            OrbVisualMode.PROCESSING -> 2.8f
            OrbVisualMode.SPEAKING -> 2.3f
            OrbVisualMode.LISTENING -> 1.5f
            else -> 1.0f
        }
        var lastFrameMs = withFrameMillis { it }
        while (true) {
            withFrameMillis { nowMs ->
                val dtMs = nowMs - lastFrameMs
                if (dtMs >= minStepMs) {
                    lastFrameMs = nowMs
                    phase = (phase + angularSpeedRadPerSec * (dtMs / 1000f)) % (2f * PI.toFloat())
                }
            }
        }
    }

    val label = when (mode) {
        OrbVisualMode.IDLE -> "Start voice assistant"
        OrbVisualMode.LISTENING -> "Listening, tap to stop"
        OrbVisualMode.PROCESSING -> "Thinking on device"
        OrbVisualMode.SPEAKING -> "Speaking, tap to interrupt"
        OrbVisualMode.BARGE_IN -> "Interrupted"
        OrbVisualMode.ERROR -> "Retry voice assistant"
    }

    val skyTop = when (mode) {
        OrbVisualMode.ERROR -> Color(0xFF9CA3AF)
        OrbVisualMode.BARGE_IN -> Color(0xFF64748B)
        else -> OrbSkyDeep
    }
    val skyMid = when (mode) {
        OrbVisualMode.ERROR -> Color(0xFFD1D5DB)
        else -> OrbSkyMid
    }

    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .semantics { contentDescription = label }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(modifier = Modifier.size(size)) {
            val safeAmp = amplitudeProvider().coerceIn(0f, 1f)
            val r = this.size.minDimension / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            val driftX = if (targetFps > 0 && mode != OrbVisualMode.IDLE) cos(phase) * r * 0.18f else r * 0.10f
            val driftY = if (targetFps > 0 && mode != OrbVisualMode.IDLE) sin(phase) * r * 0.12f else 0f
            val pulseScale = if (targetFps > 0 && mode != OrbVisualMode.IDLE) {
                1f + (safeAmp * 0.04f)
            } else {
                1f
            }

            // Base sky gradient sphere
            drawCircle(
                brush = Brush.linearGradient(
                    colors = listOf(
                        skyTop,
                        skyMid,
                        OrbCloudMist,
                    ),
                    start = Offset(center.x - r * 0.35f, 0f),
                    end = Offset(center.x + r * 0.35f, this.size.height),
                ),
                radius = r * pulseScale,
                center = center,
            )

            // Soft drifting cloud puff 1 (lower-right mist)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.92f),
                        Color.White.copy(alpha = 0.45f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x + r * 0.28f + driftX, center.y + r * 0.42f + driftY),
                    radius = r * (0.95f + safeAmp * 0.12f),
                ),
                radius = r,
                center = center,
            )

            // Soft drifting cloud puff 2 (lower-left horizon)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        OrbCloudMist.copy(alpha = 0.85f),
                        OrbCloudMist.copy(alpha = 0.25f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x - r * 0.34f - driftX * 0.7f, center.y + r * 0.34f),
                    radius = r * 0.82f,
                ),
                radius = r,
                center = center,
            )

            // Subtle upper-left specular highlight for crisp depth
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.22f),
                        Color.Transparent,
                    ),
                    center = Offset(center.x - r * 0.32f, center.y - r * 0.40f),
                    radius = r * 0.65f,
                ),
                radius = r,
                center = center,
            )
        }
    }
}
