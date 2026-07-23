// Hearth AI — JNI bridge to llama.cpp
// Runs a GGUF model fully on-device. The model file is memory-mapped, so RAM
// usage stays far below the file size (this is why native works where the
// browser/WebGPU path runs out of memory).

#include <jni.h>
#include <string>
#include <vector>
#include <cstring>

#include "llama.h"

#ifdef __ANDROID__
#include <android/log.h>
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO,  "HearthJNI", __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "HearthJNI", __VA_ARGS__)
#else
#include <cstdio>
#define LOGI(...) do { fprintf(stdout, __VA_ARGS__); fprintf(stdout, "\n"); } while (0)
#define LOGE(...) do { fprintf(stderr, __VA_ARGS__); fprintf(stderr, "\n"); } while (0)
#endif

struct HearthCtx {
    llama_model        * model = nullptr;
    llama_context      * ctx   = nullptr;
    llama_sampler      * smpl  = nullptr;
    const llama_vocab  * vocab = nullptr;
    volatile bool        stop  = false;
};

static std::string jstr(JNIEnv * env, jstring s) {
    if (s == nullptr) return std::string();
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string out = c ? std::string(c) : std::string();
    if (c) env->ReleaseStringUTFChars(s, c);
    return out;
}

extern "C" {

JNIEXPORT void JNICALL
Java_ai_hearth_app_LlamaBridge_nativeBackendInit(JNIEnv *, jobject) {
    llama_backend_init();
}

JNIEXPORT jlong JNICALL
Java_ai_hearth_app_LlamaBridge_nativeLoadModel(JNIEnv * env, jobject,
                                               jstring jPath, jint nCtx, jint nThreads) {
    const std::string path = jstr(env, jPath);

    llama_model_params mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;      // CPU inference — most compatible across phones
    mparams.use_mmap     = true;   // critical: keeps RAM usage low
    mparams.use_mlock    = false;

    llama_model * model = llama_model_load_from_file(path.c_str(), mparams);
    if (model == nullptr) {
        LOGE("failed to load model: %s", path.c_str());
        return 0;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx           = (uint32_t) (nCtx > 0 ? nCtx : 2048);
    cparams.n_batch         = 256;
    cparams.n_ubatch        = 256;
    cparams.n_threads       = nThreads > 0 ? nThreads : 4;
    cparams.n_threads_batch = cparams.n_threads;

    llama_context * ctx = llama_init_from_model(model, cparams);
    if (ctx == nullptr) {
        LOGE("failed to create context");
        llama_model_free(model);
        return 0;
    }

    HearthCtx * h = new HearthCtx();
    h->model = model;
    h->ctx   = ctx;
    h->smpl  = nullptr;   // built per generation so settings can change live
    h->vocab = llama_model_get_vocab(model);

    LOGI("model loaded, n_ctx=%u", llama_n_ctx(ctx));
    return reinterpret_cast<jlong>(h);
}

// Build a prompt using the model's own chat template.
JNIEXPORT jstring JNICALL
Java_ai_hearth_app_LlamaBridge_nativeFormatChat(JNIEnv * env, jobject, jlong handle,
                                                jobjectArray jRoles, jobjectArray jContents) {
    HearthCtx * h = reinterpret_cast<HearthCtx *>(handle);
    if (h == nullptr) return env->NewStringUTF("");

    const jsize n = env->GetArrayLength(jRoles);
    std::vector<std::string> roles, contents;
    roles.reserve(n); contents.reserve(n);
    for (jsize i = 0; i < n; i++) {
        jstring r = (jstring) env->GetObjectArrayElement(jRoles, i);
        jstring c = (jstring) env->GetObjectArrayElement(jContents, i);
        roles.push_back(jstr(env, r));
        contents.push_back(jstr(env, c));
        env->DeleteLocalRef(r);
        env->DeleteLocalRef(c);
    }

    std::vector<llama_chat_message> msgs;
    msgs.reserve(n);
    for (jsize i = 0; i < n; i++) {
        llama_chat_message m;
        m.role    = roles[i].c_str();
        m.content = contents[i].c_str();
        msgs.push_back(m);
    }

    const char * tmpl = llama_model_chat_template(h->model, nullptr);

    std::vector<char> buf(8192);
    int32_t len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true,
                                            buf.data(), (int32_t) buf.size());
    if (len > (int32_t) buf.size()) {
        buf.resize(len + 1);
        len = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true,
                                        buf.data(), (int32_t) buf.size());
    }
    if (len < 0) {
        // No usable template — fall back to a plain transcript.
        std::string fallback;
        for (jsize i = 0; i < n; i++) fallback += roles[i] + ": " + contents[i] + "\n";
        fallback += "assistant:";
        return env->NewStringUTF(fallback.c_str());
    }

    return env->NewStringUTF(std::string(buf.data(), len).c_str());
}

// Generate a reply. Each token is pushed to callback.onToken(String): Boolean.
// Returning false from Kotlin stops generation.
JNIEXPORT jstring JNICALL
Java_ai_hearth_app_LlamaBridge_nativeGenerate(JNIEnv * env, jobject, jlong handle,
                                              jstring jPrompt, jint maxTokens,
                                              jfloat temp, jfloat topP, jint topK,
                                              jfloat repeatPenalty, jobject callback) {
    HearthCtx * h = reinterpret_cast<HearthCtx *>(handle);
    if (h == nullptr) return env->NewStringUTF("");
    h->stop = false;

    // ---- build a sampler for this run using the user's settings ----
    if (h->smpl != nullptr) { llama_sampler_free(h->smpl); h->smpl = nullptr; }
    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    h->smpl = llama_sampler_chain_init(sparams);
    if (repeatPenalty > 1.0f) {
        llama_sampler_chain_add(h->smpl, llama_sampler_init_penalties(64, repeatPenalty, 0.0f, 0.0f));
    }
    if (temp <= 0.01f) {
        llama_sampler_chain_add(h->smpl, llama_sampler_init_greedy());
    } else {
        if (topK > 0)   llama_sampler_chain_add(h->smpl, llama_sampler_init_top_k(topK));
        if (topP < 1.0f) llama_sampler_chain_add(h->smpl, llama_sampler_init_top_p(topP, 1));
        llama_sampler_chain_add(h->smpl, llama_sampler_init_temp(temp));
        llama_sampler_chain_add(h->smpl, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));
    }

    const std::string prompt = jstr(env, jPrompt);

    jclass    cbClass  = env->GetObjectClass(callback);
    jmethodID onToken  = env->GetMethodID(cbClass, "onToken", "(Ljava/lang/String;)Z");

    // ---- tokenize the prompt ----
    const int32_t n_prompt = -llama_tokenize(h->vocab, prompt.c_str(), (int32_t) prompt.size(),
                                             nullptr, 0, true, true);
    if (n_prompt <= 0) return env->NewStringUTF("");

    std::vector<llama_token> tokens(n_prompt);
    if (llama_tokenize(h->vocab, prompt.c_str(), (int32_t) prompt.size(),
                       tokens.data(), (int32_t) tokens.size(), true, true) < 0) {
        return env->NewStringUTF("");
    }

    // ---- start with a fresh context each turn (history is re-sent by Kotlin) ----
    llama_memory_clear(llama_get_memory(h->ctx), true);

    llama_batch batch = llama_batch_get_one(tokens.data(), (int32_t) tokens.size());

    std::string full;
    for (int32_t i = 0; i < maxTokens; i++) {
        if (h->stop) break;

        if (llama_decode(h->ctx, batch) != 0) {
            LOGE("llama_decode failed (context full?)");
            break;
        }

        const llama_token id = llama_sampler_sample(h->smpl, h->ctx, -1);
        if (llama_vocab_is_eog(h->vocab, id)) break;

        char piece[512];
        const int32_t n_chars = llama_token_to_piece(h->vocab, id, piece, sizeof(piece), 0, true);
        if (n_chars < 0) break;

        const std::string s(piece, n_chars);
        full += s;

        jstring js = env->NewStringUTF(s.c_str());
        jboolean keepGoing = JNI_TRUE;
        if (onToken != nullptr) keepGoing = env->CallBooleanMethod(callback, onToken, js);
        env->DeleteLocalRef(js);
        if (env->ExceptionCheck()) { env->ExceptionClear(); break; }
        if (keepGoing == JNI_FALSE) break;

        batch = llama_batch_get_one(const_cast<llama_token *>(&id), 1);
    }

    return env->NewStringUTF(full.c_str());
}

JNIEXPORT void JNICALL
Java_ai_hearth_app_LlamaBridge_nativeStop(JNIEnv *, jobject, jlong handle) {
    HearthCtx * h = reinterpret_cast<HearthCtx *>(handle);
    if (h != nullptr) h->stop = true;
}

JNIEXPORT void JNICALL
Java_ai_hearth_app_LlamaBridge_nativeReset(JNIEnv *, jobject, jlong handle) {
    HearthCtx * h = reinterpret_cast<HearthCtx *>(handle);
    if (h != nullptr && h->ctx != nullptr) llama_memory_clear(llama_get_memory(h->ctx), true);
}

JNIEXPORT void JNICALL
Java_ai_hearth_app_LlamaBridge_nativeFree(JNIEnv *, jobject, jlong handle) {
    HearthCtx * h = reinterpret_cast<HearthCtx *>(handle);
    if (h == nullptr) return;
    if (h->smpl)  llama_sampler_free(h->smpl);
    if (h->ctx)   llama_free(h->ctx);
    if (h->model) llama_model_free(h->model);
    delete h;
}

} // extern "C"
