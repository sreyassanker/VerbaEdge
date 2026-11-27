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

import android.os.SystemClock
import android.util.LruCache
import com.verbaedge.assistant.core.model.VerbaUserPreferences
import com.verbaedge.assistant.core.model.WebCitation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.ResponseBody
import java.net.InetAddress
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

data class GroundingResult(
    val citations: List<WebCitation>,
    val formattedFactsBlock: String,
    val latencyMs: Long,
    val cacheHit: Boolean,
)

object WebSecurityValidator {
    private const val MAX_BODY_BYTES = 262_144L // 256 KB strict cap
    private val htmlRegex = Regex("<[^>]+>")
    private val urlRegex = Regex("https?://\\S+")
    private val whitespaceRegex = Regex("\\s+")

    fun normalizeAndValidateBaseUrl(rawUrl: String, allowLanHttp: Boolean): String? {
        val trimmed = rawUrl.trim().trimEnd('/')
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        return when (parsed.scheme.lowercase()) {
            "https" -> trimmed
            "http" -> {
                if (allowLanHttp && isLocalOrRfc1918Host(parsed.host)) trimmed else null
            }
            else -> null
        }
    }

    fun isLocalOrRfc1918Host(host: String): Boolean {
        if (host.equals("localhost", ignoreCase = true) || host == "127.0.0.1" || host == "::1") {
            return true
        }
        val parts = host.split('.')
        if (parts.size == 4) {
            val a = parts[0].toIntOrNull() ?: return false
            val b = parts[1].toIntOrNull() ?: return false
            if (a == 10) return true
            if (a == 192 && b == 168) return true
            if (a == 172 && b in 16..31) return true
        }
        return runCatching {
            val addr = InetAddress.getByName(host)
            addr.isLoopbackAddress || addr.isSiteLocalAddress
        }.getOrDefault(false)
    }

    fun readBoundedBody(body: ResponseBody?): String? {
        if (body == null) return null
        val len = body.contentLength()
        if (len > MAX_BODY_BYTES) return null
        val source = body.source()
        source.request(MAX_BODY_BYTES + 1)
        val bytes = source.buffer.readByteArray(minOf(source.buffer.size, MAX_BODY_BYTES))
        return String(bytes, Charsets.UTF_8)
    }

    fun stripHtmlAndUrls(raw: String): String =
        raw.replace(htmlRegex, " ")
            .replace(urlRegex, "")
            .replace(whitespaceRegex, " ")
            .trim()
}

@Singleton
class WebGroundingClient @Inject constructor(
    private val locationResolver: LocationResolver,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val connectionPool = ConnectionPool(2, 30, TimeUnit.SECONDS)
    private val client = OkHttpClient.Builder()
        .retryOnConnectionFailure(true)
        .connectTimeout(3_000L, TimeUnit.MILLISECONDS)
        .readTimeout(3_500L, TimeUnit.MILLISECONDS)
        .callTimeout(5_000L, TimeUnit.MILLISECONDS)
        .connectionPool(connectionPool)
        .build()

    private val searxngProvider = SearxngProvider(json)
    private val microTools = KeylessMicroTools(json)
    private val activeCalls = CopyOnWriteArrayList<Call>()

    private data class CacheEntry(
        val citations: List<WebCitation>,
        val factsBlock: String,
        val expiresAtElapsedMs: Long,
    )

    private val lruCache = LruCache<String, CacheEntry>(32)

    suspend fun fetchGroundingIfNeeded(
        routed: RoutedIntent,
        prefs: VerbaUserPreferences,
        langCode: String,
        maxSnippets: Int,
    ): GroundingResult? = withContext(Dispatchers.IO) {
        if (routed.intent == GroundingIntent.OFFLINE_CHAT || routed.sanitizedQuery.isBlank()) {
            return@withContext null
        }

        val coords = if (routed.intent == GroundingIntent.WEATHER) {
            if (!routed.extractedLocation.isNullOrBlank()) {
                runCatching {
                    microTools.geocodeCity(client, routed.extractedLocation, langCode) { activeCalls.add(it) }
                }.getOrNull() ?: locationResolver.resolveCoordinates(prefs)
            } else {
                locationResolver.resolveCoordinates(prefs)
            }
        } else {
            null
        }

        val cacheKey = buildString {
            append(routed.intent.name).append('|')
            append(langCode.lowercase()).append('|')
            append(routed.sanitizedQuery.lowercase()).append('|')
            append(coords?.cityLabel?.lowercase().orEmpty())
        }

        val now = SystemClock.elapsedRealtime()
        lruCache.get(cacheKey)?.let { cached ->
            if (now <= cached.expiresAtElapsedMs) {
                return@withContext GroundingResult(
                    citations = cached.citations.map { it.copy(isCacheHit = true) },
                    formattedFactsBlock = cached.factsBlock,
                    latencyMs = 0L,
                    cacheHit = true,
                )
            } else {
                lruCache.remove(cacheKey)
            }
        }

        val startMs = SystemClock.elapsedRealtime()
        val citations = runCatching {
            when (routed.intent) {
                GroundingIntent.WEATHER -> {
                    val c = coords ?: locationResolver.resolveCoordinates(prefs)
                    microTools.fetchWeather(client, c) { activeCalls.add(it) }
                }
                GroundingIntent.WIKI_FACT -> {
                    val wiki = microTools.fetchWikipediaSummary(client, routed.sanitizedQuery, langCode) {
                        activeCalls.add(it)
                    }
                    if (wiki.isNotEmpty()) {
                        wiki
                    } else {
                        fallbackSearch(routed.sanitizedQuery, prefs, langCode, maxSnippets)
                    }
                }
                GroundingIntent.LIVE_WEB -> {
                    fallbackSearch(routed.sanitizedQuery, prefs, langCode, maxSnippets)
                }
                GroundingIntent.OFFLINE_CHAT -> emptyList()
            }
        }.getOrDefault(emptyList()).take(maxSnippets)

        activeCalls.clear()
        val elapsed = SystemClock.elapsedRealtime() - startMs
        if (citations.isEmpty()) return@withContext null

        val factsBlock = formatSnippetDiet(citations)
        lruCache.put(
            cacheKey,
            CacheEntry(
                citations = citations,
                factsBlock = factsBlock,
                expiresAtElapsedMs = SystemClock.elapsedRealtime() + 15L * 60L * 1000L,
            ),
        )

        GroundingResult(
            citations = citations,
            formattedFactsBlock = factsBlock,
            latencyMs = elapsed,
            cacheHit = false,
        )
    }

    suspend fun geocodeHomeCity(cityName: String, langCode: String): ResolvedCoordinates? =
        withContext(Dispatchers.IO) {
            runCatching {
                microTools.geocodeCity(client, cityName, langCode) { activeCalls.add(it) }
            }.getOrNull()
        }

    private fun fallbackSearch(
        query: String,
        prefs: VerbaUserPreferences,
        langCode: String,
        maxSnippets: Int,
    ): List<WebCitation> {
        if (prefs.searxngBaseUrl.isNotBlank()) {
            val searx = runCatching {
                searxngProvider.search(
                    client = client,
                    baseUrl = prefs.searxngBaseUrl,
                    allowLanHttp = prefs.allowLanHttp,
                    query = query,
                    langCode = langCode,
                    maxResults = maxSnippets,
                ) { activeCalls.add(it) }
            }.getOrDefault(emptyList())
            if (searx.isNotEmpty()) return searx
        }
        val wiki = runCatching {
            microTools.fetchWikipediaSummary(client, query, langCode) { activeCalls.add(it) }
        }.getOrDefault(emptyList())
        if (wiki.isNotEmpty()) return wiki
        return runCatching {
            microTools.fetchHnAlgolia(client, query, maxSnippets) { activeCalls.add(it) }
        }.getOrDefault(emptyList())
    }

    private fun formatSnippetDiet(citations: List<WebCitation>): String {
        val sb = StringBuilder(950)
        for ((index, c) in citations.withIndex()) {
            val line = "${index + 1}. [${c.source}] ${c.title}: ${c.snippet}\n"
            if (sb.length + line.length > 950) break
            sb.append(line)
        }
        return sb.toString().trim()
    }

    fun cancelActiveCalls() {
        for (call in activeCalls) {
            runCatching { call.cancel() }
        }
        activeCalls.clear()
    }

    fun evictIdleSockets() {
        cancelActiveCalls()
        connectionPool.evictAll()
    }
}
