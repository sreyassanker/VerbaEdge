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

package com.verbaedge.assistant.navigation

import androidx.annotation.StringRes
import androidx.compose.ui.graphics.vector.ImageVector
import com.verbaedge.assistant.R
import com.verbaedge.assistant.core.designsystem.icon.VerbaIcons
import com.verbaedge.assistant.feature.history.api.navigation.HistoryNavKey
import com.verbaedge.assistant.feature.models.api.navigation.ModelsNavKey
import com.verbaedge.assistant.feature.voice.api.navigation.VoiceNavKey

data class TopLevelNavItem(
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    @StringRes val iconTextId: Int,
    @StringRes val titleTextId: Int,
)

val VOICE_NAV = TopLevelNavItem(
    selectedIcon = VerbaIcons.Voice,
    unselectedIcon = VerbaIcons.VoiceBorder,
    iconTextId = R.string.voice_nav_label,
    titleTextId = R.string.app_name,
)

val MODELS_NAV = TopLevelNavItem(
    selectedIcon = VerbaIcons.Models,
    unselectedIcon = VerbaIcons.ModelsBorder,
    iconTextId = R.string.models_nav_label,
    titleTextId = R.string.models_nav_label,
)

val HISTORY_NAV = TopLevelNavItem(
    selectedIcon = VerbaIcons.History,
    unselectedIcon = VerbaIcons.HistoryBorder,
    iconTextId = R.string.history_nav_label,
    titleTextId = R.string.history_nav_label,
)

val TOP_LEVEL_NAV_ITEMS = mapOf(
    VoiceNavKey() to VOICE_NAV,
    ModelsNavKey to MODELS_NAV,
    HistoryNavKey to HISTORY_NAV,
)
