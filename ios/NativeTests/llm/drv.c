#include "zmf_llm.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static char * slurp(const char * p) { FILE * f = fopen(p, "rb"); if (!f) return NULL; fseek(f, 0, SEEK_END); long n = ftell(f); rewind(f); char * b = malloc(n + 1); if (fread(b, 1, n, f) != (size_t) n) { fclose(f); free(b); return NULL; } b[n] = 0; fclose(f); return b; }
int main(int argc, char ** argv) {
    char err[256] = {0};
    zmf_llm_load_params lp = zmf_llm_default_load_params(); lp.n_ctx = 1024; lp.n_gpu_layers = 0;
    zmf_llm * llm = zmf_llm_load(argv[1], lp, err, sizeof err);
    if (!llm) { printf("LOAD FAIL %s\n", err); return 1; }
    char desc[128]; zmf_llm_describe(llm, desc, sizeof desc);
    printf("desc=%s params=%llu ctx=%d\n", desc, (unsigned long long) zmf_llm_n_params(llm), zmf_llm_n_ctx(llm));
    char * grammar = argc > 2 ? slurp(argv[2]) : NULL;
    for (int i = 0; i < 3; i++) {
        zmf_llm_message m[2] = { { "system", "You are Asher, a Minecraft player." }, { "user", "Health 20/20. Nearby: oak_log x12. Decide your next action." } };
        zmf_llm_request rq = { m, 2, grammar, 400, 0.8f, 40, 0.95f, 1.1f, (uint32_t)(42 + i) };
        zmf_llm_result r = zmf_llm_complete(llm, &rq);
        printf("status=%d prompt=%d gen=%d pms=%.1f gms=%.1f err=%s\nTEXT<<%s>>\n", r.status, r.prompt_tokens, r.completion_tokens, r.prompt_ms, r.generate_ms, r.error, r.text ? r.text : "");
        zmf_llm_result_free(&r);
    }
    zmf_llm_message bm[1] = { { "user", "x" } };
    zmf_llm_request bad = { bm, 1, "root ::= (", 10, 0, 0, 0, 0, 1 };
    zmf_llm_result rb = zmf_llm_complete(llm, &bad);
    printf("bad grammar status=%d err=%s\n", rb.status, rb.error);
    zmf_llm_free(llm);
    return 0;
}
