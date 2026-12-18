package com.zmf.ai.marvel.smp;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * HumanDNA / PersonalityDNA / RelationshipDNA / MemoryDNA V2 record for one AI character.
 * Saved as {@code zmf-universe/characters/<id>.json}; the entity in the world only stores the id
 * plus its inventory, hunger and XP. Fields for Genesis Reborn (family tree, aging) exist now so
 * later versions can migrate without losing data.
 */
public final class CharacterProfile {
    public static final int SCHEMA = 1;
    public static final List<String> TRAITS = List.of("friendliness", "courage", "ambition", "loyalty", "curiosity", "humor",
            "creativity", "patience", "independence", "competitiveness", "cooperation", "cautiousness");
    public static final List<String> RELATION_TYPES = List.of("friend", "best_friend", "family", "sibling", "teammate", "ally",
            "rival", "enemy", "mentor", "student", "acquaintance");

    public int schema = SCHEMA;
    public String id = "";
    public String name = "";
    public String username = "";
    public int age = 25;
    /** Default skin name (steve, alex, ari, efe, kai, makena, noor, sunny, zuri) or a PNG in zmf-ai/skins. */
    public String skin = "steve";
    public String appearance = "";
    /** File names of reference photos the user chose to attach (kept local, never uploaded). */
    public List<String> referencePhotos = new ArrayList<>();
    public String personalityText = "";
    public Map<String, Double> traits = new LinkedHashMap<>();
    public List<String> interests = new ArrayList<>();
    public List<String> hobbies = new ArrayList<>();
    public Voice voice = new Voice();
    public Map<String, Double> skills = new LinkedHashMap<>();
    public String relationToUser = "friend";
    public String heroIdentity = "";
    public List<String> startingPowers = new ArrayList<>();
    public String alignment = "hero";
    /** True once the character has declared its path (hero or villain) through its own progress. */
    public boolean pathChosen;
    /** builder | farmer | explorer | superhero | miner | guardian | magic */
    public String ambition = "superhero";
    public List<String> ambitions = new ArrayList<>();
    /** True when the character is inspired by a real person: always shown as a fictional AI simulation. */
    public boolean inspiredByRealPerson = false;
    public String origin = "";

    public Map<String, Relationship> relationships = new LinkedHashMap<>();
    public Memory memory = new Memory();
    public Stats stats = new Stats();
    public int[] home;
    /** Last known block position and dimension, so the character's area can be loaded again when the world reopens. */
    public int[] lastPos;
    public String lastDim;
    public long created = System.currentTimeMillis();
    public String universeId = "";
    /** Genesis Reborn preparation. */
    public List<String> parents = new ArrayList<>(), children = new ArrayList<>();
    public String spouse = "";

    public static final class Voice { public float pitch = 1.0f, rate = 0.5f; public boolean muted = false; public String language = "en-US"; public boolean consentRecorded = false; }

    public static final class Relationship {
        public String type = "acquaintance";
        /** -100 (enemy) .. +100 (best friend). */
        public double affinity = 0;
        public int sharedEvents;
        public long lastInteraction;
        public Relationship() {}
        public Relationship(String type, double affinity) { this.type = type; this.affinity = affinity; }
    }

    public static final class Memory {
        public List<String> conversations = new ArrayList<>();
        public Map<String, int[]> locations = new LinkedHashMap<>();
        public Map<String, Integer> resourcesSeen = new LinkedHashMap<>();
        public String objective = "";
        public List<String> unfinished = new ArrayList<>();
        /** Strategy -> score: +1 per success, -1 per failure; the brain prefers higher scores. */
        public Map<String, Integer> strategies = new LinkedHashMap<>();
        public List<String> lessons = new ArrayList<>();
        public List<String> events = new ArrayList<>();
    }

    public static final class Stats {
        public int blocksMined, blocksPlaced, itemsCrafted, mobsKilled, deaths, foodEaten, chats, failures, recoveries;
        public long ticksAlive;
        public List<String> crafted = new ArrayList<>();
    }

    public double trait(String t) { return traits.getOrDefault(t, 0.5); }

    public Relationship relation(String other) { return relationships.computeIfAbsent(other, k -> new Relationship()); }

    /** Adjusts affinity and promotes/demotes the relationship type from shared experience. */
    public void bond(String other, double delta, long now) {
        Relationship r = relation(other);
        r.affinity = Math.max(-100, Math.min(100, r.affinity + delta));
        r.sharedEvents++;
        r.lastInteraction = now;
        if (List.of("family", "sibling", "mentor", "student", "teammate").contains(r.type)) return; // set by the user
        if (r.affinity >= 70) r.type = "best_friend";
        else if (r.affinity >= 30) r.type = "friend";
        else if (r.affinity >= 10) r.type = "ally";
        else if (r.affinity <= -60) r.type = "enemy";
        else if (r.affinity <= -20) r.type = "rival";
        else r.type = "acquaintance";
    }

    public void remember(String event) {
        memory.events.add(event);
        while (memory.events.size() > 100) memory.events.remove(0);
    }

    public void learn(String strategy, boolean success) {
        memory.strategies.merge(strategy, success ? 1 : -1, Integer::sum);
        if (!success) {
            stats.failures++;
            String lesson = strategy + " failed";
            if (!memory.lessons.contains(lesson)) memory.lessons.add(lesson);
            while (memory.lessons.size() > 40) memory.lessons.remove(0);
        }
    }

    public CharacterProfile alignment(String a) { alignment = a; return this; }

    public String displayName() { return inspiredByRealPerson ? name + " (AI simulation)" : name; }

    public void migrate() {
        if (traits == null) traits = new LinkedHashMap<>();
        for (String t : TRAITS) traits.putIfAbsent(t, 0.5);
        if (relationships == null) relationships = new LinkedHashMap<>();
        if (memory == null) memory = new Memory();
        if (memory.strategies == null) memory.strategies = new LinkedHashMap<>();
        if (memory.lessons == null) memory.lessons = new ArrayList<>();
        if (memory.locations == null) memory.locations = new LinkedHashMap<>();
        if (stats == null) stats = new Stats();
        if (voice == null) voice = new Voice();
        if (interests == null) interests = new ArrayList<>();
        if (hobbies == null) hobbies = new ArrayList<>();
        if (startingPowers == null) startingPowers = new ArrayList<>();
        if (ambitions == null) ambitions = new ArrayList<>();
        if (referencePhotos == null) referencePhotos = new ArrayList<>();
        if (parents == null) parents = new ArrayList<>();
        if (children == null) children = new ArrayList<>();
        schema = SCHEMA;
    }
}
