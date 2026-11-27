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

package com.verbaedge.assistant.core.data.repository

import com.verbaedge.assistant.core.datastore.VerbaPreferencesDataSource
import com.verbaedge.assistant.core.model.DarkThemeConfig
import com.verbaedge.assistant.core.model.ModelProfile
import com.verbaedge.assistant.core.model.ThemeBrand
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject

interface UserPreferencesRepository {
    val userData: Flow<VerbaUserPreferences>
    suspend fun setActiveProfile(profile: ModelProfile)
    suspend fun setEnabledLanguages(languages: Set<String>)
    suspend fun setSessionLanguage(languageCode: String)
    suspend fun setLiveWebGroundingEnabled(enabled: Boolean)
    suspend fun setSearxngEndpoint(url: String, allowLanHttp: Boolean)
    suspend fun setHomeCity(name: String, lat: Double, lon: Double)
    suspend fun setUseCoarseLocation(enabled: Boolean)
    suspend fun setUseWhisperBaseSwap(enabled: Boolean)
    suspend fun setHandsFreeScreenOff(enabled: Boolean)
    suspend fun setThemeBrand(brand: ThemeBrand)
    suspend fun setDarkThemeConfig(config: DarkThemeConfig)
    suspend fun setDynamicColorPreference(useDynamicColor: Boolean)
    suspend fun setOnboardingCompleted(completed: Boolean)
}

class OfflineFirstUserPreferencesRepository @Inject constructor(
    private val dataSource: VerbaPreferencesDataSource,
) : UserPreferencesRepository {
    override val userData: Flow<VerbaUserPreferences> = dataSource.userData

    override suspend fun setActiveProfile(profile: ModelProfile) = dataSource.setActiveProfile(profile)
    override suspend fun setEnabledLanguages(languages: Set<String>) = dataSource.setEnabledLanguages(languages)
    override suspend fun setSessionLanguage(languageCode: String) = dataSource.setSessionLanguage(languageCode)
    override suspend fun setLiveWebGroundingEnabled(enabled: Boolean) = dataSource.setLiveWebGroundingEnabled(enabled)
    override suspend fun setSearxngEndpoint(url: String, allowLanHttp: Boolean) = dataSource.setSearxngEndpoint(url, allowLanHttp)
    override suspend fun setHomeCity(name: String, lat: Double, lon: Double) = dataSource.setHomeCity(name, lat, lon)
    override suspend fun setUseCoarseLocation(enabled: Boolean) = dataSource.setUseCoarseLocation(enabled)
    override suspend fun setUseWhisperBaseSwap(enabled: Boolean) = dataSource.setUseWhisperBaseSwap(enabled)
    override suspend fun setHandsFreeScreenOff(enabled: Boolean) = dataSource.setHandsFreeScreenOff(enabled)
    override suspend fun setThemeBrand(brand: ThemeBrand) = dataSource.setThemeBrand(brand)
    override suspend fun setDarkThemeConfig(config: DarkThemeConfig) = dataSource.setDarkThemeConfig(config)
    override suspend fun setDynamicColorPreference(useDynamicColor: Boolean) = dataSource.setDynamicColorPreference(useDynamicColor)
    override suspend fun setOnboardingCompleted(completed: Boolean) = dataSource.setOnboardingCompleted(completed)
}
