// ZMF MindCraft — on-device inference shim over llama.cpp.
//
// One model and one context per handle. The engine's InferenceScheduler
// serialises requests, so a handle never runs two completions at once.
// The KV cache is cleared per request: prompts are short, independent
// agent decisions, which keeps memory use flat with five agents.

#include "zmf_llm.h"
#if __has_include(<llama/llama.h>)
#include <llama/llama.h>   // llama.xcframework (iOS app)
#else
#include "llama.h"         // plain include path (host tests)
#endif

#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

struct zmf_llm {
    struct llama_model *   model;
    struct llama_context * ctx;
    const struct llama_vocab * vocab;
    struct llama_batch_ext * batch;
    int32_t n_batch;
    atomic_bool cancel;
};

static atomic_int g_backend_refs = 0;

static void quiet_log(enum ggml_log_level level, const char * text, void * user) {
    (void) user;
    if (level == GGML_LOG_LEVEL_ERROR) fputs(text, stderr);
}

static bool abort_cb(void * data) {
    struct zmf_llm * llm = (struct zmf_llm *) data;
    return atomic_load(&llm->cancel);
}

static void set_err(char * err, int32_t len, const char * msg) {
    if (err && len > 0) snprintf(err, (size_t) len, "%s", msg);
}

zmf_llm_load_params zmf_llm_default_load_params(void) {
    zmf_llm_load_params p;
    p.n_ctx = 4096;
    p.n_batch = 512;
    p.n_threads = 4;
    p.n_gpu_layers = -1;
    p.use_mmap = true;
    return p;
}

zmf_llm * zmf_llm_load(const char * path, zmf_llm_load_params params, char * err, int32_t err_len) {
    if (!path || !*path) { set_err(err, err_len, "no model path"); return NULL; }
    if (atomic_fetch_add(&g_backend_refs, 1) == 0) {
        llama_log_set(quiet_log, NULL);
        llama_backend_init();
    }

    struct llama_model_params mp = llama_model_default_params();
    mp.n_gpu_layers = params.n_gpu_layers;
    mp.load_mode = params.use_mmap ? LLAMA_LOAD_MODE_MMAP : LLAMA_LOAD_MODE_NONE;
    struct llama_model * model = llama_model_load_from_file(path, mp);
    if (!model) {
        set_err(err, err_len, "llama.cpp could not load the GGUF file (unsupported architecture, corrupt file or not enough memory)");
        goto fail_backend;
    }

    struct llama_context_params cp = llama_context_default_params();
    cp.n_ctx = (uint32_t) (params.n_ctx > 0 ? params.n_ctx : 4096);
    cp.n_batch = (uint32_t) (params.n_batch > 0 ? params.n_batch : 512);
    cp.n_ubatch = cp.n_batch;
    cp.n_threads = params.n_threads > 0 ? params.n_threads : 4;
    cp.n_threads_batch = cp.n_threads;
    cp.no_perf = true;

    struct zmf_llm * llm = (struct zmf_llm *) calloc(1, sizeof(struct zmf_llm));
    if (!llm) { llama_model_free(model); set_err(err, err_len, "out of memory"); goto fail_backend; }
    atomic_init(&llm->cancel, false);
    cp.abort_callback = abort_cb;
    cp.abort_callback_data = llm;

    struct llama_context * ctx = llama_init_from_model(model, cp);
    if (!ctx) {
        free(llm);
        llama_model_free(model);
        set_err(err, err_len, "could not create an inference context (try a smaller context size)");
        goto fail_backend;
    }
    llm->model = model;
    llm->ctx = ctx;
    llm->vocab = llama_model_get_vocab(model);
    llm->n_batch = (int32_t) llama_n_batch(ctx);
    llm->batch = llama_batch_ext_init(ctx);
    if (!llm->batch) {
        llama_free(ctx); llama_model_free(model); free(llm);
        set_err(err, err_len, "could not allocate batch");
        goto fail_backend;
    }
    return llm;

fail_backend:
    if (atomic_fetch_sub(&g_backend_refs, 1) == 1) llama_backend_free();
    return NULL;
}

void zmf_llm_free(zmf_llm * llm) {
    if (!llm) return;
    if (llm->batch) llama_batch_ext_free(llm->batch);
    if (llm->ctx) llama_free(llm->ctx);
    if (llm->model) llama_model_free(llm->model);
    free(llm);
    if (atomic_fetch_sub(&g_backend_refs, 1) == 1) llama_backend_free();
}

int32_t zmf_llm_describe(zmf_llm * llm, char * buf, int32_t len) {
    if (!llm || !buf || len <= 0) return 0;
    return llama_model_desc(llm->model, buf, (size_t) len);
}
uint64_t zmf_llm_size_bytes(zmf_llm * llm) { return llm ? llama_model_size(llm->model) : 0; }
uint64_t zmf_llm_n_params(zmf_llm * llm) { return llm ? llama_model_n_params(llm->model) : 0; }
int32_t  zmf_llm_n_ctx(zmf_llm * llm) { return llm ? (int32_t) llama_n_ctx(llm->ctx) : 0; }

void zmf_llm_cancel(zmf_llm * llm) { if (llm) atomic_store(&llm->cancel, true); }

// --- prompt formatting -------------------------------------------------------

static char * format_prompt(zmf_llm * llm, const zmf_llm_message * in, int32_t n) {
    struct llama_chat_message * msgs = (struct llama_chat_message *) calloc((size_t) n, sizeof *msgs);
    if (!msgs) return NULL;
    size_t total = 0;
    for (int32_t i = 0; i < n; i++) {
        msgs[i].role = in[i].role ? in[i].role : "user";
        msgs[i].content = in[i].content ? in[i].content : "";
        total += strlen(msgs[i].content) + strlen(msgs[i].role) + 32;
    }

    const char * tmpl = llama_model_chat_template(llm->model, NULL);
    size_t cap = total + 1024;
    char * buf = (char *) malloc(cap);
    if (!buf) { free(msgs); return NULL; }
    int32_t r = tmpl ? llama_chat_apply_template(tmpl, msgs, (size_t) n, true, buf, (int32_t) cap) : -1;
    if (r > (int32_t) cap) {
        char * bigger = (char *) realloc(buf, (size_t) r + 1);
        if (!bigger) { free(buf); free(msgs); return NULL; }
        buf = bigger; cap = (size_t) r + 1;
        r = llama_chat_apply_template(tmpl, msgs, (size_t) n, true, buf, (int32_t) cap);
    }
    if (r >= 0 && r < (int32_t) cap) { buf[r] = 0; free(msgs); return buf; }

    // Model ships no template llama.cpp recognises: fall back to ChatML.
    size_t len = 0;
    for (int32_t i = 0; i < n; i++) {
        int w = snprintf(buf + len, cap - len, "<|im_start|>%s\n%s<|im_end|>\n", msgs[i].role, msgs[i].content);
        if (w < 0 || (size_t) w >= cap - len) { free(buf); free(msgs); return NULL; }
        len += (size_t) w;
    }
    int w = snprintf(buf + len, cap - len, "<|im_start|>assistant\n");
    free(msgs);
    if (w < 0 || (size_t) w >= cap - len) { free(buf); return NULL; }
    return buf;
}

// --- generation ---------------------------------------------------------------

static int32_t decode_tokens(zmf_llm * llm, const llama_token * toks, int32_t n, int32_t pos0, bool want_last_logits) {
    for (int32_t off = 0; off < n; off += llm->n_batch) {
        int32_t chunk = n - off < llm->n_batch ? n - off : llm->n_batch;
        llama_batch_ext_clear(llm->batch);
        for (int32_t i = 0; i < chunk; i++) {
            int32_t idx = llama_batch_ext_add_token(llm->batch, 0, toks[off + i]);
            if (idx < 0) return -100 + idx;
            llama_pos p = pos0 + off + i;
            llama_batch_ext_set_pos(llm->batch, idx, &p);
        }
        if (want_last_logits && off + chunk == n) llama_batch_ext_set_output_logits(llm->batch, chunk - 1, true);
        int32_t rc = llama_process(llm->ctx, LLAMA_PROCESS_TYPE_DECODE, llm->batch);
        if (rc != 0) return rc;
    }
    return 0;
}

static double now_ms(void) { return (double) llama_time_us() / 1000.0; }

zmf_llm_result zmf_llm_complete(zmf_llm * llm, const zmf_llm_request * req) {
    zmf_llm_result res;
    memset(&res, 0, sizeof res);
    if (!llm || !req || !req->messages || req->n_messages <= 0) { res.status = -1; set_err(res.error, sizeof res.error, "bad request"); return res; }
    atomic_store(&llm->cancel, false);

    char * prompt = format_prompt(llm, req->messages, req->n_messages);
    if (!prompt) { res.status = -2; set_err(res.error, sizeof res.error, "prompt formatting failed"); return res; }

    int32_t plen = (int32_t) strlen(prompt);
    int32_t n_prompt = -llama_tokenize(llm->vocab, prompt, plen, NULL, 0, true, true);
    llama_token * toks = n_prompt > 0 ? (llama_token *) malloc(sizeof(llama_token) * (size_t) n_prompt) : NULL;
    if (!toks || llama_tokenize(llm->vocab, prompt, plen, toks, n_prompt, true, true) < 0) {
        free(prompt); free(toks);
        res.status = -3; set_err(res.error, sizeof res.error, "tokenization failed");
        return res;
    }
    free(prompt);
    res.prompt_tokens = n_prompt;

    int32_t n_ctx = (int32_t) llama_n_ctx(llm->ctx);
    int32_t max_new = req->max_tokens > 0 ? req->max_tokens : 256;
    if (n_prompt >= n_ctx - 8) {
        free(toks);
        res.status = 2; set_err(res.error, sizeof res.error, "prompt does not fit the context window");
        return res;
    }
    if (n_prompt + max_new > n_ctx) max_new = n_ctx - n_prompt;

    // Sampler chain: grammar first, so later stages only see legal tokens.
    struct llama_sampler_chain_params sp = llama_sampler_chain_default_params();
    sp.no_perf = true;
    struct llama_sampler * chain = llama_sampler_chain_init(sp);
    if (req->grammar && *req->grammar) {
        struct llama_sampler * g = llama_sampler_init_grammar(llm->vocab, req->grammar, "root");
        if (!g) {
            llama_sampler_free(chain); free(toks);
            res.status = -4; set_err(res.error, sizeof res.error, "grammar failed to parse");
            return res;
        }
        llama_sampler_chain_add(chain, g);
    }
    if (req->repeat_penalty > 0.0f && req->repeat_penalty != 1.0f)
        llama_sampler_chain_add(chain, llama_sampler_init_penalties(llama_vocab_n_tokens(llm->vocab), 64, req->repeat_penalty, 0.0f, 0.0f));
    if (req->temperature <= 0.0f) {
        llama_sampler_chain_add(chain, llama_sampler_init_greedy());
    } else {
        llama_sampler_chain_add(chain, llama_sampler_init_top_k(req->top_k > 0 ? req->top_k : 40));
        llama_sampler_chain_add(chain, llama_sampler_init_top_p(req->top_p > 0.0f ? req->top_p : 0.95f, 1));
        llama_sampler_chain_add(chain, llama_sampler_init_temp(req->temperature));
        llama_sampler_chain_add(chain, llama_sampler_init_dist(req->seed ? req->seed : LLAMA_DEFAULT_SEED));
    }

    llama_memory_clear(llama_get_memory(llm->ctx), true);

    double t0 = now_ms();
    int32_t rc = decode_tokens(llm, toks, n_prompt, 0, true);
    free(toks);
    res.prompt_ms = now_ms() - t0;
    if (rc != 0) {
        llama_sampler_free(chain);
        if (atomic_load(&llm->cancel)) { res.status = 1; set_err(res.error, sizeof res.error, "cancelled"); }
        else { res.status = -5; snprintf(res.error, sizeof res.error, "prompt decode failed (%d)", rc); }
        return res;
    }

    size_t cap = 1024, len = 0;
    char * out = (char *) malloc(cap);
    out[0] = 0;
    int32_t pos = n_prompt;
    double t1 = now_ms();
    for (int32_t i = 0; i < max_new; i++) {
        if (atomic_load(&llm->cancel)) { res.status = 1; set_err(res.error, sizeof res.error, "cancelled"); break; }
        llama_token tok = llama_sampler_sample(chain, llm->ctx, -1);
        if (llama_vocab_is_eog(llm->vocab, tok)) break;
        char piece[256];
        int32_t n = llama_token_to_piece(llm->vocab, tok, piece, sizeof piece, 0, false);
        if (n > 0) {
            if (len + (size_t) n + 1 > cap) {
                while (len + (size_t) n + 1 > cap) cap *= 2;
                char * grown = (char *) realloc(out, cap);
                if (!grown) { res.status = -6; set_err(res.error, sizeof res.error, "out of memory"); break; }
                out = grown;
            }
            memcpy(out + len, piece, (size_t) n);
            len += (size_t) n;
            out[len] = 0;
        }
        res.completion_tokens++;
        if (i + 1 == max_new) { if (res.status == 0) res.status = 2; break; }
        rc = decode_tokens(llm, &tok, 1, pos, true);
        pos++;
        if (rc != 0) {
            if (atomic_load(&llm->cancel)) { res.status = 1; set_err(res.error, sizeof res.error, "cancelled"); }
            else { res.status = -5; snprintf(res.error, sizeof res.error, "decode failed (%d)", rc); }
            break;
        }
    }
    res.generate_ms = now_ms() - t1;
    res.text = out;
    llama_sampler_free(chain);
    return res;
}

void zmf_llm_result_free(zmf_llm_result * res) {
    if (res && res->text) { free(res->text); res->text = NULL; }
}
