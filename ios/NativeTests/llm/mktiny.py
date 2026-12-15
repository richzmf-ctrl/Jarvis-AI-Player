# Writes a tiny llama-architecture GGUF with random weights and the real
# Llama-3 BPE vocabulary, for exercising the inference shim end to end.
import sys
import numpy as np
gguf_py, vocab_path, out_path, with_template = sys.argv[1], sys.argv[2], sys.argv[3], sys.argv[4] == "1"
sys.path.insert(0, gguf_py)
import gguf

r = gguf.GGUFReader(vocab_path)
def field(name):
    f = r.fields[name]
    return f.contents()

n_vocab = int(field("llama.vocab_size"))
n_embd, n_ff, n_head, n_layer = 64, 128, 4, 2
w = gguf.GGUFWriter(out_path, "llama")
w.add_name("zmf-tiny-random")
w.add_context_length(2048)
w.add_embedding_length(n_embd)
w.add_block_count(n_layer)
w.add_feed_forward_length(n_ff)
w.add_head_count(n_head)
w.add_head_count_kv(n_head)
w.add_rope_dimension_count(n_embd // n_head)
w.add_layer_norm_rms_eps(1e-5)
w.add_vocab_size(n_vocab)
w.add_file_type(1)
w.add_tokenizer_model(field("tokenizer.ggml.model"))
w.add_tokenizer_pre(field("tokenizer.ggml.pre"))
w.add_token_list(field("tokenizer.ggml.tokens"))
w.add_token_types(field("tokenizer.ggml.token_type"))
w.add_token_merges(field("tokenizer.ggml.merges"))
w.add_bos_token_id(int(field("tokenizer.ggml.bos_token_id")))
w.add_eos_token_id(int(field("tokenizer.ggml.eos_token_id")))
if with_template:
    w.add_chat_template("{% for m in messages %}<|start_header_id|>{{ m['role'] }}<|end_header_id|>\n\n{{ m['content'] }}<|eot_id|>{% endfor %}{% if add_generation_prompt %}<|start_header_id|>assistant<|end_header_id|>\n\n{% endif %}")

rng = np.random.default_rng(7)
def t(name, *shape, ones=False):
    a = np.ones(shape, dtype=np.float32) if ones else (rng.standard_normal(shape) * 0.02).astype(np.float32)
    w.add_tensor(name, a.astype(np.float16) if len(shape) > 1 else a)
t("token_embd.weight", n_vocab, n_embd)
t("output_norm.weight", n_embd, ones=True)
t("output.weight", n_vocab, n_embd)
for i in range(n_layer):
    p = f"blk.{i}."
    t(p + "attn_norm.weight", n_embd, ones=True)
    for nm in ("attn_q", "attn_k", "attn_v", "attn_output"):
        t(p + nm + ".weight", n_embd, n_embd)
    t(p + "ffn_norm.weight", n_embd, ones=True)
    t(p + "ffn_gate.weight", n_ff, n_embd)
    t(p + "ffn_up.weight", n_ff, n_embd)
    t(p + "ffn_down.weight", n_embd, n_ff)
w.write_header_to_file(); w.write_kv_data_to_file(); w.write_tensors_to_file(); w.close()
print("wrote", out_path)
