package com.zmf.ai.memorydna;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Persistent per-world AI memory (ZMF MemoryDNA). Plain data, serialised as JSON. */
public final class WorldMemory {
    public int schemaVersion = 1;
    public String worldId;
    public String worldName;
    public String activeHero;
    public List<String> activeHeroes = new ArrayList<>();
    public String controlMode = "MANUAL";
    public List<PromptRecord> prompts = new ArrayList<>();
    public List<MissionRecord> completedMissions = new ArrayList<>();
    /** The serialised active mission (livingplayer.Mission) so it can be resumed. */
    public com.zmf.ai.livingplayer.Mission activeMission;
    public List<InventorySnapshot> inventoryHistory = new ArrayList<>();
    /** resource id -> known locations */
    public Map<String, List<Location>> resources = new LinkedHashMap<>();
    public Location base;
    public List<Structure> structures = new ArrayList<>();
    public List<String> discoveredRecipes = new ArrayList<>();
    public List<String> equipmentProgression = new ArrayList<>();
    public List<Danger> dangers = new ArrayList<>();
    public List<String> unfinishedObjectives = new ArrayList<>();
    public String modFingerprint = "";
    public List<String> installedMods = new ArrayList<>();
    public String heroStage = "origin";
    public long totalAiTicks;
    public long lastSaved;
    public int deaths;
    public List<String> exhaustedAreas = new ArrayList<>();

    public record Location(String dimension, int x, int y, int z, long seenAt) {}
    public record PromptRecord(long time, String prompt, String interpretedAs) {}
    public record MissionRecord(String id, String title, String outcome, long finishedAt) {}
    public record InventorySnapshot(long time, Map<String, Integer> items) {}
    public record Danger(String dimension, int x, int y, int z, String kind, long time) {}

    public static final class Structure {
        public String id;
        public String blueprint;
        public String dimension;
        public int x, y, z;
        public int scale = 1;
        public int stagesCompleted;
        public int totalStages;
        public int placementsDone;
        public Map<String, String> materials = new LinkedHashMap<>();
    }
}
