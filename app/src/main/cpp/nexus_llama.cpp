// Implementation of the small C API around llama.cpp. No exceptions cross this boundary.
#include "nexus_llama.h"
#include "llama.h"

#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

static thread_local std::string g_last_error;
static thread_local std::string g_last_log;

static void capture_log(enum ggml_log_level level, const char * text, void * /*user_data*/) {
    if (level == GGML_LOG_LEVEL_ERROR && text != nullptr) {
        g_last_log += text;
        if (g_last_log.size() > 500) g_last_log.erase(0, g_last_log.size() - 500);
    }
}

static std::string trimmed_log() {
    std::string s = g_last_log;
    while (!s.empty() && (s.back() == '\n' || s.back() == '\r' || s.back() == ' ')) s.pop_back();
    while (!s.empty() && (s.front() == '\n' || s.front() == '\r' || s.front() == ' ')) s.erase(s.begin());
    return s;
}

static void set_error(char * err, int32_t err_len, const std::string & msg) {
    g_last_error = msg;
    if (err != nullptr && err_len > 0) {
        std::snprintf(err, static_cast<size_t>(err_len), "%s", msg.c_str());
    }
}

struct nexus_model {
    llama_model * model = nullptr;
    const llama_vocab * vocab = nullptr;
};

struct nexus_context {
    nexus_model * owner = nullptr;
    llama_context * ctx = nullptr;
    llama_batch_ext * batch = nullptr;
    const llama_vocab * vocab = nullptr;
    int32_t n_ctx = 0;
    int32_t n_batch = 0;
    int32_t n_past = 0;                 // next KV position to write
    std::vector<llama_token> pending;   // prompt tokens that are not evaluated yet
    size_t pending_pos = 0;
    bool has_last = false;              // a sampled token waits to be evaluated
    llama_token last = 0;
    llama_pos last_pos = 0;
    std::atomic<bool> cancel{false};
};

static bool abort_callback(void * data) {
    auto * c = static_cast<nexus_context *>(data);
    return c != nullptr && c->cancel.load();
}

static bool read_file_header(const char * path, uint64_t * size_out) {
    FILE * f = std::fopen(path, "rb");
    if (f == nullptr) return false;
    std::fseek(f, 0, SEEK_END);
    long size = std::ftell(f);
    std::fclose(f);
    if (size_out != nullptr) *size_out = size > 0 ? static_cast<uint64_t>(size) : 0;
    return size > 0;
}

extern "C" {

nexus_model * nexus_load_model(const char * path, char * err, int32_t err_len) {
    if (path == nullptr || path[0] == '\0') {
        set_error(err, err_len, "Model path is empty.");
        return nullptr;
    }
    uint64_t file_size = 0;
    if (!read_file_header(path, &file_size)) {
        set_error(err, err_len, "Model file not found or empty.");
        return nullptr;
    }

    g_last_log.clear();
    llama_log_set(capture_log, nullptr);
    llama_backend_init();

    llama_model_params params = llama_model_default_params();
    params.n_gpu_layers = 0;
    llama_model * raw = llama_model_load_from_file(path, params);
    if (raw == nullptr) {
        const std::string detail = trimmed_log();
        if (!detail.empty()) {
            set_error(err, err_len, "Could not load the model file. " + detail);
        } else {
            set_error(err, err_len, "Could not load model. The file may be damaged or not a GGUF model.");
        }
        return nullptr;
    }
    const llama_vocab * vocab = llama_model_get_vocab(raw);
    if (vocab == nullptr) {
        llama_model_free(raw);
        set_error(err, err_len, "Model has no vocabulary.");
        return nullptr;
    }

    auto * m = new nexus_model();
    m->model = raw;
    m->vocab = vocab;
    set_error(err, err_len, "");
    return m;
}

void nexus_free_model(nexus_model * model) {
    if (model == nullptr) return;
    if (model->model != nullptr) {
        llama_model_free(model->model);
    }
    delete model;
}

nexus_context * nexus_create_context(nexus_model * model, int32_t n_ctx, int32_t n_threads,
                                     char * err, int32_t err_len) {
    if (model == nullptr || model->model == nullptr) {
        set_error(err, err_len, "Model is not loaded.");
        return nullptr;
    }
    if (n_ctx < 256) n_ctx = 256;
    if (n_ctx > 32768) n_ctx = 32768;
    if (n_threads < 1) n_threads = 1;
    if (n_threads > 8) n_threads = 8;

    llama_context_params params = llama_context_default_params();
    params.n_ctx = static_cast<uint32_t>(n_ctx);
    params.n_batch = static_cast<uint32_t>(std::min(n_ctx, 512));
    params.n_ubatch = static_cast<uint32_t>(std::min(n_ctx, 512));
    params.n_threads = n_threads;
    params.n_threads_batch = n_threads;
    params.n_seq_max = 1;

    llama_context * raw = llama_init_from_model(model->model, params);
    if (raw == nullptr) {
        set_error(err, err_len, "Could not create the model context. Not enough memory?");
        return nullptr;
    }
    auto * c = new nexus_context();
    c->owner = model;
    c->ctx = raw;
    c->vocab = model->vocab;
    c->n_ctx = n_ctx;
    c->n_batch = static_cast<int32_t>(params.n_batch);
    c->batch = llama_batch_ext_init(raw);
    if (c->batch == nullptr) {
        llama_free(raw);
        delete c;
        set_error(err, err_len, "Could not allocate the token batch.");
        return nullptr;
    }
    llama_set_abort_callback(raw, abort_callback, c);
    set_error(err, err_len, "");
    return c;
}

void nexus_free_context(nexus_context * ctx) {
    if (ctx == nullptr) return;
    if (ctx->batch != nullptr) llama_batch_ext_free(ctx->batch);
    if (ctx->ctx != nullptr) llama_free(ctx->ctx);
    delete ctx;
}

void nexus_reset(nexus_context * ctx) {
    if (ctx == nullptr || ctx->ctx == nullptr) return;
    ctx->cancel.store(false);
    llama_memory_clear(llama_get_memory(ctx->ctx), true);
    ctx->pending.clear();
    ctx->pending_pos = 0;
    ctx->n_past = 0;
    ctx->has_last = false;
}

void nexus_cancel(nexus_context * ctx) {
    if (ctx == nullptr) return;
    ctx->cancel.store(true);
}

int32_t nexus_tokenize(const nexus_model * model, const char * text, int32_t text_len,
                       int32_t add_special, int32_t * out, int32_t out_len) {
    if (model == nullptr || model->vocab == nullptr || text == nullptr || text_len < 0) {
        set_error(nullptr, 0, "Invalid tokenize arguments.");
        return -1;
    }
    const int32_t needed = -llama_tokenize(model->vocab, text, text_len, nullptr, 0, add_special != 0, true);
    if (needed <= 0) return 0;
    // A null out buffer (or a too small one) only reports the needed size as a negative value.
    if (out == nullptr || out_len < needed) return -needed;
    const int32_t written = llama_tokenize(model->vocab, text, text_len, out, out_len, add_special != 0, true);
    return written < 0 ? -needed : written;
}

int32_t nexus_set_prompt(nexus_context * ctx, const int32_t * tokens, int32_t n_tokens) {
    if (ctx == nullptr || ctx->ctx == nullptr || tokens == nullptr) {
        set_error(nullptr, 0, "Invalid prompt arguments.");
        return NEXUS_TOKEN_ERR_ARG;
    }
    if (n_tokens <= 0) {
        set_error(nullptr, 0, "Prompt is empty.");
        return NEXUS_TOKEN_ERR_ARG;
    }
    nexus_reset(ctx);

    int32_t start = 0;
    if (n_tokens > ctx->n_ctx) start = n_tokens - ctx->n_ctx;  // keep the newest tokens
    ctx->pending.assign(tokens + start, tokens + n_tokens);
    ctx->pending_pos = 0;
    return static_cast<int32_t>(ctx->pending.size());
}

int32_t nexus_next_token(nexus_context * ctx, float temperature, float top_p, int32_t top_k, uint32_t seed) {
    if (ctx == nullptr || ctx->ctx == nullptr || ctx->batch == nullptr) {
        return NEXUS_TOKEN_ERR_ARG;
    }
    if (ctx->cancel.load()) {
        return NEXUS_TOKEN_ERR_DECODE;
    }
    if (ctx->pending.empty() && !ctx->has_last) {
        return NEXUS_TOKEN_ERR_ARG;
    }

    // Evaluate queued work until logits for the most recent token are available.
    while (true) {
        if (ctx->n_past >= ctx->n_ctx) {
            return NEXUS_TOKEN_ERR_CONTEXT_FULL;
        }
        llama_batch_ext_clear(ctx->batch);

        if (ctx->pending_pos < ctx->pending.size()) {
            const int32_t room = ctx->n_ctx - ctx->n_past;
            const int32_t remaining = static_cast<int32_t>(ctx->pending.size() - ctx->pending_pos);
            const int32_t chunk = std::min({remaining, ctx->n_batch, room});
            if (chunk <= 0) return NEXUS_TOKEN_ERR_CONTEXT_FULL;

            for (int32_t i = 0; i < chunk; ++i) {
                const int32_t idx = llama_batch_ext_add_token(ctx->batch, 0, ctx->pending[ctx->pending_pos + i]);
                if (idx < 0) return NEXUS_TOKEN_ERR_DECODE;
                const llama_pos pos = ctx->n_past + i;
                if (!llama_batch_ext_set_pos(ctx->batch, idx, &pos)) return NEXUS_TOKEN_ERR_DECODE;
            }
            llama_batch_ext_set_output_logits(ctx->batch, chunk - 1, true);

            if (llama_process(ctx->ctx, LLAMA_PROCESS_TYPE_DECODE, ctx->batch) != 0) {
                return NEXUS_TOKEN_ERR_DECODE;
            }
            ctx->n_past += chunk;
            ctx->pending_pos += static_cast<size_t>(chunk);
            if (ctx->pending_pos >= ctx->pending.size()) {
                ctx->pending.clear();
                ctx->pending_pos = 0;
                break;  // logits of the last prompt token are ready
            }
            continue;
        }

        // No prompt tokens left: evaluate the token that was sampled last.
        const int32_t idx = llama_batch_ext_add_token(ctx->batch, 0, ctx->last);
        if (idx < 0) return NEXUS_TOKEN_ERR_DECODE;
        const llama_pos pos = ctx->last_pos;
        if (!llama_batch_ext_set_pos(ctx->batch, idx, &pos)) return NEXUS_TOKEN_ERR_DECODE;
        llama_batch_ext_set_output_logits(ctx->batch, 0, true);
        if (llama_process(ctx->ctx, LLAMA_PROCESS_TYPE_DECODE, ctx->batch) != 0) {
            return NEXUS_TOKEN_ERR_DECODE;
        }
        ctx->n_past += 1;
        ctx->has_last = false;
        break;
    }

    // Sample the next token.
    llama_sampler_chain_params sparams = llama_sampler_chain_default_params();
    sparams.no_perf = true;
    llama_sampler * chain = llama_sampler_chain_init(sparams);
    if (chain == nullptr) return NEXUS_TOKEN_ERR_DECODE;

    if (temperature <= 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(chain, llama_sampler_init_top_k(top_k > 0 ? top_k : 40));
        const float p = (top_p > 0.0f && top_p <= 1.0f) ? top_p : 0.95f;
        llama_sampler_chain_add(chain, llama_sampler_init_top_p(p, 1));
        llama_sampler_chain_add(chain, llama_sampler_init_temp(temperature));
        llama_sampler_chain_add(chain, llama_sampler_init_dist(seed));
    }
    const llama_token sampled = llama_sampler_sample(chain, ctx->ctx, -1);
    llama_sampler_free(chain);
    if (sampled < 0) return NEXUS_TOKEN_ERR_DECODE;

    ctx->last = sampled;
    ctx->last_pos = ctx->n_past;
    ctx->has_last = true;
    return static_cast<int32_t>(sampled);
}

int32_t nexus_is_eog(const nexus_model * model, int32_t token) {
    if (model == nullptr || model->vocab == nullptr) return 0;
    return llama_vocab_is_eog(model->vocab, static_cast<llama_token>(token)) ? 1 : 0;
}

int32_t nexus_token_to_bytes(const nexus_model * model, int32_t token, char * buf, int32_t buf_len) {
    if (model == nullptr || model->vocab == nullptr || buf == nullptr || buf_len <= 0) return -1;
    return llama_token_to_piece(model->vocab, static_cast<llama_token>(token), buf, buf_len, 0, false);
}

int32_t nexus_format_chat(const nexus_model * model, const char * const * roles, const char * const * contents,
                          int32_t n_messages, char * out, int32_t out_len) {
    if (model == nullptr || model->model == nullptr || roles == nullptr || contents == nullptr || n_messages <= 0) {
        return -1;
    }
    const char * tmpl = llama_model_chat_template(model->model, nullptr);
    if (tmpl == nullptr || tmpl[0] == '\0') {
        return -1;
    }
    std::vector<llama_chat_message> msgs(static_cast<size_t>(n_messages));
    for (int32_t i = 0; i < n_messages; ++i) {
        msgs[static_cast<size_t>(i)].role = roles[i];
        msgs[static_cast<size_t>(i)].content = contents[i];
    }
    const int32_t needed = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, nullptr, 0);
    if (needed < 0) return -1;
    if (out == nullptr) return needed;
    if (needed > out_len) return -needed;
    const int32_t written = llama_chat_apply_template(tmpl, msgs.data(), msgs.size(), true, out, out_len);
    return written < 0 ? -1 : written;
}

} // extern "C"
