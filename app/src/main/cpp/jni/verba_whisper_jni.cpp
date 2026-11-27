#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <string>
#include <vector>

#include "whisper.h"

#define LOG_TAG "VerbaWhisperJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

struct VerbaWhisperSession {
    whisper_context* ctx = nullptr;
    std::atomic<bool> abort_flag{false};
};

bool verba_whisper_abort_cb(void* user_data) {
    auto* flag = static_cast<std::atomic<bool>*>(user_data);
    return flag != nullptr && flag->load(std::memory_order_relaxed);
}

jbyteArray string_to_jbyte_array(JNIEnv* env, const std::string& text) {
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(text.size()));
    if (arr == nullptr) return nullptr;
    if (!text.empty()) {
        env->SetByteArrayRegion(
            arr,
            0,
            static_cast<jsize>(text.size()),
            reinterpret_cast<const jbyte*>(text.data()));
    }
    return arr;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_verbaedge_assistant_nativebridge_WhisperEngine_nativeCreate(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jModelPath) {
    if (jModelPath == nullptr) return 0L;
    const char* model_path = env->GetStringUTFChars(jModelPath, nullptr);
    if (model_path == nullptr) return 0L;

    whisper_context_params cparams = whisper_context_default_params();
    cparams.use_gpu = false;
    cparams.flash_attn = true;

    whisper_context* ctx = whisper_init_from_file_with_params(model_path, cparams);
    env->ReleaseStringUTFChars(jModelPath, model_path);

    if (ctx == nullptr) {
        LOGE("Failed to load Whisper ggml model");
        return 0L;
    }

    auto* session = new VerbaWhisperSession();
    session->ctx = ctx;
    LOGI("Loaded Whisper model: multilingual=%d", whisper_is_multilingual(ctx));
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jboolean JNICALL
Java_com_verbaedge_assistant_nativebridge_WhisperEngine_nativeIsMultilingual(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaWhisperSession*>(handle);
    if (session == nullptr || session->ctx == nullptr) return JNI_FALSE;
    return whisper_is_multilingual(session->ctx) ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jbyteArray JNICALL
Java_com_verbaedge_assistant_nativebridge_WhisperEngine_nativeTranscribePoolFiltered(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jfloatArray jPcmFloat,
    jint nSamples,
    jint nThreads,
    jobjectArray jAllowedLangs,
    jstring jSessionLangHint,
    jboolean allowShortContinuityHint) {
    auto* session = reinterpret_cast<VerbaWhisperSession*>(handle);
    if (session == nullptr || session->ctx == nullptr || jPcmFloat == nullptr || nSamples <= 0) {
        return string_to_jbyte_array(env, "en\t0.0\t0.0\t");
    }

    session->abort_flag.store(false, std::memory_order_relaxed);
    const int threads = std::max(1, static_cast<int>(nThreads));

    jfloat* pcm = env->GetFloatArrayElements(jPcmFloat, nullptr);
    if (pcm == nullptr) {
        return string_to_jbyte_array(env, "en\t0.0\t0.0\t");
    }

    // Collect enabled language pool IDs.
    std::vector<int> pool_ids;
    if (jAllowedLangs != nullptr) {
        const jsize len = env->GetArrayLength(jAllowedLangs);
        for (jsize i = 0; i < len; ++i) {
            auto jCode = static_cast<jstring>(env->GetObjectArrayElement(jAllowedLangs, i));
            if (jCode != nullptr) {
                const char* code = env->GetStringUTFChars(jCode, nullptr);
                if (code != nullptr) {
                    const int id = whisper_lang_id(code);
                    if (id >= 0) pool_ids.push_back(id);
                    env->ReleaseStringUTFChars(jCode, code);
                }
                env->DeleteLocalRef(jCode);
            }
        }
    }

    int hint_id = -1;
    if (jSessionLangHint != nullptr) {
        const char* hint = env->GetStringUTFChars(jSessionLangHint, nullptr);
        if (hint != nullptr) {
            hint_id = whisper_lang_id(hint);
            env->ReleaseStringUTFChars(jSessionLangHint, hint);
        }
    }
    if (pool_ids.empty()) {
        const int en_id = whisper_lang_id("en");
        if (en_id >= 0) pool_ids.push_back(en_id);
    }

    int best_id = pool_ids.front();
    float best_prob = 1.0f;
    float second_prob = 0.0f;

    if (whisper_is_multilingual(session->ctx) && pool_ids.size() > 1) {
        if (whisper_pcm_to_mel(session->ctx, pcm, static_cast<int>(nSamples), threads) == 0) {
            const int max_id = whisper_lang_max_id();
            std::vector<float> probs(static_cast<size_t>(max_id) + 1, 0.0f);
            if (whisper_lang_auto_detect(session->ctx, 0, threads, probs.data()) >= 0) {
                best_prob = -1.0f;
                second_prob = -1.0f;
                for (int id : pool_ids) {
                    if (id >= 0 && id <= max_id) {
                        const float p = probs[id];
                        if (p > best_prob) {
                            second_prob = best_prob;
                            best_prob = p;
                            best_id = id;
                        } else if (p > second_prob) {
                            second_prob = p;
                        }
                    }
                }
            }
        }
        if (best_prob < 0.0f) best_prob = 0.0f;
        if (second_prob < 0.0f) second_prob = 0.0f;

        // Short-utterance / continuity hint:
        // Only override detected language with session hint if LID confidence is genuinely ambiguous (< 0.40)
        // or narrow margin with low probability. If the user clearly spoke a short word like "Hola"
        // (best_prob >= 0.40), preserve the detected language!
        const bool is_ambiguous = (best_prob < 0.40f) || ((best_prob - second_prob) < 0.12f && best_prob < 0.60f);
        if (allowShortContinuityHint == JNI_TRUE && is_ambiguous && hint_id >= 0) {
            if (std::find(pool_ids.begin(), pool_ids.end(), hint_id) != pool_ids.end()) {
                best_id = hint_id;
            }
        }
    }

    const char* selected_lang = whisper_lang_str(best_id);
    if (selected_lang == nullptr) selected_lang = "en";

    whisper_full_params wparams = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wparams.n_threads = threads;
    wparams.language = selected_lang;
    wparams.detect_language = false;  // false = full transcription (true = LID-only early exit!)
    wparams.translate = false;        // preserve native spoken language
    wparams.no_context = true;        // avoid cross-turn hallucination
    wparams.suppress_blank = true;
    wparams.suppress_nst = true;
    wparams.no_timestamps = true;
    wparams.print_progress = false;
    wparams.print_realtime = false;
    wparams.print_special = false;
    wparams.print_timestamps = false;
    wparams.temperature = 0.0f;
    wparams.temperature_inc = 0.2f;
    wparams.entropy_thold = 2.4f;
    wparams.logprob_thold = -1.0f;
    wparams.no_speech_thold = 0.6f;
    static constexpr const char* kDefaultInitialPrompt =
        "Hello, hi, how are you, what does that mean, please, thank you. Hola, gracias, buenos días, buenas tardes, ¿cómo estás?, por favor, español, inglés.";
    wparams.initial_prompt = kDefaultInitialPrompt;
    wparams.abort_callback = verba_whisper_abort_cb;
    wparams.abort_callback_user_data = &session->abort_flag;

    std::string transcript;
    if (!session->abort_flag.load(std::memory_order_relaxed)) {
        const int rc = whisper_full(session->ctx, wparams, pcm, static_cast<int>(nSamples));
        if (rc == 0) {
            const int n_segments = whisper_full_n_segments(session->ctx);
            for (int i = 0; i < n_segments; ++i) {
                const char* seg = whisper_full_get_segment_text(session->ctx, i);
                if (seg != nullptr) {
                    transcript += seg;
                }
            }
        } else {
            LOGE("whisper_full returned rc=%d", rc);
        }
    }

    env->ReleaseFloatArrayElements(jPcmFloat, pcm, JNI_ABORT);

    const int final_lang_id = whisper_full_lang_id(session->ctx);
    const char* final_lang = (final_lang_id >= 0 && whisper_lang_str(final_lang_id) != nullptr)
        ? whisper_lang_str(final_lang_id)
        : selected_lang;

    char header[96];
    std::snprintf(header, sizeof(header), "%s\t%.3f\t%.3f\t", final_lang, best_prob, second_prob);
    std::string payload = std::string(header) + transcript;
    return string_to_jbyte_array(env, payload);
}

JNIEXPORT void JNICALL
Java_com_verbaedge_assistant_nativebridge_WhisperEngine_nativeRequestAbort(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaWhisperSession*>(handle);
    if (session != nullptr) {
        session->abort_flag.store(true, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_verbaedge_assistant_nativebridge_WhisperEngine_nativeRelease(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaWhisperSession*>(handle);
    if (session == nullptr) return;
    if (session->ctx != nullptr) {
        whisper_free(session->ctx);
    }
    delete session;
}

}  // extern "C"
