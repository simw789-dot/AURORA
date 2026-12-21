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
static std::string g_model_path;

static void release_locked() {
    if (g_ctx) { llama_free(g_ctx); g_ctx = nullptr; }
    if (g_model) { llama_model_free(g_model); g_model = nullptr; }
    g_vocab = nullptr;
    g_model_path.clear();
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_aurora_ai_NativeLlama_loadModel(JNIEnv * env, jobject, jstring path) {
    std::lock_guard<std::mutex> lock(g_mutex);
    const char * model_path = env->GetStringUTFChars(path, nullptr);
    if (!model_path) return JNI_FALSE;
    const std::string requested_path(model_path);
    if (g_model && g_ctx && g_vocab && g_model_path == requested_path) {
        env->ReleaseStringUTFChars(path, model_path);
        return JNI_TRUE;
    }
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
    // llama_process() re-evaluates the full sequence, so the batch must hold
    // the bounded prompt plus generated tokens.
    ctx_params.n_batch = 2048;
    ctx_params.n_ubatch = 512;
    g_ctx = llama_init_from_model(g_model, ctx_params);
    if (!g_ctx) {
        LOGE("llama_init_from_model failed");
        release_locked();
        return JNI_FALSE;
    }
    llama_set_n_threads(g_ctx, 4, 4);
    g_vocab = llama_model_get_vocab(g_model);
    if (!g_vocab) { release_locked(); return JNI_FALSE; }
    g_model_path = requested_path;
    return JNI_TRUE;
}

static bool process_full_sequence(llama_context * ctx, llama_batch_ext * batch,
                                   const std::vector<llama_token> & tokens) {
    // This fallback deliberately re-evaluates the complete prefix on each step.
    // Clear KV/memory first; otherwise positions 0..N would be inserted twice.
    llama_memory_clear(llama_get_memory(ctx), true);
    llama_batch_ext_clear(batch);
    for (size_t i = 0; i < tokens.size(); ++i) {
        const int32_t idx = llama_batch_ext_add_token(batch, 0, tokens[i]);
        if (idx < 0) return false;
        const llama_pos pos = static_cast<llama_pos>(i);
        if (!llama_batch_ext_set_pos(batch, idx, &pos)) return false;
        if (!llama_batch_ext_set_output_logits(batch, idx, i + 1 == tokens.size())) return false;
    }
    return llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) == 0;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aurora_ai_NativeLlama_generate(JNIEnv * env, jobject, jstring input, jint max_tokens) {
    std::lock_guard<std::mutex> lock(g_mutex);
    if (!g_model || !g_ctx || !g_vocab) return env->NewStringUTF("النموذج المحلي غير محمّل.");

    const char * raw = env->GetStringUTFChars(input, nullptr);
    if (!raw) return env->NewStringUTF("");
    std::string user(raw);
    env->ReleaseStringUTFChars(input, raw);

    const char * system_text =
        "أنت AURORA، مساعد عربي واضح ودقيق. أجب عن سؤال المستخدم مباشرة وبأسلوب طبيعي وسليم. "
        "استخدم كلمات بسيطة وجملاً مكتملة وترتيباً لغوياً صحيحاً. لا تكرر السؤال ولا تضف مقدمة طويلة. "
        "إذا كان السؤال تحية فرد بتحية قصيرة. إذا سئلت عن اسمك فقل إن اسمك AURORA. "
        "عند وجود معلومات بحث، لخّص أهم الحقائق فقط ولا تنسخ المقتطفات. "
        "إذا لم تعرف، قل ذلك بوضوح ولا تخترع. لا تستخدم الإنترنت بنفسك.";
    llama_chat_message messages[] = {
        {"system", system_text},
        {"user", user.c_str()}
    };
    const char * chat_template = llama_model_chat_template(g_model, nullptr);
    std::string prompt;
    if (chat_template) {
        const int32_t prompt_size = llama_chat_apply_template(
            chat_template, messages, 2, true, nullptr, 0);
        if (prompt_size > 0 && prompt_size < 12000) {
            std::vector<char> formatted(static_cast<size_t>(prompt_size) + 1);
            const int32_t written = llama_chat_apply_template(
                chat_template, messages, 2, true, formatted.data(),
                static_cast<int32_t>(formatted.size()));
            if (written > 0 && written <= prompt_size) {
                prompt.assign(formatted.data(), static_cast<size_t>(written));
            }
        }
    }
    if (prompt.empty()) {
        prompt =
            "<|im_start|>system\n" + std::string(system_text) +
            " /no_think<|im_end|>\n<|im_start|>user\n" + user +
            "\n/no_think<|im_end|>\n<|im_start|>assistant\n";
    }

    llama_memory_clear(llama_get_memory(g_ctx), true);
    const int32_t needed = -llama_tokenize(g_vocab, prompt.c_str(),
        static_cast<int32_t>(prompt.size()), nullptr, 0, true, true);
    if (needed <= 0 || needed > 1700)
        return env->NewStringUTF("السياق طويل جداً بالنسبة إلى مساحة النموذج الحالية. اختصر المحادثة أو السؤال.");

    std::vector<llama_token> tokens(static_cast<size_t>(needed));
    const int32_t count = llama_tokenize(g_vocab, prompt.c_str(),
        static_cast<int32_t>(prompt.size()), tokens.data(), needed, true, true);
    if (count <= 0) return env->NewStringUTF("تعذر تحويل السؤال إلى رموز للنموذج.");
    tokens.resize(static_cast<size_t>(count));

    llama_batch_ext * batch = llama_batch_ext_init(g_ctx);
    if (!batch) return env->NewStringUTF("تعذر إنشاء دفعة الاستدلال.");
    if (!process_full_sequence(g_ctx, batch, tokens)) {
        llama_batch_ext_free(batch);
        return env->NewStringUTF("فشلت معالجة سياق السؤال داخل النموذج.");
    }

    llama_sampler_chain_params sampler_params = llama_sampler_chain_default_params();
    llama_sampler * sampler = llama_sampler_chain_init(sampler_params);
    if (!sampler) {
        llama_batch_ext_free(batch);
        return env->NewStringUTF("تعذر تهيئة مولّد الرموز.");
    }
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.35f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    std::string output;
    const int32_t limit = std::max(1, std::min(static_cast<int32_t>(max_tokens), 512));
    char piece[256];
    for (int32_t i = 0; i < limit; ++i) {
        const llama_token token = llama_sampler_sample(sampler, g_ctx, -1);
        if (llama_vocab_is_eog(g_vocab, token)) break;
        const int32_t n = llama_token_to_piece(g_vocab, token, piece, sizeof(piece), 0, false);
        if (n > 0) output.append(piece, static_cast<size_t>(n));
        tokens.push_back(token);
        if (tokens.size() >= 2048) break;
        // llama_process() does not retain a KV cache: re-evaluate the full
        // bounded sequence so each generated token conditions on prior tokens.
        if (!process_full_sequence(g_ctx, batch, tokens)) {
            LOGE("llama_process failed during token generation");
            break;
        }
    }
    llama_sampler_free(sampler);
    llama_batch_ext_free(batch);
    if (output.empty()) {
        LOGE("Generation ended without text; check model prompt/template and sampled EOS.");
        return env->NewStringUTF("النموذج أنهى التوليد دون إنتاج نص. هذا خلل في التوليد المحلي، وليس في صياغة سؤالك.");
    }
    return env->NewStringUTF(output.c_str());
}

extern "C" JNIEXPORT void JNICALL
Java_com_aurora_ai_NativeLlama_release(JNIEnv *, jobject) {
    std::lock_guard<std::mutex> lock(g_mutex);
    release_locked();
}
