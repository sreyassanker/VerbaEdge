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

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.verbaedge.assistant.MainActivityUiState
import com.verbaedge.assistant.MainActivityViewModel
import com.verbaedge.assistant.core.data.util.NetworkMonitor
import com.verbaedge.assistant.core.designsystem.theme.VerbaTheme
import com.verbaedge.assistant.core.model.ModelProfile
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    @Inject
    lateinit var networkMonitor: NetworkMonitor

    private val viewModel: MainActivityViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splashScreen = installSplashScreen()
        super.onCreate(savedInstanceState)

        var uiState: MainActivityUiState by mutableStateOf(MainActivityUiState.Loading)

        lifecycleScope.launch {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.uiState
                    .onEach { uiState = it }
                    .collect {}
            }
        }

        splashScreen.setKeepOnScreenCondition {
            uiState is MainActivityUiState.Loading
        }

        enableEdgeToEdge()

        setContent {
            val systemDark = isSystemInDarkTheme()
            val darkTheme = when (val s = uiState) {
                MainActivityUiState.Loading -> false
                is MainActivityUiState.Success -> s.shouldUseDarkTheme(systemDark)
            }
            val auroraBrand = (uiState as? MainActivityUiState.Success)?.isAuroraBrand ?: false
            val dynamicColor = (uiState as? MainActivityUiState.Success)?.useDynamicColor ?: false
            val activeProfile = (uiState as? MainActivityUiState.Success)?.preferences?.activeProfile
                ?: ModelProfile.PROFILE_A_QWEN35_0_8B
            val diagnostics by viewModel.diagnostics.collectAsStateWithLifecycle()
            val modelsStatus by viewModel.modelsStatus.collectAsStateWithLifecycle()
            val recentSessions by viewModel.recentSessions.collectAsStateWithLifecycle()

            LaunchedEffect(darkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = SystemBarStyle.auto(
                        Color.TRANSPARENT,
                        Color.TRANSPARENT,
                    ) { darkTheme },
                    navigationBarStyle = SystemBarStyle.auto(
                        Color.argb(0xFF, 0xFF, 0xFF, 0xFF),
                        Color.argb(0xFF, 0x00, 0x00, 0x00),
                    ) { darkTheme },
                )
            }

            val appState = rememberVerbaAppState(networkMonitor = networkMonitor)

            VerbaTheme(
                darkTheme = darkTheme,
                auroraBrand = auroraBrand,
                dynamicColor = dynamicColor,
            ) {
                VerbaEdgeRootApp(
                    appState = appState,
                    darkTheme = darkTheme,
                    activeProfile = activeProfile,
                    diagnostics = diagnostics,
                    modelsStatus = modelsStatus,
                    recentSessions = recentSessions,
                    onNewSession = viewModel::startNewSession,
                    onToggleTheme = { viewModel.toggleAppearanceTheme(darkTheme) },
                    onOpenSession = viewModel::openSession,
                )
            }
        }
    }
}
