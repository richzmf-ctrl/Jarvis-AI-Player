// ZMF MindCraft — thin C interface over llama.cpp used by the iOS host.
// All inference runs on-device; nothing here talks to the network.
#ifndef ZMF_LLM_H
#define ZMF_LLM_H

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

typedef struct zmf_llm zmf_llm;

typedef struct {
    int32_t n_ctx;          // context window (tokens)
    int32_t n_batch;        // prompt batch size
    int32_t n_threads;      // CPU threads for generation
    int32_t n_gpu_layers;   // layers offloaded to Metal (-1 = all)
    bool    use_mmap;
} zmf_llm_load_params;

typedef struct {
    const char * role;        // "system", "user" or "assistant"
    const char * content;
} zmf_llm_message;

typedef struct {
    const zmf_llm_message * messages;
    int32_t      n_messages;
    const char * grammar;     // GBNF; NULL or "" = unconstrained
    int32_t      max_tokens;
    float        temperature;
    int32_t      top_k;
    float        top_p;
    float        repeat_penalty;
    uint32_t     seed;
} zmf_llm_request;

typedef struct {
    char *  text;             // malloc'd, NUL-terminated; free with zmf_llm_result_free
    int32_t prompt_tokens;
    int32_t completion_tokens;
    double  prompt_ms;
    double  generate_ms;
    int32_t status;           // 0 ok, 1 cancelled, 2 stopped at token/context limit, <0 error
    char    error[256];
} zmf_llm_result;

zmf_llm_load_params zmf_llm_default_load_params(void);

// Returns NULL on failure and writes a message into err (if not NULL).
zmf_llm * zmf_llm_load(const char * gguf_path, zmf_llm_load_params params, char * err, int32_t err_len);
void      zmf_llm_free(zmf_llm * llm);

// Writes model description into buf. Returns bytes written.
int32_t   zmf_llm_describe(zmf_llm * llm, char * buf, int32_t len);
uint64_t  zmf_llm_size_bytes(zmf_llm * llm);
uint64_t  zmf_llm_n_params(zmf_llm * llm);
int32_t   zmf_llm_n_ctx(zmf_llm * llm);

// Blocking completion. Safe to call from one thread at a time per handle.
zmf_llm_result zmf_llm_complete(zmf_llm * llm, const zmf_llm_request * req);
void           zmf_llm_result_free(zmf_llm_result * res);

// May be called from any thread; the running completion stops at the next token.
void zmf_llm_cancel(zmf_llm * llm);

#ifdef __cplusplus
}
#endif
#endif
