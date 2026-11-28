#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <chrono>
#include <mutex>
#include <string>
#include <vector>
#include <algorithm>
#include "llama.h"

#define TAG "GLOCAL-NATIVE"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {
struct Engine {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    llama_sampler * sampler = nullptr;
    std::atomic<bool> cancelled{false};
    std::mutex mutex;
};
Engine engine;

void clear_locked() {
    if (engine.sampler) { llama_sampler_free(engine.sampler); engine.sampler = nullptr; }
    if (engine.ctx) { llama_free(engine.ctx); engine.ctx = nullptr; }
    if (engine.model) { llama_model_free(engine.model); engine.model = nullptr; }
}

void throw_error(JNIEnv * env, const char * message) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls) env->ThrowNew(cls, message);
}

std::string piece(const llama_vocab * vocab, llama_token token) {
    std::vector<char> buffer(256);
    int n = llama_token_to_piece(vocab, token, buffer.data(), (int) buffer.size(), 0, true);
    if (n < 0) {
        buffer.resize((size_t) -n);
        n = llama_token_to_piece(vocab, token, buffer.data(), (int) buffer.size(), 0, true);
    }
    return n > 0 ? std::string(buffer.data(), (size_t) n) : std::string();
}

// Length of the longest prefix that does not end in the middle of a multi-byte UTF-8
// sequence. Tokens for Myanmar text often split a character across two tokens, so
// only complete characters are handed to Kotlin and the rest waits for the next token.
size_t utf8_complete_prefix(const std::string & s) {
    size_t n = s.size();
    size_t i = n;
    size_t back = 0;
    while (i > 0 && back < 4) {
        --i; ++back;
        unsigned char c = (unsigned char) s[i];
        if ((c & 0xC0) != 0x80) {
            size_t need = (c & 0x80) == 0 ? 1 : (c & 0xE0) == 0xC0 ? 2 : (c & 0xF0) == 0xE0 ? 3 : (c & 0xF8) == 0xF0 ? 4 : 1;
            return (n - i >= need) ? n : i;
        }
    }
    return n;
}

// NewStringUTF accepts JNI modified UTF-8 rather than ordinary UTF-8. Model output is
// ordinary UTF-8, so construct a Java String through its byte[] UTF-8 constructor.
jstring utf8_to_jstring(JNIEnv * env, const std::string & value) {
    jbyteArray bytes = env->NewByteArray((jsize) value.size());
    if (!bytes) return nullptr;
    if (!value.empty()) {
        env->SetByteArrayRegion(bytes, 0, (jsize) value.size(), reinterpret_cast<const jbyte *>(value.data()));
    }
    jclass string_class = env->FindClass("java/lang/String");
    if (!string_class) { env->DeleteLocalRef(bytes); return nullptr; }
    jmethodID constructor = env->GetMethodID(string_class, "<init>", "([BLjava/lang/String;)V");
    if (!constructor) { env->DeleteLocalRef(string_class); env->DeleteLocalRef(bytes); return nullptr; }
    jstring charset = env->NewStringUTF("UTF-8");
    auto result = static_cast<jstring>(env->NewObject(string_class, constructor, bytes, charset));
    env->DeleteLocalRef(charset);
    env->DeleteLocalRef(string_class);
    env->DeleteLocalRef(bytes);
    return result;
}

// Delivers UTF-8 byte chunks to the Kotlin TokenSink. Returns false when Kotlin asks to stop.
struct TokenSink {
    JNIEnv * env;
    jobject callback;
    jmethodID method;

    bool emit(const std::string & bytes) {
        if (bytes.empty()) return true;
        jbyteArray arr = env->NewByteArray((jsize) bytes.size());
        if (!arr) return false;
        env->SetByteArrayRegion(arr, 0, (jsize) bytes.size(), reinterpret_cast<const jbyte *>(bytes.data()));
        jboolean keep = env->CallBooleanMethod(callback, method, arr);
        env->DeleteLocalRef(arr);
        if (env->ExceptionCheck()) { env->ExceptionClear(); return false; }
        return keep == JNI_TRUE;
    }
};

long long now_ms() {
    return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::steady_clock::now().time_since_epoch()).count();
}
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeSystemInfo(JNIEnv * env, jobject) {
    return env->NewStringUTF(llama_print_system_info());
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeLoadModel(JNIEnv * env, jobject, jstring path, jint contextSize, jint threads) {
    std::lock_guard<std::mutex> guard(engine.mutex);
    clear_locked();
    const char * raw = env->GetStringUTFChars(path, nullptr);
    llama_backend_init();
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    engine.model = llama_model_load_from_file(raw, mp);
    env->ReleaseStringUTFChars(path, raw);
    if (!engine.model) { throw_error(env, "GGUF model could not be loaded"); return JNI_FALSE; }

    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) std::max(256, (int) contextSize);
    cp.n_batch = (uint32_t) std::min(512, std::max(64, (int) contextSize));
    cp.n_threads = std::max(1, (int) threads);
    cp.n_threads_batch = cp.n_threads;
    cp.no_perf = false;
    engine.ctx = llama_new_context_with_model(engine.model, cp);
    if (!engine.ctx) { clear_locked(); throw_error(env, "Not enough memory for model context"); return JNI_FALSE; }
    engine.cancelled = false;
    return JNI_TRUE;
}

extern "C" JNIEXPORT void JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeUnload(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(engine.mutex);
    engine.cancelled = true;
    clear_locked();
}

extern "C" JNIEXPORT void JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeCancel(JNIEnv *, jobject) {
    engine.cancelled = true;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeHasChatTemplate(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> guard(engine.mutex);
    if (!engine.model) return JNI_FALSE;
    return llama_model_chat_template(engine.model, nullptr) != nullptr ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeApplyChatTemplate(JNIEnv * env, jobject, jstring systemPrompt, jobjectArray roles, jobjectArray contents) {
    std::lock_guard<std::mutex> guard(engine.mutex);
    if (!engine.model) { throw_error(env, "Load a GGUF model first"); return nullptr; }
    jsize role_count = env->GetArrayLength(roles);
    if (role_count != env->GetArrayLength(contents)) { throw_error(env, "Invalid chat history"); return nullptr; }

    const char * system_raw = env->GetStringUTFChars(systemPrompt, nullptr);
    std::string system_text(system_raw ? system_raw : "");
    if (system_raw) env->ReleaseStringUTFChars(systemPrompt, system_raw);

    std::vector<std::string> role_values;
    std::vector<std::string> content_values;
    role_values.reserve((size_t) role_count + 1);
    content_values.reserve((size_t) role_count + 1);
    if (!system_text.empty()) {
        role_values.emplace_back("system");
        content_values.push_back(system_text);
    }
    for (jsize i = 0; i < role_count; ++i) {
        auto role = static_cast<jstring>(env->GetObjectArrayElement(roles, i));
        auto content = static_cast<jstring>(env->GetObjectArrayElement(contents, i));
        const char * role_raw = env->GetStringUTFChars(role, nullptr);
        const char * content_raw = env->GetStringUTFChars(content, nullptr);
        role_values.emplace_back(role_raw ? role_raw : "");
        content_values.emplace_back(content_raw ? content_raw : "");
        if (role_raw) env->ReleaseStringUTFChars(role, role_raw);
        if (content_raw) env->ReleaseStringUTFChars(content, content_raw);
        env->DeleteLocalRef(role);
        env->DeleteLocalRef(content);
    }

    std::vector<llama_chat_message> messages;
    messages.reserve(role_values.size());
    for (size_t i = 0; i < role_values.size(); ++i) {
        messages.push_back({role_values[i].c_str(), content_values[i].c_str()});
    }
    // Use the template embedded in the GGUF. Models without one (some base/legacy conversions)
    // fall back to ChatML, which llama.cpp supports by name.
    const char * chat_template = llama_model_chat_template(engine.model, nullptr);
    if (!chat_template) chat_template = "chatml";
    int32_t required = llama_chat_apply_template(chat_template, messages.data(), messages.size(), true, nullptr, 0);
    if (required < 0 && std::string(chat_template) != "chatml") {
        chat_template = "chatml";
        required = llama_chat_apply_template(chat_template, messages.data(), messages.size(), true, nullptr, 0);
    }
    if (required < 0) { throw_error(env, "Model chat template could not be applied"); return nullptr; }
    std::vector<char> output((size_t) required + 1, '\0');
    int32_t written = llama_chat_apply_template(chat_template, messages.data(), messages.size(), true, output.data(), output.size());
    if (written < 0) { throw_error(env, "Model chat template could not be applied"); return nullptr; }
    return utf8_to_jstring(env, std::string(output.data(), (size_t) written));
}

// Streams generated text to `sink` (Kotlin TokenSink.onToken(ByteArray): Boolean).
// Returns long[4]: {prompt tokens, generated tokens, prompt eval ms, generation ms}.
extern "C" JNIEXPORT jlongArray JNICALL
Java_com_gikoko_glocal_core_engine_NativeLlama_nativeGenerate(JNIEnv * env, jobject, jstring prompt, jint maxTokens, jfloat temperature, jint topK, jfloat topP, jfloat repeatPenalty, jobject sink) {
    std::lock_guard<std::mutex> guard(engine.mutex);
    if (!engine.model || !engine.ctx) { throw_error(env, "Load a GGUF model first"); return nullptr; }
    if (!sink) { throw_error(env, "Missing token sink"); return nullptr; }
    jclass sink_class = env->GetObjectClass(sink);
    jmethodID on_token = env->GetMethodID(sink_class, "onToken", "([B)Z");
    env->DeleteLocalRef(sink_class);
    if (!on_token) { throw_error(env, "TokenSink.onToken not found"); return nullptr; }
    TokenSink out{env, sink, on_token};

    const char * raw = env->GetStringUTFChars(prompt, nullptr);
    std::string text(raw ? raw : "");
    if (raw) env->ReleaseStringUTFChars(prompt, raw);
    const llama_vocab * vocab = llama_model_get_vocab(engine.model);
    int count = -llama_tokenize(vocab, text.c_str(), (int) text.size(), nullptr, 0, true, true);
    if (count <= 0) { throw_error(env, "Prompt tokenization failed"); return nullptr; }
    std::vector<llama_token> tokens((size_t) count);
    if (llama_tokenize(vocab, text.c_str(), (int) text.size(), tokens.data(), count, true, true) < 0) {
        throw_error(env, "Prompt tokenization failed"); return nullptr;
    }
    if ((uint32_t) count + (uint32_t) maxTokens >= llama_n_ctx(engine.ctx)) {
        throw_error(env, "Conversation is too long for the configured context. Start a new chat or increase context size."); return nullptr;
    }

    llama_memory_clear(llama_get_memory(engine.ctx), false);
    if (engine.sampler) llama_sampler_free(engine.sampler);
    auto sp = llama_sampler_chain_default_params();
    sp.no_perf = false;
    engine.sampler = llama_sampler_chain_init(sp);
    llama_sampler_chain_add(engine.sampler, llama_sampler_init_top_k(std::max(1, (int) topK)));
    llama_sampler_chain_add(engine.sampler, llama_sampler_init_top_p(std::clamp((float) topP, 0.05f, 1.0f), 1));
    llama_sampler_chain_add(engine.sampler, llama_sampler_init_penalties(64, std::max(0.1f, (float) repeatPenalty), 0.0f, 0.0f));
    if (temperature <= 0.01f) llama_sampler_chain_add(engine.sampler, llama_sampler_init_greedy());
    else {
        llama_sampler_chain_add(engine.sampler, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(engine.sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    engine.cancelled = false;
    const long long t0 = now_ms();
    // Prompt evaluation in n_batch sized chunks so long histories do not exceed the batch limit.
    const int n_batch = (int) llama_n_batch(engine.ctx);
    for (int start = 0; start < count; start += n_batch) {
        if (engine.cancelled) break;
        int len = std::min(n_batch, count - start);
        llama_batch batch = llama_batch_get_one(tokens.data() + start, len);
        if (llama_decode(engine.ctx, batch) != 0) { throw_error(env, "Prompt evaluation failed"); return nullptr; }
    }
    const long long t1 = now_ms();

    std::string pending;
    int generated = 0;
    for (int i = 0; i < maxTokens && !engine.cancelled; ++i) {
        llama_token token = llama_sampler_sample(engine.sampler, engine.ctx, -1);
        if (llama_vocab_is_eog(vocab, token)) break;
        ++generated;
        pending += piece(vocab, token);
        size_t ready = utf8_complete_prefix(pending);
        if (ready > 0) {
            if (!out.emit(pending.substr(0, ready))) { engine.cancelled = true; break; }
            pending.erase(0, ready);
        }
        llama_sampler_accept(engine.sampler, token);
        llama_batch batch = llama_batch_get_one(&token, 1);
        if (llama_decode(engine.ctx, batch) != 0) break;
    }
    // Flush whatever remains, even if it is an incomplete character; Kotlin decodes leniently.
    if (!pending.empty()) out.emit(pending);
    const long long t2 = now_ms();

    jlongArray stats = env->NewLongArray(4);
    if (!stats) return nullptr;
    jlong values[4] = { (jlong) count, (jlong) generated, (jlong) (t1 - t0), (jlong) (t2 - t1) };
    env->SetLongArrayRegion(stats, 0, 4, values);
    return stats;
}
