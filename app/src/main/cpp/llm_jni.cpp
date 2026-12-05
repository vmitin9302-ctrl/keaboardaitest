#include <jni.h>
#include <android/log.h>

#include <algorithm>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>

#include "llama.h"

namespace {

constexpr const char * TAG = "keaboardllm";
constexpr int kMaxContext = 4096;

struct Session {
    llama_model * model = nullptr;
    const llama_vocab * vocab = nullptr;
    int n_ctx = 2048;
    int n_threads = 4;
    std::mutex lock;
};

std::atomic<bool> g_cancel{false};

void logError(const char * message) {
    __android_log_print(ANDROID_LOG_ERROR, TAG, "%s", message);
}

// UTF-16 -> UTF-8, включая суррогатные пары.
std::string utf16ToUtf8(const jchar * data, jsize length) {
    std::string out;
    out.reserve(static_cast<size_t>(length));
    for (jsize i = 0; i < length; ++i) {
        uint32_t cp = data[i];
        if (cp >= 0xD800 && cp <= 0xDBFF && i + 1 < length) {
            const uint32_t low = data[i + 1];
            if (low >= 0xDC00 && low <= 0xDFFF) {
                cp = 0x10000 + ((cp - 0xD800) << 10) + (low - 0xDC00);
                ++i;
            }
        }
        if (cp < 0x80) {
            out.push_back(static_cast<char>(cp));
        } else if (cp < 0x800) {
            out.push_back(static_cast<char>(0xC0 | (cp >> 6)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else if (cp < 0x10000) {
            out.push_back(static_cast<char>(0xE0 | (cp >> 12)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        } else {
            out.push_back(static_cast<char>(0xF0 | (cp >> 18)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 12) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | ((cp >> 6) & 0x3F)));
            out.push_back(static_cast<char>(0x80 | (cp & 0x3F)));
        }
    }
    return out;
}

std::string jstringToUtf8(JNIEnv * env, jstring value) {
    if (value == nullptr) return std::string();
    const jsize length = env->GetStringLength(value);
    const jchar * chars = env->GetStringChars(value, nullptr);
    std::string result = chars == nullptr
        ? std::string()
        : utf16ToUtf8(chars, length);
    if (chars != nullptr) env->ReleaseStringChars(value, chars);
    return result;
}

// UTF-8 -> Java String через UTF-16 (NewStringUTF принимает только BMP).
jstring utf8ToJString(JNIEnv * env, const std::string & text) {
    std::vector<jchar> units;
    units.reserve(text.size());
    size_t i = 0;
    while (i < text.size()) {
        const unsigned char lead = static_cast<unsigned char>(text[i]);
        uint32_t cp = 0xFFFD;
        size_t size = 1;
        if (lead < 0x80) {
            cp = lead;
        } else if ((lead & 0xE0) == 0xC0 && i + 1 < text.size()) {
            cp = ((lead & 0x1F) << 6) | (static_cast<unsigned char>(text[i + 1]) & 0x3F);
            size = 2;
        } else if ((lead & 0xF0) == 0xE0 && i + 2 < text.size()) {
            cp = ((lead & 0x0F) << 12)
                | ((static_cast<unsigned char>(text[i + 1]) & 0x3F) << 6)
                | (static_cast<unsigned char>(text[i + 2]) & 0x3F);
            size = 3;
        } else if ((lead & 0xF8) == 0xF0 && i + 3 < text.size()) {
            cp = ((lead & 0x07) << 18)
                | ((static_cast<unsigned char>(text[i + 1]) & 0x3F) << 12)
                | ((static_cast<unsigned char>(text[i + 2]) & 0x3F) << 6)
                | (static_cast<unsigned char>(text[i + 3]) & 0x3F);
            size = 4;
        }
        i += size;
        if (cp <= 0xFFFF) {
            units.push_back(static_cast<jchar>(cp));
        } else {
            cp -= 0x10000;
            units.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            units.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        }
    }
    return env->NewString(units.data(), static_cast<jsize>(units.size()));
}

// Отдаём только целые UTF-8 последовательности: токен может разрезать символ.
size_t completeUtf8Prefix(const std::string & text) {
    if (text.empty()) return 0;
    size_t continuation = 0;
    size_t index = text.size();
    while (index > 0 && continuation < 3) {
        const unsigned char c = static_cast<unsigned char>(text[index - 1]);
        if ((c & 0xC0) == 0x80) {
            --index;
            ++continuation;
            continue;
        }
        int needed = 0;
        if ((c & 0x80) == 0x00) needed = 1;
        else if ((c & 0xE0) == 0xC0) needed = 2;
        else if ((c & 0xF0) == 0xE0) needed = 3;
        else if ((c & 0xF8) == 0xF0) needed = 4;
        else return text.size();
        const size_t available = text.size() - (index - 1);
        return available >= static_cast<size_t>(needed) ? text.size() : index - 1;
    }
    return text.size();
}

void emitPiece(JNIEnv * env, jobject sink, jmethodID emit, const std::string & text) {
    if (text.empty() || emit == nullptr) return;
    jstring message = utf8ToJString(env, text);
    env->CallVoidMethod(sink, emit, message);
    env->DeleteLocalRef(message);
    if (env->ExceptionCheck()) {
        // Исключение в колбэке (например OOM) нельзя оставлять: следующая JNI-операция
        // превратит его в фатальную ошибку и убьёт процесс.
        env->ExceptionClear();
        g_cancel.store(true);
    }
}

}  // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_io_keaboard_ai_llm_local_LlamaBridge_nativeLoad(
        JNIEnv * env, jobject, jstring jpath, jint threads, jint n_ctx) {
    const std::string path = jstringToUtf8(env, jpath);
    if (path.empty()) return 0;

    llama_backend_init();

    llama_model_params model_params = llama_model_default_params();
    model_params.n_gpu_layers = 0;

    llama_model * model = llama_model_load_from_file(path.c_str(), model_params);
    if (model == nullptr) {
        logError("failed to load model");
        return 0;
    }

    auto * session = new Session();
    session->model = model;
    session->vocab = llama_model_get_vocab(model);
    session->n_threads = threads > 0 ? threads : 4;
    session->n_ctx = n_ctx > 0 ? n_ctx : 2048;
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT void JNICALL
Java_io_keaboard_ai_llm_local_LlamaBridge_nativeUnload(JNIEnv *, jobject, jlong handle) {
    auto * session = reinterpret_cast<Session *>(handle);
    if (session == nullptr) return;
    {
        std::lock_guard<std::mutex> guard(session->lock);
        if (session->model != nullptr) llama_model_free(session->model);
        session->model = nullptr;
        session->vocab = nullptr;
    }
    delete session;
}

extern "C" JNIEXPORT void JNICALL
Java_io_keaboard_ai_llm_local_LlamaBridge_nativeCancel(JNIEnv *, jobject) {
    g_cancel.store(true);
}

extern "C" JNIEXPORT void JNICALL
Java_io_keaboard_ai_llm_local_LlamaBridge_nativeGenerate(
        JNIEnv * env, jobject, jlong handle, jstring jprompt, jint max_tokens, jfloat temperature, jobject sink) {
    auto * session = reinterpret_cast<Session *>(handle);
    if (session == nullptr || session->model == nullptr) return;
    if (sink == nullptr) return;

    jclass sinkClass = env->GetObjectClass(sink);
    jmethodID emit = env->GetMethodID(sinkClass, "emit", "(Ljava/lang/String;)V");
    if (emit == nullptr) return;

    const std::string prompt = jstringToUtf8(env, jprompt);
    if (prompt.empty()) return;

    g_cancel.store(false);
    std::lock_guard<std::mutex> guard(session->lock);

    const llama_vocab * vocab = session->vocab;
    const int n_prompt = -llama_tokenize(vocab, prompt.c_str(), prompt.size(), nullptr, 0, true, true);
    if (n_prompt <= 0) {
        logError("failed to tokenize prompt");
        return;
    }

    std::vector<llama_token> tokens(static_cast<size_t>(n_prompt));
    if (llama_tokenize(vocab, prompt.c_str(), prompt.size(), tokens.data(), n_prompt, true, true) < 0) {
        logError("failed to fill tokens");
        return;
    }

    int requested = std::max(static_cast<int>(max_tokens), 1);
    const int max_context = std::min(
        session->n_ctx > 0 ? session->n_ctx : kMaxContext,
        kMaxContext);

    int budget = max_context - requested - 16;
    if (budget < 32) {
        // n_ctx = 1024 и max_tokens = 1024: урезаем генерацию, иначе KV-кэш
        // переполнится на последних токенах и llama_decode вернёт ошибку.
        budget = 32;
        requested = std::max(1, max_context - budget - 16);
    }
    if (n_prompt > budget) {
        // Слишком длинный промпт: оставляем хвост, иначе KV-кэш съест память процесса.
        tokens.erase(tokens.begin(), tokens.end() - budget);
    }
    const int prompt_tokens = static_cast<int>(tokens.size());

    llama_context_params context_params = llama_context_default_params();
    context_params.n_ctx = static_cast<uint32_t>(
        std::max(1024, std::min(max_context, prompt_tokens + requested + 16)));
    context_params.n_batch = static_cast<uint32_t>(std::max(prompt_tokens, 64));
    context_params.n_threads = session->n_threads;
    context_params.n_threads_batch = session->n_threads;

    llama_context * ctx = llama_init_from_model(session->model, context_params);
    if (ctx == nullptr) {
        logError("failed to create context");
        return;
    }

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    const float safe_temperature = std::clamp(static_cast<float>(temperature), 0.05f, 1.5f);
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(safe_temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    llama_batch_ext * batch = llama_batch_ext_init(ctx);

    llama_batch_ext_clear(batch);
    for (int i = 0; i < prompt_tokens; ++i) {
        const int32_t index = llama_batch_ext_add_token(batch, 0, tokens[i]);
        const llama_pos position = static_cast<llama_pos>(i);
        llama_batch_ext_set_pos(batch, index, &position);
    }
    llama_batch_ext_set_output_logits(batch, prompt_tokens - 1, true);

    if (llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) {
        logError("failed to eval prompt");
        llama_batch_ext_free(batch);
        llama_sampler_free(sampler);
        llama_free(ctx);
        return;
    }

    llama_pos position = static_cast<llama_pos>(prompt_tokens);
    std::string pending;

    for (int generated = 0; generated < requested && !g_cancel.load(); ++generated) {
        const llama_token next = llama_sampler_sample(sampler, ctx, -1);
        if (llama_vocab_is_eog(vocab, next)) break;

        char piece[512];
        const int piece_size = llama_token_to_piece(vocab, next, piece, sizeof(piece), 0, true);
        if (piece_size > 0) {
            pending.append(piece, static_cast<size_t>(piece_size));
            const size_t complete = completeUtf8Prefix(pending);
            if (complete > 0) {
                emitPiece(env, sink, emit, pending.substr(0, complete));
                pending.erase(0, complete);
            }
        }

        llama_batch_ext_clear(batch);
        const int32_t index = llama_batch_ext_add_token(batch, 0, next);
        const llama_pos next_position = position++;
        llama_batch_ext_set_pos(batch, index, &next_position);
        llama_batch_ext_set_output_logits(batch, index, true);

        if (llama_process(ctx, LLAMA_PROCESS_TYPE_DECODE, batch) != 0) break;
    }

    if (!pending.empty()) {
        emitPiece(env, sink, emit, pending);
    }

    llama_batch_ext_free(batch);
    llama_sampler_free(sampler);
    llama_free(ctx);
    env->DeleteLocalRef(sinkClass);
}
