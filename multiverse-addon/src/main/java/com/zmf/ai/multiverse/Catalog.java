package com.zmf.ai.multiverse;

import com.google.gson.Gson;

import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** The predefined universes of the multiverse and the planets of the cosmos (universes.json). */
public final class Catalog {
    public static final class CastMember {
        public String id, name, alignment = "neutral", ambition = "superhero", skin = "steve";
        public List<String> powers = new ArrayList<>();
        public Map<String, Double> traits = new LinkedHashMap<>();
    }
    public static final class Spawn { public String name; public double lat, lon; }
    public static final class UniverseDef {
        public String id, name, dimension, kind, tagline, inspiredBy;
        public Spawn spawn;
        public Map<String, double[]> places = new LinkedHashMap<>();
        public List<String> planets = new ArrayList<>();
        public List<CastMember> cast = new ArrayList<>();
    }
    public static final class Planet {
        public String id, name, dimension, universe, note;
        public boolean real;
        public double radiusKm, gravity, distanceFromEarthKm, dayHours;
        public double circumferenceBlocks() { return 2 * Math.PI * radiusKm * 1000; }
    }
    static final class Root { int schema; List<UniverseDef> universes = new ArrayList<>(); List<Planet> planets = new ArrayList<>(); }

    public final Map<String, UniverseDef> universes = new LinkedHashMap<>();
    public final Map<String, Planet> planets = new LinkedHashMap<>();
    private static Catalog instance;

    public static synchronized Catalog get() {
        if (instance == null) {
            Catalog c = new Catalog();
            try (Reader r = new InputStreamReader(Catalog.class.getResourceAsStream("/zmf_multiverse/universes.json"), StandardCharsets.UTF_8)) {
                Root root = new Gson().fromJson(r, Root.class);
                for (UniverseDef u : root.universes) c.universes.put(u.id, u);
                for (Planet p : root.planets) c.planets.put(p.id, p);
            } catch (Exception e) { throw new IllegalStateException("universes.json is missing or invalid", e); }
            instance = c;
        }
        return instance;
    }

    public UniverseDef byDimension(String dim) {
        for (UniverseDef u : universes.values()) if (dim.equals(u.dimension)) return u;
        return null;
    }
    public Planet planetByDimension(String dim) {
        for (Planet p : planets.values()) if (dim.equals(p.dimension)) return p;
        return null;
    }
}
