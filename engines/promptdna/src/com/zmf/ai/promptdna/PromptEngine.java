package com.zmf.ai.promptdna;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.util.ArrayList;
import java.util.List;

/**
 * ZMF PromptDNA front door. Uses the optional local language model when available and
 * allowed (Advanced Mode); its JSON is parsed and allowlist-validated. Anything invalid is
 * discarded and the deterministic parser is used instead. Model output is never executed.
 */
public final class PromptEngine {
    public record Result(List<Intent> intents, String interpreter, List<String> rejected) {}

    private final PromptParser parser;
    private final IntentValidator validator;
    private final LocalLanguageModel model;

    public PromptEngine(PromptParser parser, IntentValidator validator, LocalLanguageModel model) {
        this.parser = parser; this.validator = validator; this.model = model;
    }

    public Result interpret(String prompt, boolean allowModel) {
        List<String> rejected = new ArrayList<>();
        if (allowModel && model != null && model.available()) {
            String raw = model.complete(buildModelPrompt(prompt), 256);
            List<Intent> fromModel = parseModelJson(raw, rejected);
            if (!fromModel.isEmpty()) return new Result(fromModel, model.name(), rejected);
        }
        List<Intent> rules = parser.parse(prompt);
        List<Intent> ok = new ArrayList<>();
        for (Intent i : rules) {
            if (i.type == Intent.Type.UNKNOWN) { ok.add(i); continue; }
            List<String> e = validator.validate(i);
            if (e.isEmpty()) ok.add(i); else rejected.add(i + ": " + e);
        }
        return new Result(ok, "rules", rejected);
    }

    static String buildModelPrompt(String prompt) {
        StringBuilder sb = new StringBuilder();
        sb.append("Translate the Minecraft player's request into JSON. Respond with ONLY {\"intents\":[...]}.\n");
        sb.append("Allowed intent types: ");
        for (Intent.Type t : Intent.Type.values()) if (t != Intent.Type.UNKNOWN) sb.append(t).append(' ');
        sb.append("\nArgs: hero, blueprint, item (namespaced id), count, category (armor|weapon|tools|all), structure, target, mode.\n");
        sb.append("Request: ").append(prompt.replace('\n', ' ')).append('\n');
        return sb.toString();
    }

    List<Intent> parseModelJson(String raw, List<String> rejected) {
        List<Intent> out = new ArrayList<>();
        if (raw == null) return out;
        int a = raw.indexOf('{'), b = raw.lastIndexOf('}');
        if (a < 0 || b <= a) { rejected.add("model output was not JSON"); return out; }
        try {
            JsonObject o = JsonParser.parseString(raw.substring(a, b + 1)).getAsJsonObject();
            JsonArray arr = o.getAsJsonArray("intents");
            if (arr == null) return out;
            for (JsonElement el : arr) {
                if (out.size() >= 8) break;
                JsonObject io = el.getAsJsonObject();
                Intent i = new Intent();
                try { i.type = Intent.Type.valueOf(io.get("type").getAsString().toUpperCase()); }
                catch (RuntimeException ex) { rejected.add("unknown intent type " + io.get("type")); continue; }
                if (i.type == Intent.Type.UNKNOWN) continue;
                JsonObject args = io.has("args") && io.get("args").isJsonObject() ? io.getAsJsonObject("args") : new JsonObject();
                for (var e : args.entrySet()) if (e.getValue().isJsonPrimitive()) i.args.put(e.getKey(), e.getValue().getAsString());
                List<String> errs = validator.validate(i);
                if (errs.isEmpty()) out.add(i); else rejected.add(i + ": " + errs);
            }
        } catch (RuntimeException ex) {
            rejected.add("model JSON invalid: " + ex.getMessage());
        }
        return out;
    }

    static final Gson GSON = new Gson();
}
