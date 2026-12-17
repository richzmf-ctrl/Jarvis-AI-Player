package com.zmf.ai.herodna;

import java.util.ArrayList;
import java.util.List;

/**
 * ZMF HeroDNA preset, schema version 1. Presets are pure data: the AI engine contains no
 * per-hero code, so new heroes and villains are added by dropping in a JSON file.
 */
public final class HeroPreset {
    public static final int SCHEMA_VERSION = 1;

    public int schemaVersion = SCHEMA_VERSION;
    public String id;
    public String version = "1.0.0";
    public String name;
    public String character;
    /** "hero" or "villain" (gameplay style only). */
    public String alignment = "hero";
    public String team = "";
    public String author = "ZMF Technologies";
    /** bundled | user | imported (set by the registry, not by the file). */
    public transient String source = "bundled";
    public String description = "";
    public List<String> aliases = new ArrayList<>();
    public List<Ability> abilities = new ArrayList<>();
    public List<String> signatureWeapons = new ArrayList<>();
    public Armor armor = new Armor();
    public Combat combat = new Combat();
    public Movement movement = new Movement();
    public List<Equivalent> vanillaEquivalents = new ArrayList<>();
    public List<ModdedPriority> moddedPriorities = new ArrayList<>();
    public Headquarters headquarters = new Headquarters();
    public List<Stage> progression = new ArrayList<>();
    public Personality personality = new Personality();
    public Visual visual = new Visual();
    public List<String> limitations = new ArrayList<>();
    /** Optional named upgrade tiers (e.g. Iron Man suit Marks). */
    public List<Generation> generations = new ArrayList<>();

    public static final class Ability {
        public String id;
        public String name;
        public boolean primary = true;
        /** Ability vocabulary tags (see itemdna.Abilities.VOCABULARY). */
        public List<String> tags = new ArrayList<>();
        public double weight = 1.0;
    }

    public static final class Armor {
        /** light | medium | heavy */
        public String weight = "medium";
        public List<String> preferredMaterials = new ArrayList<>();
        public List<String> colors = new ArrayList<>();
    }

    public static final class Combat {
        /** melee | ranged | mixed */
        public String range = "mixed";
        public double aggression = 0.5;
        public double caution = 0.5;
        public boolean useShield;
        public boolean preferStealth;
        public String style = "";
    }

    public static final class Movement {
        public List<String> preferred = new ArrayList<>();
        public String style = "";
    }

    /** A concrete vanilla item that approximates part of the hero. */
    public static final class Equivalent {
        public String item;
        public int count = 1;
        /** mainhand | offhand | ranged | head | chest | legs | feet | support */
        public String slot = "support";
        public String purpose = "";
        public List<String> abilities = new ArrayList<>();
        public List<String> enchantments = new ArrayList<>();
        /** 1 (highest) .. 5 */
        public int priority = 3;
        public String requirement = "";
        public String notes = "";
    }

    /** Things to look for in installed mods, by keyword and ability. */
    public static final class ModdedPriority {
        public String name;
        public List<String> keywords = new ArrayList<>();
        public List<String> abilities = new ArrayList<>();
        public String slot = "support";
        public String notes = "";
    }

    public static final class Headquarters {
        public String name = "";
        public String blueprint = "";
        public List<String> alternatives = new ArrayList<>();
        public List<String> rooms = new ArrayList<>();
        /** surface | underground | elevated | remote */
        public String siteType = "surface";
        public String preferredBiomeKeywords = "";
    }

    public static final class Stage {
        /** origin | training | identity | powers | headquarters | avenger | evolution */
        public String stage;
        public String description = "";
        public List<String> goals = new ArrayList<>();
    }

    public static final class Personality {
        public double riskTolerance = 0.5;
        public double buildPreference = 0.5;
        public double explorePreference = 0.5;
        public String motto = "";
    }

    public static final class Visual {
        public List<String> colors = new ArrayList<>();
        public List<String> keywords = new ArrayList<>();
    }

    public static final class Generation {
        public String name;
        public String description = "";
        public List<String> items = new ArrayList<>();
    }

    public Stage stage(String name) {
        for (Stage s : progression) if (s.stage.equalsIgnoreCase(name)) return s;
        return null;
    }

    @Override public String toString() { return id + " (" + name + ")"; }
}
