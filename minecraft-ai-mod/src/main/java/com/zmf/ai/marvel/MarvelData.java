package com.zmf.ai.marvel;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Versioned content for V0.1.1 (bundled in the jar under zmf/marvel/): power library, effect
 * modules, sacrifice values, hero extensions (RealitySKIN, themes) and SMP presets.
 * New powers, heroes or universes are added by editing these JSON files, not the engines.
 */
public final class MarvelData {
    public static final Gson GSON = new Gson();

    public record PowerDef(int num, String id, String name, String inspiration, String category, double cost, String kind,
                           double energy, int cooldown, double strength, double range, int color, String ai, String limitation, String group) {
        public boolean active() { return "active".equals(kind); }
        public boolean toggle() { return "toggle".equals(kind); }
        public boolean passive() { return "passive".equals(kind); }
        /** Passive and toggle powers stay on while enabled; active powers are cast. */
        public boolean sustained() { return !active(); }
    }

    public record EffectDef(int num, String id, String name, String effect, double cost, int maxAmplifier) {}

    public record HeroExt(String id, String number, String name, int theme, int energy, List<String> suggestedPowers,
                          Map<String, Double> personality, String combatPreference, String headquarters, Map<String, String> realitySkin) {}

    public record SmpPreset(String id, String name, String characters, boolean powers, String mode, String description) {}

    private static MarvelData instance;
    public final Map<String, PowerDef> powers = new LinkedHashMap<>();
    public final Map<String, EffectDef> effects = new LinkedHashMap<>();
    public final Map<String, Double> sacrificeValues = new LinkedHashMap<>();
    public final Map<String, Double> sacrificeFallback = new LinkedHashMap<>();
    public final Map<String, HeroExt> heroes = new LinkedHashMap<>();
    public final Map<String, SmpPreset> smpPresets = new LinkedHashMap<>();
    public final List<String> plannedHeroes = new ArrayList<>();

    public static synchronized MarvelData get() {
        if (instance == null) instance = new MarvelData();
        return instance;
    }

    private MarvelData() {
        JsonObject p = read("zmf/marvel/powers/powers.json");
        for (JsonElement e : p.getAsJsonArray("powers")) {
            JsonObject o = e.getAsJsonObject();
            powers.put(s(o, "id"), new PowerDef(o.get("num").getAsInt(), s(o, "id"), s(o, "name"), s(o, "inspiration"), s(o, "category"),
                    o.get("cost").getAsDouble(), s(o, "kind"), o.get("energy").getAsDouble(), o.get("cooldown").getAsInt(),
                    o.get("strength").getAsDouble(), o.get("range").getAsDouble(), color(s(o, "color")), s(o, "ai"), s(o, "limitation"), s(o, "group")));
        }
        JsonObject ef = read("zmf/marvel/powers/effects.json");
        for (JsonElement e : ef.getAsJsonArray("effects")) {
            JsonObject o = e.getAsJsonObject();
            effects.put(s(o, "id"), new EffectDef(o.get("num").getAsInt(), s(o, "id"), s(o, "name"), s(o, "effect"), o.get("cost").getAsDouble(), o.get("maxAmplifier").getAsInt()));
        }
        JsonObject sv = read("zmf/marvel/powers/sacrifice.json");
        sv.getAsJsonObject("values").entrySet().forEach(en -> sacrificeValues.put(en.getKey(), en.getValue().getAsDouble()));
        sv.getAsJsonObject("fallback").entrySet().forEach(en -> sacrificeFallback.put(en.getKey(), en.getValue().getAsDouble()));
        JsonObject h = read("zmf/marvel/heroes/marvel_v011.json");
        for (JsonElement e : h.getAsJsonArray("heroes")) {
            JsonObject o = e.getAsJsonObject();
            Map<String, Double> pers = new LinkedHashMap<>();
            o.getAsJsonObject("personality").entrySet().forEach(en -> pers.put(en.getKey(), en.getValue().getAsDouble()));
            Map<String, String> skin = new LinkedHashMap<>();
            o.getAsJsonObject("realitySkin").entrySet().forEach(en -> skin.put(en.getKey(), en.getValue().getAsString()));
            heroes.put(s(o, "id"), new HeroExt(s(o, "id"), s(o, "number"), s(o, "name"), color(s(o, "theme")), color(s(o, "energy")),
                    strings(o.getAsJsonArray("suggestedPowers")), pers, s(o, "combatPreference"), s(o, "headquarters"), skin));
        }
        plannedHeroes.addAll(strings(h.getAsJsonArray("plannedV012")));
        JsonObject u = read("zmf/marvel/universes/smp_presets.json");
        for (JsonElement e : u.getAsJsonArray("presets")) {
            JsonObject o = e.getAsJsonObject();
            smpPresets.put(s(o, "id"), new SmpPreset(s(o, "id"), s(o, "name"), s(o, "characters"), o.get("powers").getAsBoolean(), s(o, "mode"), s(o, "description")));
        }
    }

    public PowerDef power(String id) { return powers.get(id); }

    public List<PowerDef> powersIn(String category) {
        List<PowerDef> l = new ArrayList<>();
        for (PowerDef d : powers.values()) if (d.category().equals(category)) l.add(d);
        return Collections.unmodifiableList(l);
    }

    static JsonObject read(String path) {
        try (InputStream in = MarvelData.class.getClassLoader().getResourceAsStream(path)) {
            if (in == null) throw new IllegalStateException("Missing bundled content: " + path);
            return JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (java.io.IOException e) {
            throw new IllegalStateException("Cannot read " + path, e);
        }
    }

    private static String s(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull() ? o.get(k).getAsString() : ""; }

    private static List<String> strings(JsonArray a) {
        List<String> l = new ArrayList<>();
        if (a != null) for (JsonElement e : a) l.add(e.getAsString());
        return l;
    }

    static int color(String hex) {
        if (hex == null || hex.isEmpty()) return 0xFFFFFF;
        return Integer.parseInt(hex.replace("#", ""), 16);
    }
}
