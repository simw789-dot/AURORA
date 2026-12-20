#include <jni.h>
#include <android/log.h>
#include <algorithm>
#include <cstdint>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"

#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, "AURORA-LLAMA", __VA_ARGS__)

static std::mutex g_mutex;
static llama_model * g_model = nullptr;
static llama_context * g_ctx = nullptr;
static const llama_vocab * g_vocab = nullptr;

static void release_locked() {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_vocab = nullptr;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_aurora_ai_NativeLlama_loadModel(JNIEnv * env, jobject, jstring path) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const char * model_path = env->GetStringUTFChars(path, nullptr);
    if (!model_path) return JNI_FALSE;
    release_locked();
    llama_backend_init();

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;
    g_model = llama_model_load_from_file(model_path, model_params);
    env->ReleaseStringUTFChars(path, model_path);
    if (!g_model) {
        LOGE("llama_model_load_from_file failed");
        return JNI_FALSE;
    }

    llama_context_params ctx_params = llama_context_default_params();
    // Conservative memory footprint for entry-level Android phones.
    ctx_params.n_ctx = 2048;
    ctx_params.n_batch = 256;
    ctx_params.n_ubatch = 128;
    g_ctx = llama_init_from_model(g_model, ctx_params);
    if (!g_ctx) {
        LOGE("llama_init_from_model failed");
        release_locked();
        return JNI_FALSE;
    }
    llama_set_n_threads(g_ctx, 4, 4);
    g_vocab = llama_model_get_vocab(g_model);
    return g_vocab ? JNI_TRUE : JNI_FALSE;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aurora_ai_NativeLlama_generate(JNIEnv * env, jobject, jstring input, jint max_tokens) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx || !g_vocab) {
        return env->NewStringUTF("النموذج المحلي غير محمّل.");
    }

    const char * raw = env->GetStringUTFChars(input, nullptr);
    if (!raw) return env->NewStringUTF("");
    std::string user(raw);
    env->ReleaseStringUTFChars(input, raw);

    const std::string prompt =
        "<|im_start|>system\nأنت AURORA، مساعد مفيد ودقيق. أجب بلغة المستخدم. "
        "إذا لم تعرف، صرّح بذلك ولا تخترع معلومات. لا تستخدم الإنترنت؛ أنت تعمل محلياً. /no_think<|im_end|>\n"
        "<|im_start|>user\n" + user + "<|im_end|>\n<|im_start|>assistant\n";

    llama_memory_clear(llama_get_memory(g_ctx), true);
    int32_t needed = -llama_tokenize(g_vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (needed <= 0 || needed > 1800) return env->NewStringUTF("السؤال طويل جداً بالنسبة إلى مساحة السياق الحالية.");
    std::vector<llama_token> tokens((size_t) needed);
    int32_t count = llama_tokenize(g_vocab, prompt.c_str(), (int32_t) prompt.size(), tokens.data(), needed, true, true);
    if (count <= 0) return env->NewStringUTF("تعذر تحويل السؤال إلى رموز للنموذج.");

    llama_batch_ext * batch = llama_batch_ext_init(g_ctx);
    if (!batch) return env->NewStringUTF("تعذر إنشاء دفعة الاستدلال.");
    int32_t position = 0;
    int32_t result = 0;
    for (int32_t i = 0; i < count; ++i) {
        int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[(size_t)i]);
        if (idx < 0) { result = -1; break; }
        llama_pos pos = position++;
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, i == count - 1);
    }
    if (result == 0) result = llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
    llama_batch_ext_clear(batch);
    if (result != 0) {
        llama_batch_ext_free(batch);
        return env->NewStringUTF("فشلت معالجة السؤال داخل النموذج.");
    }

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(sampler_params);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string output;
    const int32_t limit = std::max(1, std::min((int32_t) max_tokens, 512));
    char piece[256];
    for (int32_t i = 0; i < limit && position < (int32_t) llama_n_ctx(g_ctx); ++i) {
        llama_token token = llama_sampler_sample(sampler, g_ctx, -1);
        if (llama_vocab_is_eog(g_vocab, token)) break;
        llama_sampler_accept(sampler, token);
        int32_t n = llama_token_to_piece(g_vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) output.append(piece, (size_t)n);

        int32_t idx = llama_batch_ext_add_token(batch, 0, token);
        if (idx < 0) break;
        llama_pos pos = position++;
        llama_batch_ext_set_pos(batch, idx, &pos);
        llama_batch_ext_set_output_logits(batch, idx, true);
        result = llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        llama_batch_ext_clear(batch);
        if (result != 0) break;
    }

    llama_sampler_free(sampler);
    llama_batch_ext_free(batch);
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_aurora_ai_NativeLlama_release(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    release_locked();
}
