# Local AI (optional, Advanced Mode)

V0.1.0 does **not** ship language-model weights. Every prompt is interpreted by the
rule-based PromptDNA parser (`engines/promptdna`), which runs on the device, needs no
network, no account, no API key and no paid service.

The code is ready for an optional on-device model: `com.zmf.ai.promptdna.LocalLanguageModel`
(`available()`, `name()`, `complete(prompt, maxTokens)`). If a future build plugs one in:

* it must run locally and for free (no remote server, no subscription);
* its output is only parsed as JSON intents and checked by `IntentValidator` against an
  allowlist of objectives, items, heroes and blueprints from the live game;
* its output is never executed as code or sent to the server as commands;
* if it is missing, slow or wrong, the rule parser is used.

`useLocalModel` in `zmf-ai/config.json` and the Advanced performance mode request the model;
with no model installed the setting has no effect and the dashboard says "rules".
