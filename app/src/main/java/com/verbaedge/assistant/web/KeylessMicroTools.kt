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

import com.verbaedge.assistant.core.model.WebCitation
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.URLEncoder

@Serializable
private data class OpenMeteoGeoResponse(
    val results: List<OpenMeteoGeoItem> = emptyList(),
)

@Serializable
private data class OpenMeteoGeoItem(
    val name: String = "",
    val country: String = "",
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
)

@Serializable
private data class OpenMeteoForecastResponse(
    val current: OpenMeteoCurrent? = null,
)

@Serializable
private data class OpenMeteoCurrent(
    @SerialName("temperature_2m") val temperature2m: Double = 0.0,
    @SerialName("relative_humidity_2m") val relativeHumidity2m: Int = 0,
    @SerialName("wind_speed_10m") val windSpeed10m: Double = 0.0,
    @SerialName("weather_code") val weatherCode: Int = 0,
)

@Serializable
private data class WikiSummaryResponse(
    val title: String = "",
    val extract: String = "",
)

@Serializable
private data class HnSearchResponse(
    val hits: List<HnHit> = emptyList(),
)

@Serializable
private data class HnHit(
    val title: String? = null,
    val author: String? = null,
    val points: Int? = null,
)

class KeylessMicroTools(
    private val json: Json,
) {
    companion object {
        private const val USER_AGENT = "VerbaEdge/1.0 (https://verbaedge.local; contact@verbaedge.local)"
    }

    fun geocodeCity(
        client: OkHttpClient,
        cityName: String,
        langCode: String,
        trackCall: (Call) -> Unit,
    ): ResolvedCoordinates? {
        val url = "https://geocoding-api.open-meteo.com/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("name", cityName)
            .addQueryParameter("count", "1")
            .addQueryParameter("language", langCode)
            .addQueryParameter("format", "json")
            .build()
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val call = client.newCall(req)
        trackCall(call)
        call.execute().use { resp ->
            if (!resp.isSuccessful) return null
            val body = WebSecurityValidator.readBoundedBody(resp.body) ?: return null
            val parsed = runCatching { json.decodeFromString<OpenMeteoGeoResponse>(body) }.getOrNull()
            val top = parsed?.results?.firstOrNull() ?: return null
            val label = listOf(top.name, top.country).filter { it.isNotBlank() }.joinToString(", ")
            return ResolvedCoordinates(label.ifBlank { cityName }, top.latitude, top.longitude)
        }
    }

    fun fetchWeather(
        client: OkHttpClient,
        coords: ResolvedCoordinates,
        trackCall: (Call) -> Unit,
    ): List<WebCitation> {
        val url = "https://api.open-meteo.com/v1/forecast".toHttpUrl().newBuilder()
            .addQueryParameter("latitude", coords.latitude.toString())
            .addQueryParameter("longitude", coords.longitude.toString())
            .addQueryParameter("current", "temperature_2m,relative_humidity_2m,wind_speed_10m,weather_code")
            .addQueryParameter("timezone", "auto")
            .build()
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val call = client.newCall(req)
        trackCall(call)
        call.execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = WebSecurityValidator.readBoundedBody(resp.body) ?: return emptyList()
            val current = runCatching { json.decodeFromString<OpenMeteoForecastResponse>(body) }
                .getOrNull()?.current ?: return emptyList()
            val summary = "In ${coords.cityLabel}: ${current.temperature2m} °C, " +
                "${weatherCodeDescription(current.weatherCode)}, " +
                "humidity ${current.relativeHumidity2m}%, wind ${current.windSpeed10m} km/h."
            return listOf(
                WebCitation(
                    title = "Weather: ${coords.cityLabel}",
                    source = "Open-Meteo",
                    snippet = summary,
                ),
            )
        }
    }

    fun fetchWikipediaSummary(
        client: OkHttpClient,
        topic: String,
        langCode: String,
        trackCall: (Call) -> Unit,
    ): List<WebCitation> {
        val safeLang = langCode.lowercase().takeIf { it in setOf("en", "es", "fr", "de", "pt", "it", "hi", "ja", "zh") } ?: "en"
        val encodedTitle = URLEncoder.encode(topic.replace(' ', '_'), "UTF-8")
        val url = "https://$safeLang.wikipedia.org/api/rest_v1/page/summary/$encodedTitle"
        val req = Request.Builder()
            .url(url)
            .header("User-Agent", USER_AGENT)
            .header("Accept", "application/json")
            .build()
        val call = client.newCall(req)
        trackCall(call)
        call.execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = WebSecurityValidator.readBoundedBody(resp.body) ?: return emptyList()
            val summary = runCatching { json.decodeFromString<WikiSummaryResponse>(body) }.getOrNull()
                ?: return emptyList()
            val cleanExtract = WebSecurityValidator.stripHtmlAndUrls(summary.extract).take(220)
            if (cleanExtract.isBlank()) return emptyList()
            return listOf(
                WebCitation(
                    title = summary.title.ifBlank { topic },
                    source = "Wikipedia ($safeLang)",
                    snippet = cleanExtract,
                ),
            )
        }
    }

    fun fetchHnAlgolia(
        client: OkHttpClient,
        query: String,
        maxResults: Int,
        trackCall: (Call) -> Unit,
    ): List<WebCitation> {
        val url = "https://hn.algolia.com/api/v1/search".toHttpUrl().newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("tags", "story")
            .addQueryParameter("hitsPerPage", maxResults.toString())
            .build()
        val req = Request.Builder().url(url).header("User-Agent", USER_AGENT).build()
        val call = client.newCall(req)
        trackCall(call)
        call.execute().use { resp ->
            if (!resp.isSuccessful) return emptyList()
            val body = WebSecurityValidator.readBoundedBody(resp.body) ?: return emptyList()
            val parsed = runCatching { json.decodeFromString<HnSearchResponse>(body) }.getOrNull()
                ?: return emptyList()
            return parsed.hits
                .asSequence()
                .filter { !it.title.isNullOrBlank() }
                .take(maxResults)
                .map { hit ->
                    WebCitation(
                        title = hit.title.orEmpty().take(100),
                        source = "HN Algolia",
                        snippet = "${hit.title.orEmpty()} (${hit.points ?: 0} points)",
                    )
                }
                .toList()
        }
    }

    private fun weatherCodeDescription(code: Int): String = when (code) {
        0 -> "clear sky"
        1, 2, 3 -> "partly cloudy"
        45, 48 -> "fog"
        51, 53, 55 -> "drizzle"
        61, 63, 65 -> "rain"
        71, 73, 75 -> "snow"
        80, 81, 82 -> "rain showers"
        95, 96, 99 -> "thunderstorm"
        else -> "variable conditions"
    }
}
