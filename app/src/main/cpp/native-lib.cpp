#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <string>
#include <vector>
#include <unistd.h>
#include "llama.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "RomanAI", __VA_ARGS__)

static llama_model *g_model = nullptr;
static llama_context *g_context = nullptr;
static llama_sampler *g_sampler = nullptr;
static const llama_vocab *g_vocab = nullptr;
static bool g_backend_ready = false;
static int g_context_size = 1024;
static int g_thread_count = 3;

static void clear_generation() {
    if (g_sampler) {
        llama_sampler_free(g_sampler);
        g_sampler = nullptr;
    }
    if (g_context) {
        llama_free(g_context);
        g_context = nullptr;
    }
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_romanai_app_NativeLlama_nativeLoad(
        JNIEnv *env, jobject, jstring modelPath, jint contextSize, jint threads) {
    const char *path = env->GetStringUTFChars(modelPath, nullptr);
    if (!g_backend_ready) {
        llama_backend_init();
        g_backend_ready = true;
    }
    g_context_size = std::max(512, std::min((int) contextSize, 2048));
    g_thread_count = std::max(2, std::min((int) threads, 4));
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0;
    modelParams.use_mmap = true;
    g_model = llama_model_load_from_file(path, modelParams);
    env->ReleaseStringUTFChars(modelPath, path);

    if (!g_model) {
        LOGE("Не удалось открыть GGUF-модель");
        return 1;
    }
    g_vocab = llama_model_get_vocab(g_model);
    return g_vocab ? 0 : 2;
}

extern "C"
JNIEXPORT jint JNICALL
Java_ru_romanai_app_NativeLlama_nativeBegin(
        JNIEnv *env, jobject, jstring jPrompt) {
    if (!g_model || !g_vocab) return 1;
    clear_generation();

    const char *raw = env->GetStringUTFChars(jPrompt, nullptr);
    std::string prompt(raw);
    env->ReleaseStringUTFChars(jPrompt, raw);

    llama_context_params params = llama_context_default_params();
    params.n_ctx = g_context_size;
    params.n_batch = 128;
    params.n_ubatch = 64;
    const int available = (int) sysconf(_SC_NPROCESSORS_ONLN);
    const int threadCount = std::max(2, std::min(g_thread_count, std::max(2, available)));
    params.n_threads = threadCount;
    params.n_threads_batch = threadCount;
    g_context = llama_init_from_model(g_model, params);
    if (!g_context) return 2;

    std::vector<llama_token> tokens(prompt.size() + 128);
    int32_t count = llama_tokenize(
        g_vocab, prompt.c_str(), (int32_t) prompt.size(),
        tokens.data(), (int32_t) tokens.size(), true, true
    );
    if (count < 0) {
        tokens.resize((size_t) -count);
        count = llama_tokenize(
            g_vocab, prompt.c_str(), (int32_t) prompt.size(),
            tokens.data(), (int32_t) tokens.size(), true, true
        );
    }
    if (count <= 0 || count > (int32_t) tokens.size()) {
        clear_generation();
        return 3;
    }
    tokens.resize((size_t) count);

    llama_batch batch = llama_batch_get_one(tokens.data(), (int32_t) tokens.size());
    if (llama_decode(g_context, batch) != 0) {
        clear_generation();
        return 4;
    }
    g_sampler = llama_sampler_init_greedy();
    return g_sampler ? 0 : 5;
}

extern "C"
JNIEXPORT jstring JNICALL
Java_ru_romanai_app_NativeLlama_nativeNext(JNIEnv *env, jobject) {
    if (!g_context || !g_sampler || !g_vocab) return nullptr;

    const llama_token token = llama_sampler_sample(g_sampler, g_context, -1);
    if (llama_vocab_is_eog(g_vocab, token)) return nullptr;

    std::vector<char> piece(256);
    int32_t length = llama_token_to_piece(
        g_vocab, token, piece.data(), (int32_t) piece.size(), 0, true
    );
    if (length < 0) {
        piece.resize((size_t) -length);
        length = llama_token_to_piece(
            g_vocab, token, piece.data(), (int32_t) piece.size(), 0, true
        );
    }
    if (length <= 0) return nullptr;

    llama_token nextToken = token;
    llama_batch batch = llama_batch_get_one(&nextToken, 1);
    if (llama_decode(g_context, batch) != 0) {
        LOGE("Ошибка декодирования следующего токена");
        return nullptr;
    }
    return env->NewStringUTF(std::string(piece.data(), (size_t) length).c_str());
}

extern "C"
JNIEXPORT void JNICALL
Java_ru_romanai_app_NativeLlama_nativeEnd(JNIEnv *, jobject) {
    clear_generation();
}

extern "C"
JNIEXPORT void JNICALL
Java_ru_romanai_app_NativeLlama_nativeUnload(JNIEnv *, jobject) {
    clear_generation();
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
        g_vocab = nullptr;
    }
}
