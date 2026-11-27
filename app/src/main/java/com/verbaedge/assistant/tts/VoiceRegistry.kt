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

package com.verbaedge.assistant.tts

import com.verbaedge.assistant.core.model.SupportedLanguages
import com.verbaedge.assistant.core.model.VoicePackSpec
import java.io.File

object VoiceRegistry {
    val defaultSpecs: List<VoicePackSpec> = listOf(
        VoicePackSpec("en_US", "en", "Amy · 20s Female", "model.onnx", 22_050, 60),
        VoicePackSpec("es_ES", "es", "Sharvard · Female Spanish", "model.onnx", 22_050, 64),
        VoicePackSpec("fr_FR", "fr", "fr_FR-siwis-low", "model.onnx", 16_000, 52),
        VoicePackSpec("de_DE", "de", "de_DE-thorsten-low", "model.onnx", 16_000, 54),
        VoicePackSpec("pt_BR", "pt", "pt_BR-faber-medium", "model.onnx", 22_050, 62),
        VoicePackSpec("it_IT", "it", "it_IT-paola-medium", "model.onnx", 22_050, 62),
        VoicePackSpec("hi_IN", "hi", "hi_IN-rohan-medium", "model.onnx", 22_050, 63),
        VoicePackSpec("ja_JP", "ja", "ja_JP-kokoro-piper", "model.onnx", 22_050, 65),
        VoicePackSpec("zh_CN", "zh", "zh_CN-huayan-medium", "model.onnx", 22_050, 64),
    )

    fun localeForLanguage(langCode: String): String =
        SupportedLanguages.byCode(langCode).piperLocale

    fun scanInstalled(ttsRootDir: File): List<VoicePackSpec> {
        return defaultSpecs.map { spec ->
            val dir = File(ttsRootDir, spec.locale)
            val modelExists = File(dir, spec.modelFileName).exists()
            val tokensExist = File(dir, "tokens.txt").exists()
            val jsonFile = File(dir, "model.onnx.json")
            val isStaleEnVoice = spec.locale == "en_US" &&
                jsonFile.exists() &&
                runCatching { jsonFile.readText(Charsets.UTF_8).contains("\"lessac\"") }.getOrDefault(false)
            spec.copy(isInstalled = modelExists && tokensExist && !isStaleEnVoice)
        }
    }
}
