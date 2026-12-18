package com.zmftechnologies.marvelai.engines.data;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.google.gson.reflect.TypeToken;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;

/** Loads the shared, versioned preset data used by both the launcher and the game runtime. */
public final class Presets {
	public static final int SUPPORTED_SCHEMA = 1;
	private static final Gson GSON = new Gson();

	private final Map<String, PowerDef> powers;
	private final Map<String, HeroPreset> heroes;
	private final Map<String, Double> sacrificeValues;
	private final int xpPointsPerUnit;
	private final double xpCoresPerUnit;
	private final List<String> effects;
	private final Map<String, Integer> effectMaxLevels;
	private final List<SmpTemplate> templates;

	public record SmpTemplate(String id, String name, int population, boolean heroes, boolean powers,
							  String mode, List<String> cast, boolean lifesteal, boolean hostile) {
		public List<String> cast() { return cast == null ? List.of() : cast; }
	}

	private Presets(Map<String, PowerDef> powers, Map<String, HeroPreset> heroes, Map<String, Double> sacrifice,
					int xpPoints, double xpCores, Map<String, Integer> effects, List<SmpTemplate> templates) {
		this.powers = Collections.unmodifiableMap(powers);
		this.heroes = Collections.unmodifiableMap(heroes);
		this.sacrificeValues = Collections.unmodifiableMap(sacrifice);
		this.xpPointsPerUnit = xpPoints;
		this.xpCoresPerUnit = xpCores;
		this.effectMaxLevels = Collections.unmodifiableMap(effects);
		this.effects = List.copyOf(effects.keySet());
		this.templates = List.copyOf(templates);
	}

	/** Loads presets using a resolver such as {@code name -> getClass().getResourceAsStream("/data/zmf_marvel/presets/" + name)}. */
	public static Presets load(Function<String, InputStream> resolver) throws IOException {
		JsonObject p = read(resolver, "powers.json");
		JsonObject h = read(resolver, "heroes.json");
		JsonObject e = read(resolver, "economy.json");
		JsonObject f = read(resolver, "effects.json");
		JsonObject t = read(resolver, "smp-templates.json");
		Map<String, PowerDef> powers = new LinkedHashMap<>();
		for (PowerDef d : GSON.fromJson(p.get("powers"), PowerDef[].class)) powers.put(d.id(), d);
		Map<String, HeroPreset> heroes = new LinkedHashMap<>();
		for (HeroPreset d : GSON.fromJson(h.get("heroes"), HeroPreset[].class)) heroes.put(d.id(), d);
		Map<String, Double> sac = GSON.fromJson(e.get("items"), new TypeToken<LinkedHashMap<String, Double>>() {}.getType());
		Map<String, Integer> eff = new LinkedHashMap<>();
		f.getAsJsonArray("effects").forEach(el -> eff.put(el.getAsJsonObject().get("id").getAsString(),
				el.getAsJsonObject().get("maxLevel").getAsInt()));
		List<SmpTemplate> tpl = Arrays.asList(GSON.fromJson(t.get("templates"), SmpTemplate[].class));
		return new Presets(powers, heroes, sac, e.get("xpPointsPerUnit").getAsInt(), e.get("coresPerUnit").getAsDouble(), eff, tpl);
	}

	public static Presets fromClasspath() throws IOException {
		return load(n -> Presets.class.getResourceAsStream("/data/zmf_marvel/presets/" + n));
	}

	private static JsonObject read(Function<String, InputStream> resolver, String name) throws IOException {
		try (InputStream in = resolver.apply(name)) {
			if (in == null) throw new IOException("Missing preset file " + name);
			JsonObject o = GSON.fromJson(new InputStreamReader(in, StandardCharsets.UTF_8), JsonObject.class);
			int schema = o.has("schema") ? o.get("schema").getAsInt() : 0;
			if (schema > SUPPORTED_SCHEMA) throw new IOException(name + " uses newer schema " + schema);
			return o;
		}
	}

	public Map<String, PowerDef> powers() { return powers; }
	public Optional<PowerDef> power(String id) { return Optional.ofNullable(powers.get(id)); }
	public Map<String, HeroPreset> heroes() { return heroes; }
	public Optional<HeroPreset> hero(String id) { return Optional.ofNullable(heroes.get(id)); }
	public Map<String, Double> sacrificeValues() { return sacrificeValues; }
	public int xpPointsPerUnit() { return xpPointsPerUnit; }
	public double xpCoresPerUnit() { return xpCoresPerUnit; }
	public List<String> effects() { return effects; }
	public int effectMaxLevel(String id) { return effectMaxLevels.getOrDefault(id, 0); }
	public List<SmpTemplate> templates() { return templates; }
	public Optional<SmpTemplate> template(String id) { return templates.stream().filter(x -> x.id().equals(id)).findFirst(); }
}
