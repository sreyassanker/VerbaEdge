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

package com.verbaedge.assistant.web

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

data class ResolvedCoordinates(
    val cityLabel: String,
    val latitude: Double,
    val longitude: Double,
)

/**
 * Zero-GNSS location resolver: prefers saved Home City coordinates (0 GPS wakeups)
 * or 4-hour cached passive/network coarse location when explicitly enabled.
 */
@Singleton
class LocationResolver @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val locationManager: LocationManager? = context.getSystemService()

    @SuppressLint("MissingPermission")
    fun resolveCoordinates(prefs: VerbaUserPreferences): ResolvedCoordinates {
        if (prefs.useCoarseLocation && hasCoarsePermission()) {
            val lm = locationManager
            if (lm != null) {
                val now = System.currentTimeMillis()
                val fourHoursMs = 4L * 60L * 60L * 1000L
                val networkLoc = runCatching { lm.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()
                val passiveLoc = runCatching { lm.getLastKnownLocation(LocationManager.PASSIVE_PROVIDER) }.getOrNull()
                val best = listOfNotNull(networkLoc, passiveLoc)
                    .filter { now - it.time <= fourHoursMs }
                    .maxByOrNull { it.time }
                if (best != null) {
                    return ResolvedCoordinates(
                        cityLabel = prefs.homeCityName.ifBlank { "Current Area" },
                        latitude = best.latitude,
                        longitude = best.longitude,
                    )
                }
            }
        }
        return ResolvedCoordinates(
            cityLabel = prefs.homeCityName.ifBlank { "Madrid" },
            latitude = prefs.homeCityLat,
            longitude = prefs.homeCityLon,
        )
    }

    private fun hasCoarsePermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED
}
