#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstring>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"
#include "verba_mem_utils.h"

#define LOG_TAG "VerbaLlamaJNI"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

std::once_flag g_llama_backend_once;

struct VerbaLlamaSession {
    llama_model* model = nullptr;
    llama_context* ctx = nullptr;
    const llama_vocab* vocab = nullptr;
    llama_batch_ext* batch = nullptr;
    std::atomic<bool> abort_flag{false};
    int32_t n_past = 0;
    int32_t n_ctx = 2048;
};

bool verba_llama_abort_cb(void* user_data) {
    auto* flag = static_cast<std::atomic<bool>*>(user_data);
    return flag != nullptr && flag->load(std::memory_order_relaxed);
}

// Compute the byte length of the longest valid complete UTF-8 prefix so we never
// split multi-byte characters (á, ñ, ¿, Devanagari, CJK) across JNI boundaries.
size_t utf8_complete_prefix_len(const std::string& s) {
    const size_t n = s.size();
    if (n == 0) return 0;

    // Inspect at most the last 4 bytes for an incomplete trailing sequence.
    size_t scan_start = (n > 4) ? (n - 4) : 0;
    size_t i = scan_start;
    // Align to the start of a UTF-8 character if scan_start landed in a continuation byte.
    while (i > 0 && (static_cast<unsigned char>(s[i]) & 0xC0) == 0x80) {
        --i;
    }

    size_t valid_end = i;
    while (i < n) {
        const unsigned char c = static_cast<unsigned char>(s[i]);
        size_t char_len = 0;
        if (c <= 0x7F) {
            char_len = 1;
        } else if ((c & 0xE0) == 0xC0) {
            char_len = 2;
        } else if ((c & 0xF0) == 0xE0) {
            char_len = 3;
        } else if ((c & 0xF8) == 0xF0) {
            char_len = 4;
        } else {
            // Invalid leading byte; skip past it safely.
            ++i;
            valid_end = i;
            continue;
        }

        if (i + char_len > n) {
            // Incomplete multi-byte sequence at the tail; hold until next token.
            break;
        }
        i += char_len;
        valid_end = i;
    }
    return valid_end;
}

void emit_utf8_bytes(JNIEnv* env, jobject callback, jmethodID on_bytes_method, const char* data, size_t len) {
    if (len == 0 || callback == nullptr || on_bytes_method == nullptr) return;
    jbyteArray arr = env->NewByteArray(static_cast<jsize>(len));
    if (arr == nullptr) return;
    env->SetByteArrayRegion(arr, 0, static_cast<jsize>(len), reinterpret_cast<const jbyte*>(data));
    env->CallVoidMethod(callback, on_bytes_method, arr);
    env->DeleteLocalRef(arr);
}

std::string jbyte_array_to_string(JNIEnv* env, jbyteArray bytes) {
    if (bytes == nullptr) return {};
    const jsize len = env->GetArrayLength(bytes);
    if (len <= 0) return {};
    std::string out(static_cast<size_t>(len), '\0');
    env->GetByteArrayRegion(bytes, 0, len, reinterpret_cast<jbyte*>(out.data()));
    return out;
}

std::vector<llama_token> tokenize_string(
    const llama_vocab* vocab,
    const std::string& text,
    bool add_special,
    bool parse_special) {
    if (vocab == nullptr || text.empty()) return {};
    const int32_t estimated = static_cast<int32_t>(text.size()) + 16;
    std::vector<llama_token> tokens(estimated);
    int32_t n = llama_tokenize(
        vocab,
        text.c_str(),
        static_cast<int32_t>(text.size()),
        tokens.data(),
        static_cast<int32_t>(tokens.size()),
        add_special,
        parse_special);
    if (n < 0) {
        tokens.resize(static_cast<size_t>(-n));
        n = llama_tokenize(
            vocab,
            text.c_str(),
            static_cast<int32_t>(text.size()),
            tokens.data(),
            static_cast<int32_t>(tokens.size()),
            add_special,
            parse_special);
    }
    if (n < 0) return {};
    tokens.resize(static_cast<size_t>(n));
    return tokens;
}

bool decode_token_chunk(
    VerbaLlamaSession* session,
    const llama_token* tokens,
    int32_t n_tokens,
    bool need_last_logits) {
    if (n_tokens <= 0) return true;
    const int32_t ubatch_cap = 256;
    int32_t offset = 0;
    while (offset < n_tokens) {
        if (session->abort_flag.load(std::memory_order_relaxed)) {
            return false;
        }
        const int32_t chunk = std::min(ubatch_cap, n_tokens - offset);
        llama_batch_ext_clear(session->batch);
        for (int32_t i = 0; i < chunk; ++i) {
            const int32_t idx = llama_batch_ext_add_token(session->batch, 0, tokens[offset + i]);
            if (idx < 0) return false;
            const llama_pos pos = session->n_past + i;
            llama_batch_ext_set_pos(session->batch, idx, &pos);
        }
        const bool is_final_chunk = (offset + chunk) == n_tokens;
        if (need_last_logits && is_final_chunk) {
            llama_batch_ext_set_output_logits(session->batch, chunk - 1, true);
        }
        const int32_t rc = llama_process(session->ctx, LLAMA_PROCESS_TYPE_DECODE, session->batch);
        if (rc != 0) {
            LOGE(
                "llama_process failed with rc=%d at n_past=%d offset=%d chunk=%d abort=%d",
                rc,
                session->n_past,
                offset,
                chunk,
                session->abort_flag.load(std::memory_order_relaxed) ? 1 : 0);
            return false;
        }
        session->n_past += chunk;
        offset += chunk;
    }
    return true;
}

}  // namespace

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeCreate(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jModelPath,
    jint nCtx,
    jint nThreads,
    jint nThreadsBatch) {
    std::call_once(g_llama_backend_once, []() {
        llama_backend_init();
    });

    if (jModelPath == nullptr) return 0L;
    const char* model_path = env->GetStringUTFChars(jModelPath, nullptr);
    if (model_path == nullptr) return 0L;

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;               // CPU-only NEON (no shared GPU RAM duplication)
    mparams.load_mode = LLAMA_LOAD_MODE_MMAP; // File-backed clean weight pages, never mlock on 4 GB RAM

    llama_model* model = llama_model_load_from_file(model_path, mparams);
    env->ReleaseStringUTFChars(jModelPath, model_path);

    if (model == nullptr) {
        LOGE("Failed to load GGUF model");
        return 0L;
    }

    auto* session = new VerbaLlamaSession();
    session->model = model;
    session->vocab = llama_model_get_vocab(model);
    session->n_ctx = std::max<int32_t>(512, nCtx);

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(session->n_ctx);
    cparams.n_batch = 256;
    cparams.n_ubatch = 256;
    cparams.n_threads = std::max<int32_t>(1, nThreads);
    cparams.n_threads_batch = std::max<int32_t>(1, nThreadsBatch);
    cparams.type_k = GGML_TYPE_Q8_0;
    cparams.type_v = GGML_TYPE_Q8_0;
    cparams.flash_attn_type = LLAMA_FLASH_ATTN_TYPE_ENABLED;
    cparams.abort_callback = verba_llama_abort_cb;
    cparams.abort_callback_data = &session->abort_flag;

    session->ctx = llama_init_from_model(model, cparams);
    if (session->ctx == nullptr) {
        LOGE("Failed to create llama_context");
        llama_model_free(model);
        delete session;
        return 0L;
    }

    session->batch = llama_batch_ext_init(session->ctx);
    if (session->batch == nullptr) {
        LOGE("Failed to allocate llama_batch_ext");
        llama_free(session->ctx);
        llama_model_free(model);
        delete session;
        return 0L;
    }

    LOGI("Loaded GGUF model: n_ctx=%d, threads=%d/%d", session->n_ctx, cparams.n_threads, cparams.n_threads_batch);
    return reinterpret_cast<jlong>(session);
}

JNIEXPORT jbyteArray JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeFormatChatPrompt(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jobjectArray jRoles,
    jobjectArray jContents,
    jboolean addAssistant,
    jboolean disableThinking) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr || session->model == nullptr || jRoles == nullptr || jContents == nullptr) {
        return nullptr;
    }

    const jsize count = std::min(env->GetArrayLength(jRoles), env->GetArrayLength(jContents));
    std::vector<std::string> roles_storage;
    std::vector<std::string> contents_storage;
    roles_storage.reserve(static_cast<size_t>(count));
    contents_storage.reserve(static_cast<size_t>(count));

    size_t total_chars = 0;
    for (jsize i = 0; i < count; ++i) {
        auto jRole = static_cast<jstring>(env->GetObjectArrayElement(jRoles, i));
        auto jContent = static_cast<jstring>(env->GetObjectArrayElement(jContents, i));
        const char* r = (jRole != nullptr) ? env->GetStringUTFChars(jRole, nullptr) : "";
        const char* c = (jContent != nullptr) ? env->GetStringUTFChars(jContent, nullptr) : "";
        roles_storage.emplace_back(r != nullptr ? r : "user");
        contents_storage.emplace_back(c != nullptr ? c : "");
        total_chars += roles_storage.back().size() + contents_storage.back().size() + 32;
        if (jRole != nullptr) {
            if (r != nullptr) env->ReleaseStringUTFChars(jRole, r);
            env->DeleteLocalRef(jRole);
        }
        if (jContent != nullptr) {
            if (c != nullptr) env->ReleaseStringUTFChars(jContent, c);
            env->DeleteLocalRef(jContent);
        }
    }

    std::vector<llama_chat_message> msgs;
    msgs.reserve(static_cast<size_t>(count));
    for (size_t i = 0; i < roles_storage.size(); ++i) {
        msgs.push_back({roles_storage[i].c_str(), contents_storage[i].c_str()});
    }

    const bool has_system = (!roles_storage.empty() && roles_storage.front() == "system");
    const char* tmpl = has_system ? llama_model_chat_template(session->model, nullptr) : nullptr;
    std::string formatted;
    if (tmpl != nullptr) {
        std::vector<char> buf(std::max<size_t>(512, total_chars * 2 + 256));
        int32_t res = llama_chat_apply_template(
            tmpl,
            msgs.data(),
            msgs.size(),
            addAssistant == JNI_TRUE,
            buf.data(),
            static_cast<int32_t>(buf.size()));
        if (res > static_cast<int32_t>(buf.size())) {
            buf.resize(static_cast<size_t>(res) + 16);
            res = llama_chat_apply_template(
                tmpl,
                msgs.data(),
                msgs.size(),
                addAssistant == JNI_TRUE,
                buf.data(),
                static_cast<int32_t>(buf.size()));
        }
        if (res > 0) {
            formatted.assign(buf.data(), static_cast<size_t>(res));
        }
    }

    if (formatted.empty()) {
        // Direct incremental ChatML formatting (preserves prewarmed KV cache without injecting redundant default system prompt)
        for (size_t i = 0; i < msgs.size(); ++i) {
            formatted += "<|im_start|>";
            formatted += msgs[i].role;
            formatted += "\n";
            formatted += msgs[i].content;
            formatted += "<|im_end|>\n";
        }
        if (addAssistant == JNI_TRUE) {
            formatted += "<|im_start|>assistant\n";
        }
    }

    // Strictly enforce non-thinking mode so hidden <think> tokens never stall TTS or spike heat.
    if (disableThinking == JNI_TRUE && addAssistant == JNI_TRUE &&
        formatted.find("<think>") == std::string::npos) {
        formatted += "<think>\n</think>\n";
    }

    jbyteArray out = env->NewByteArray(static_cast<jsize>(formatted.size()));
    if (out == nullptr) return nullptr;
    env->SetByteArrayRegion(
        out,
        0,
        static_cast<jsize>(formatted.size()),
        reinterpret_cast<const jbyte*>(formatted.data()));
    return out;
}

JNIEXPORT jint JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeCountTokens(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jbyteArray jTextBytes,
    jboolean addSpecial,
    jboolean parseSpecial) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr || session->vocab == nullptr) return 0;
    const std::string text = jbyte_array_to_string(env, jTextBytes);
    auto tokens = tokenize_string(session->vocab, text, addSpecial == JNI_TRUE, parseSpecial == JNI_TRUE);
    return static_cast<jint>(tokens.size());
}

JNIEXPORT jint JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeGenerateStream(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jbyteArray jPromptDeltaBytes,
    jint maxTokens,
    jint decodeThreads,
    jint prefillThreads,
    jboolean enforceLangGrammar,
    jfloat temperature,
    jfloat topP,
    jobject jCallback) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr || session->ctx == nullptr || session->vocab == nullptr) return -1;

    session->abort_flag.store(false, std::memory_order_relaxed);
    llama_set_n_threads(
        session->ctx,
        std::max<int32_t>(1, decodeThreads),
        std::max<int32_t>(1, prefillThreads));

    const std::string prompt_delta = jbyte_array_to_string(env, jPromptDeltaBytes);
    const bool add_bos = (session->n_past == 0) && llama_vocab_get_add_bos(session->vocab);
    std::vector<llama_token> prompt_tokens = tokenize_string(session->vocab, prompt_delta, add_bos, true);

    if (prompt_tokens.empty()) {
        LOGE("Prompt delta tokenized to 0 tokens");
        return -2;
    }

    if (session->n_past + static_cast<int32_t>(prompt_tokens.size()) >= session->n_ctx) {
        LOGE("Context full before decode: n_past=%d + prompt=%zu >= n_ctx=%d",
             session->n_past, prompt_tokens.size(), session->n_ctx);
        return -3;
    }

    const auto t_start = std::chrono::steady_clock::now();
    LOGI("Prefill start: prompt_tokens=%zu n_past=%d threads=%d/%d",
         prompt_tokens.size(), session->n_past, decodeThreads, prefillThreads);

    if (!decode_token_chunk(
            session,
            prompt_tokens.data(),
            static_cast<int32_t>(prompt_tokens.size()),
            true)) {
        return session->abort_flag.load() ? -99 : -4;
    }

    const auto t_prefill = std::chrono::steady_clock::now();
    const long long prefill_ms =
        std::chrono::duration_cast<std::chrono::milliseconds>(t_prefill - t_start).count();
    LOGI("Prefill complete in %lld ms (n_past=%d)", prefill_ms, session->n_past);

    jclass cb_cls = (jCallback != nullptr) ? env->GetObjectClass(jCallback) : nullptr;
    jmethodID on_bytes = (cb_cls != nullptr)
        ? env->GetMethodID(cb_cls, "onUtf8Bytes", "([B)V")
        : nullptr;
    if (cb_cls != nullptr) env->DeleteLocalRef(cb_cls);

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* chain = llama_sampler_chain_init(sparams);

    if (enforceLangGrammar == JNI_TRUE) {
        static constexpr const char* kLangPrefixGrammar =
            "root ::= \"[lang:\" lang \"] \" body\n"
            "lang ::= \"en\" | \"es\" | \"fr\" | \"de\" | \"pt\" | \"it\" | \"hi\" | \"ja\" | \"zh\"\n"
            "body ::= [^\\x00]+\n";
        llama_sampler* grammar = llama_sampler_init_grammar(session->vocab, kLangPrefixGrammar, "root");
        if (grammar != nullptr) {
            llama_sampler_chain_add(chain, grammar);
        }
    }

    llama_sampler_chain_add(chain, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(chain, llama_sampler_init_top_p(std::clamp(topP, 0.1f, 1.0f), 1));
    llama_sampler_chain_add(
        chain,
        llama_sampler_init_penalties(llama_vocab_n_tokens(session->vocab), 64, 1.15f, 0.05f, 0.0f));
    llama_sampler_chain_add(chain, llama_sampler_init_temp(std::max(0.05f, temperature)));
    llama_sampler_chain_add(chain, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    int32_t generated = 0;
    std::string utf8_buf;
    utf8_buf.reserve(256);

    const int32_t safe_max = std::min<int32_t>(maxTokens, std::max<int32_t>(1, session->n_ctx - session->n_past - 1));
    for (int32_t step = 0; step < safe_max; ++step) {
        if (session->abort_flag.load(std::memory_order_relaxed)) {
            break;
        }

        llama_token token = llama_sampler_sample(chain, session->ctx, -1);
        llama_sampler_accept(chain, token);

        if (llama_vocab_is_eog(session->vocab, token)) {
            break;
        }

        char piece[256];
        int32_t piece_len = llama_token_to_piece(session->vocab, token, piece, sizeof(piece), 0, false);
        if (piece_len < 0) {
            std::vector<char> large_piece(static_cast<size_t>(-piece_len) + 4);
            piece_len = llama_token_to_piece(
                session->vocab,
                token,
                large_piece.data(),
                static_cast<int32_t>(large_piece.size()),
                0,
                false);
            if (piece_len > 0) {
                utf8_buf.append(large_piece.data(), static_cast<size_t>(piece_len));
            }
        } else if (piece_len > 0) {
            utf8_buf.append(piece, static_cast<size_t>(piece_len));
        }

        const size_t ready_len = utf8_complete_prefix_len(utf8_buf);
        if (ready_len > 0) {
            emit_utf8_bytes(env, jCallback, on_bytes, utf8_buf.data(), ready_len);
            utf8_buf.erase(0, ready_len);
        }

        ++generated;

        if (!decode_token_chunk(session, &token, 1, true)) {
            break;
        }
    }

    // Flush any remaining complete bytes at end of turn.
    if (!utf8_buf.empty() && !session->abort_flag.load(std::memory_order_relaxed)) {
        const size_t ready_len = utf8_complete_prefix_len(utf8_buf);
        if (ready_len > 0) {
            emit_utf8_bytes(env, jCallback, on_bytes, utf8_buf.data(), ready_len);
        }
    }

    llama_sampler_free(chain);
    const auto t_end = std::chrono::steady_clock::now();
    const long long total_ms =
        std::chrono::duration_cast<std::chrono::milliseconds>(t_end - t_start).count();
    LOGI("Decode finished: generated=%d total_ms=%lld abort=%d",
         generated, total_ms, session->abort_flag.load(std::memory_order_relaxed) ? 1 : 0);
    return session->abort_flag.load(std::memory_order_relaxed) ? -99 : generated;
}

JNIEXPORT jboolean JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativePrefillPrompt(
    JNIEnv* env,
    jobject /* thiz */,
    jlong handle,
    jbyteArray jPromptBytes,
    jint prefillThreads) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr || session->ctx == nullptr || session->vocab == nullptr) {
        return JNI_FALSE;
    }
    session->abort_flag.store(false, std::memory_order_relaxed);
    const std::string prompt = jbyte_array_to_string(env, jPromptBytes);
    if (prompt.empty()) return JNI_TRUE;

    const bool add_bos = (session->n_past == 0);
    std::vector<llama_token> prompt_tokens = tokenize_string(session->vocab, prompt, add_bos, true);
    if (prompt_tokens.empty()) return JNI_FALSE;
    if (session->n_past + static_cast<int32_t>(prompt_tokens.size()) >= session->n_ctx) {
        return JNI_FALSE;
    }

    llama_set_n_threads(
        session->ctx,
        std::max<int32_t>(1, prefillThreads),
        std::max<int32_t>(1, prefillThreads));

    const auto t0 = std::chrono::steady_clock::now();
    const bool ok = decode_token_chunk(
        session,
        prompt_tokens.data(),
        static_cast<int32_t>(prompt_tokens.size()),
        false);
    const auto t1 = std::chrono::steady_clock::now();
    const long long ms = std::chrono::duration_cast<std::chrono::milliseconds>(t1 - t0).count();
    LOGI("Prewarm KV prompt: tokens=%zu n_past=%d in %lld ms ok=%d",
         prompt_tokens.size(), session->n_past, ms, ok ? 1 : 0);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeRequestAbort(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session != nullptr) {
        session->abort_flag.store(true, std::memory_order_relaxed);
    }
}

JNIEXPORT void JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeResetMemory(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr || session->ctx == nullptr) return;
    session->abort_flag.store(false, std::memory_order_relaxed);
    llama_memory_t mem = llama_get_memory(session->ctx);
    if (mem != nullptr) {
        llama_memory_seq_rm(mem, 0, -1, -1);
    }
    session->n_past = 0;
}

JNIEXPORT jboolean JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeEvictMiddleRange(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle,
    jint keepPrefixTokens,
    jint evictEndPos) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr || session->ctx == nullptr) return JNI_FALSE;
    if (keepPrefixTokens < 0 || evictEndPos <= keepPrefixTokens || evictEndPos > session->n_past) {
        return JNI_FALSE;
    }

    llama_memory_t mem = llama_get_memory(session->ctx);
    if (mem == nullptr) return JNI_FALSE;

    // For hybrid DeltaNet models (Qwen3.5-0.8B), llama_memory_seq_rm returns false on
    // partial middle removal; caller then performs full reset + fast re-prefill.
    if (!llama_memory_seq_rm(mem, 0, keepPrefixTokens, evictEndPos)) {
        return JNI_FALSE;
    }

    const int32_t delta = evictEndPos - keepPrefixTokens;
    llama_memory_seq_add(mem, 0, evictEndPos, -1, -delta);
    session->n_past -= delta;
    return JNI_TRUE;
}

JNIEXPORT jint JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeGetPastTokens(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    return session != nullptr ? static_cast<jint>(session->n_past) : 0;
}

JNIEXPORT void JNICALL
Java_com_verbaedge_assistant_nativebridge_LlamaEngine_nativeRelease(
    JNIEnv* /* env */,
    jobject /* thiz */,
    jlong handle) {
    auto* session = reinterpret_cast<VerbaLlamaSession*>(handle);
    if (session == nullptr) return;
    if (session->batch != nullptr) llama_batch_ext_free(session->batch);
    if (session->ctx != nullptr) llama_free(session->ctx);
    if (session->model != nullptr) llama_model_free(session->model);
    delete session;
}

}  // extern "C"
