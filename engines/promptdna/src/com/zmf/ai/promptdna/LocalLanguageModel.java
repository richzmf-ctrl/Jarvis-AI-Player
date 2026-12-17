package com.zmf.ai.promptdna;

/**
 * Optional on-device language model (Advanced Mode). Implementations must run locally and
 * for free; no API key or remote server may be required. The model only ever produces JSON
 * intents that {@link IntentValidator} checks against an allowlist - its output is never
 * executed as code.
 *
 * V0.1.0 ships no model weights (see local-ai/README.md); the rule-based parser is used.
 */
public interface LocalLanguageModel {
    boolean available();
    String name();
    /** Returns raw model text for the prompt, or null on failure/timeout. */
    String complete(String prompt, int maxTokens);
}
