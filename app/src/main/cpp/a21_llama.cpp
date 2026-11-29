// Pont JNI minimal entre A21 et llama.cpp : charger un modèle GGUF, compléter
// un prompt sous contrainte de grammaire, avec réutilisation du préfixe en cache.
// Aucune connexion réseau.
#include <jni.h>

#include <algorithm>
#include <mutex>
#include <stdexcept>
#include <string>
#include <vector>

#include "ggml-backend.h"
#include "llama.h"

namespace {

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    const llama_vocab * vocab = nullptr;
    std::vector<llama_token> cached;  // jetons actuellement présents dans le cache (séquence 0)
};

void quiet_log(ggml_log_level level, const char * text, void *) {
    (void) level;
    (void) text;  // journaux natifs coupés : rien n'est écrit ni envoyé
}

void throw_java(JNIEnv * env, const std::string & msg) {
    jclass cls = env->FindClass("java/lang/IllegalStateException");
    if (cls != nullptr) env->ThrowNew(cls, msg.c_str());
}

std::vector<llama_token> tokenize(const llama_vocab * vocab, const std::string & text) {
    int n = -llama_tokenize(vocab, text.data(), (int32_t) text.size(), nullptr, 0, true, true);
    if (n <= 0) throw std::runtime_error("tokenisation impossible");
    std::vector<llama_token> out(n);
    int got = llama_tokenize(vocab, text.data(), (int32_t) text.size(), out.data(), n, true, true);
    if (got < 0) throw std::runtime_error("tokenisation impossible");
    out.resize(got);
    return out;
}

std::string piece(const llama_vocab * vocab, llama_token t) {
    char buf[256];
    int n = llama_token_to_piece(vocab, t, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(-n, '\0');
        n = llama_token_to_piece(vocab, t, &big[0], (int32_t) big.size(), 0, false);
        return n > 0 ? big.substr(0, n) : std::string();
    }
    return std::string(buf, n);
}

void decode(Session * s, llama_token * tokens, int n) {
    const int n_batch = (int) llama_n_batch(s->ctx);
    for (int i = 0; i < n; i += n_batch) {
        int len = std::min(n_batch, n - i);
        if (llama_decode(s->ctx, llama_batch_get_one(tokens + i, len)) != 0) {
            throw std::runtime_error("échec du calcul (llama_decode)");
        }
    }
}

std::string complete(Session * s, const std::string & prompt, const std::string & grammar, int max_tokens) {
    std::vector<llama_token> tokens = tokenize(s->vocab, prompt);
    const int n_ctx = (int) llama_n_ctx(s->ctx);
    if ((int) tokens.size() + max_tokens >= n_ctx) throw std::runtime_error("demande trop longue pour le contexte");

    // Réutilise le plus long préfixe déjà calculé (instructions + catalogue).
    size_t keep = 0;
    while (keep < s->cached.size() && keep < tokens.size() && s->cached[keep] == tokens[keep]) keep++;
    if (keep == tokens.size() && keep > 0) keep--;  // il faut recalculer au moins un jeton pour avoir des logits
    llama_memory_t mem = llama_get_memory(s->ctx);
    if (!llama_memory_seq_rm(mem, 0, (llama_pos) keep, -1)) {
        llama_memory_clear(mem, true);
        keep = 0;
    }
    s->cached.assign(tokens.begin(), tokens.begin() + keep);
    try {
        decode(s, tokens.data() + keep, (int) (tokens.size() - keep));
    } catch (...) {
        llama_memory_clear(mem, true);
        s->cached.clear();
        throw;
    }
    s->cached = tokens;
    if (max_tokens <= 0) return std::string();

    llama_sampler * chain = llama_sampler_chain_init(llama_sampler_chain_default_params());
    if (!grammar.empty()) {
        llama_sampler * g = llama_sampler_init_grammar(s->vocab, grammar.c_str(), "root");
        if (g == nullptr) {
            llama_sampler_free(chain);
            throw std::runtime_error("grammaire invalide");
        }
        llama_sampler_chain_add(chain, g);
    }
    llama_sampler_chain_add(chain, llama_sampler_init_greedy());

    std::string out;
    try {
        for (int i = 0; i < max_tokens; i++) {
            llama_token t = llama_sampler_sample(chain, s->ctx, -1);
            if (llama_vocab_is_eog(s->vocab, t)) break;
            out += piece(s->vocab, t);
            if ((int) s->cached.size() + 1 >= n_ctx) break;
            decode(s, &t, 1);
            s->cached.push_back(t);
        }
    } catch (...) {
        llama_sampler_free(chain);
        llama_memory_clear(mem, true);
        s->cached.clear();
        throw;
    }
    llama_sampler_free(chain);
    return out;
}

std::string from_java(JNIEnv * env, jstring s) {
    if (s == nullptr) return std::string();
    const char * c = env->GetStringUTFChars(s, nullptr);
    std::string out(c);
    env->ReleaseStringUTFChars(s, c);
    return out;
}

}  // namespace

extern "C" {

JNIEXPORT void JNICALL
Java_fr_a21assistant_engine_LocalLlamaModel_nativeInit(JNIEnv * env, jclass, jstring lib_dir) {
    static std::once_flag once;
    std::string dir = from_java(env, lib_dir);
    std::call_once(once, [&dir]() {
        llama_log_set(quiet_log, nullptr);
        if (dir.empty()) ggml_backend_load_all();
        else ggml_backend_load_all_from_path(dir.c_str());
        llama_backend_init();
    });
}

JNIEXPORT jlong JNICALL
Java_fr_a21assistant_engine_LocalLlamaModel_nativeLoad(JNIEnv * env, jclass, jstring path, jint n_ctx, jint n_threads) {
    std::string p = from_java(env, path);
    llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = 0;
    llama_model * model = llama_model_load_from_file(p.c_str(), mp);
    if (model == nullptr) {
        throw_java(env, "fichier de modèle illisible ou incompatible");
        return 0;
    }
    llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) n_ctx;
    cp.n_batch = 256;
    cp.n_ubatch = 256;
    cp.n_threads = n_threads;
    cp.n_threads_batch = n_threads;
    cp.no_perf = true;
    llama_context * ctx = llama_init_from_model(model, cp);
    if (ctx == nullptr) {
        llama_model_free(model);
        throw_java(env, "mémoire insuffisante pour ce modèle");
        return 0;
    }
    auto * s = new Session();
    s->model = model;
    s->ctx = ctx;
    s->vocab = llama_model_get_vocab(model);
    return reinterpret_cast<jlong>(s);
}

JNIEXPORT jbyteArray JNICALL
Java_fr_a21assistant_engine_LocalLlamaModel_nativeComplete(JNIEnv * env, jclass, jlong handle, jbyteArray prompt,
                                                          jstring grammar, jint max_tokens) {
    auto * s = reinterpret_cast<Session *>(handle);
    if (s == nullptr) {
        throw_java(env, "modèle fermé");
        return nullptr;
    }
    jsize len = env->GetArrayLength(prompt);
    std::string text(len, '\0');
    env->GetByteArrayRegion(prompt, 0, len, reinterpret_cast<jbyte *>(&text[0]));
    std::string out;
    try {
        out = complete(s, text, from_java(env, grammar), max_tokens);
    } catch (const std::exception & e) {
        throw_java(env, e.what());
        return nullptr;
    }
    jbyteArray result = env->NewByteArray((jsize) out.size());
    env->SetByteArrayRegion(result, 0, (jsize) out.size(), reinterpret_cast<const jbyte *>(out.data()));
    return result;
}

JNIEXPORT void JNICALL
Java_fr_a21assistant_engine_LocalLlamaModel_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto * s = reinterpret_cast<Session *>(handle);
    if (s == nullptr) return;
    llama_free(s->ctx);
    llama_model_free(s->model);
    delete s;
}

}  // extern "C"
