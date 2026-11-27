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
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request

@Serializable
private data class SearxngResponse(
    val results: List<SearxngResult> = emptyList(),
)

@Serializable
private data class SearxngResult(
    val title: String = "",
    val content: String = "",
    @SerialName("engine") val engine: String = "",
)

class SearxngProvider(
    private val json: Json,
) {
    fun search(
        client: OkHttpClient,
        baseUrl: String,
        allowLanHttp: Boolean,
        query: String,
        langCode: String,
        maxResults: Int,
        trackCall: (okhttp3.Call) -> Unit,
    ): List<WebCitation> {
        val validatedBase = WebSecurityValidator.normalizeAndValidateBaseUrl(baseUrl, allowLanHttp)
            ?: return emptyList()
        val parsed = validatedBase.toHttpUrlOrNull() ?: return emptyList()
        val url = parsed.newBuilder()
            .addPathSegment("search")
            .addQueryParameter("q", query)
            .addQueryParameter("format", "json")
            .addQueryParameter("language", langCode)
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "VerbaEdge/1.0 (https://verbaedge.local; contact@verbaedge.local)")
            .header("Accept", "application/json")
            .build()

        val call = client.newCall(request)
        trackCall(call)
        call.execute().use { response ->
            if (!response.isSuccessful) return emptyList()
            val bodyStr = WebSecurityValidator.readBoundedBody(response.body) ?: return emptyList()
            val parsedResp = runCatching { json.decodeFromString<SearxngResponse>(bodyStr) }.getOrNull()
                ?: return emptyList()
            return parsedResp.results
                .asSequence()
                .filter { it.title.isNotBlank() || it.content.isNotBlank() }
                .take(maxResults)
                .map { item ->
                    WebCitation(
                        title = WebSecurityValidator.stripHtmlAndUrls(item.title).take(80),
                        source = item.engine.ifBlank { "SearXNG" },
                        snippet = WebSecurityValidator.stripHtmlAndUrls(item.content).take(260),
                    )
                }
                .toList()
        }
    }
}
