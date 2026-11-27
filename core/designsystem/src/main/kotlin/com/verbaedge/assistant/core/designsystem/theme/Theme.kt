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

package com.verbaedge.assistant.core.designsystem.theme

import android.os.Build
import androidx.annotation.ChecksSdkIntAtLeast
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

@Immutable
data class GradientColors(
    val top: Color = Color.Unspecified,
    val bottom: Color = Color.Unspecified,
    val container: Color = Color.Unspecified,
)

@Immutable
data class BackgroundTheme(
    val color: Color = Color.Unspecified,
    val tonalElevation: Dp = Dp.Unspecified,
)

val LocalGradientColors = staticCompositionLocalOf { GradientColors() }
val LocalBackgroundTheme = staticCompositionLocalOf { BackgroundTheme() }

val DarkObsidianColorScheme = darkColorScheme(
    primary = PureWhite,
    onPrimary = PureBlack,
    primaryContainer = ObsidianSurfaceElevated,
    onPrimaryContainer = DarkInk,
    secondary = Color(0xFFE4E4E7),
    onSecondary = PureBlack,
    secondaryContainer = ObsidianSurfaceBright,
    onSecondaryContainer = DarkInk,
    tertiary = OrbSkyMid,
    onTertiary = PureBlack,
    tertiaryContainer = ObsidianSurfaceElevated,
    onTertiaryContainer = DarkInk,
    error = CoralError,
    onError = PureWhite,
    errorContainer = CoralContainerDark,
    onErrorContainer = Color(0xFFFECACA),
    background = ObsidianBg,
    onBackground = DarkInk,
    surface = ObsidianSurface,
    onSurface = DarkInk,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = DarkInkMuted,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceBright,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
)

val LightVerbaColorScheme = lightColorScheme(
    primary = LightInk,
    onPrimary = PureWhite,
    primaryContainer = LightSurfaceElevated,
    onPrimaryContainer = LightInk,
    secondary = Color(0xFF27272A),
    onSecondary = PureWhite,
    secondaryContainer = LightSurfaceHigh,
    onSecondaryContainer = LightInk,
    tertiary = OrbSkyDeep,
    onTertiary = PureWhite,
    tertiaryContainer = LightSurfaceElevated,
    onTertiaryContainer = LightInk,
    error = CoralError,
    onError = PureWhite,
    errorContainer = Color(0xFFFEE2E2),
    onErrorContainer = Color(0xFF7F1D1D),
    background = LightBg,
    onBackground = LightInk,
    surface = LightSurface,
    onSurface = LightInk,
    surfaceVariant = LightSurfaceElevated,
    onSurfaceVariant = LightInkMuted,
    surfaceContainerLow = LightSurface,
    surfaceContainer = LightSurfaceElevated,
    surfaceContainerHigh = LightSurfaceHigh,
    outline = LightOutline,
    outlineVariant = LightOutlineSubtle,
)

@Composable
fun VerbaTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    auroraBrand: Boolean = false,
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colorScheme = when {
        dynamicColor && supportsDynamicTheming() -> {
            val context = LocalContext.current
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> DarkObsidianColorScheme
        else -> LightVerbaColorScheme
    }

    val gradientColors = if (darkTheme) {
        GradientColors(
            top = PureBlack,
            bottom = PureBlack,
            container = PureBlack,
        )
    } else {
        GradientColors(
            top = PureWhite,
            bottom = PureWhite,
            container = PureWhite,
        )
    }

    val backgroundTheme = BackgroundTheme(
        color = colorScheme.background,
        tonalElevation = 0.dp,
    )

    CompositionLocalProvider(
        LocalGradientColors provides gradientColors,
        LocalBackgroundTheme provides backgroundTheme,
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = VerbaTypography,
            content = content,
        )
    }
}

@ChecksSdkIntAtLeast(api = Build.VERSION_CODES.S)
fun supportsDynamicTheming(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
