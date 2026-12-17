package com.zmf.ai.memorydna;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Stores one JSON file per world under <gameDir>/zmf-ai/memory/. Writes are atomic
 * (temp file + move) so a crash or iOS termination never corrupts memory.
 */
public final class MemoryStore {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int MAX_LOCATIONS_PER_RESOURCE = 64;
    private static final int MAX_PROMPTS = 200;
    private static final int MAX_INVENTORY_SNAPSHOTS = 50;
    private static final int MAX_DANGERS = 100;

    private final Path dir;

    public MemoryStore(Path dir) { this.dir = dir; }

    public static String fileName(String worldId) {
        String s = worldId.replaceAll("[^A-Za-z0-9._-]", "_");
        if (s.length() > 80) s = s.substring(0, 60) + "_" + Integer.toHexString(worldId.hashCode());
        return s + ".json";
    }

    public WorldMemory load(String worldId) {
        Path f = dir.resolve(fileName(worldId));
        if (Files.isRegularFile(f)) {
            try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                WorldMemory m = GSON.fromJson(r, WorldMemory.class);
                if (m != null) { normalize(m); return m; }
            } catch (IOException | RuntimeException e) {
                try { Files.move(f, f.resolveSibling(f.getFileName() + ".corrupt-" + System.currentTimeMillis())); } catch (IOException ignored) {}
            }
        }
        WorldMemory m = new WorldMemory();
        m.worldId = worldId;
        return m;
    }

    public boolean exists(String worldId) { return Files.isRegularFile(dir.resolve(fileName(worldId))); }

    public void save(WorldMemory m) throws IOException {
        Files.createDirectories(dir);
        trim(m);
        m.lastSaved = System.currentTimeMillis();
        Path f = dir.resolve(fileName(m.worldId));
        Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
        Files.writeString(tmp, GSON.toJson(m), StandardCharsets.UTF_8);
        try { Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
        catch (AtomicMoveNotSupportedException e) { Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING); }
    }

    public static void remember(WorldMemory m, String resource, WorldMemory.Location loc) {
        List<WorldMemory.Location> l = m.resources.computeIfAbsent(resource, k -> new ArrayList<>());
        for (WorldMemory.Location e : l) if (e.dimension().equals(loc.dimension()) && Math.abs(e.x() - loc.x()) + Math.abs(e.y() - loc.y()) + Math.abs(e.z() - loc.z()) < 4) return;
        l.add(0, loc);
        while (l.size() > MAX_LOCATIONS_PER_RESOURCE) l.remove(l.size() - 1);
    }

    public static void forget(WorldMemory m, String resource, int x, int y, int z) {
        List<WorldMemory.Location> l = m.resources.get(resource);
        if (l != null) l.removeIf(e -> e.x() == x && e.y() == y && e.z() == z);
    }

    static void normalize(WorldMemory m) {
        if (m.resources == null) m.resources = new HashMap<>();
        if (m.prompts == null) m.prompts = new ArrayList<>();
        if (m.structures == null) m.structures = new ArrayList<>();
        if (m.dangers == null) m.dangers = new ArrayList<>();
        if (m.inventoryHistory == null) m.inventoryHistory = new ArrayList<>();
        if (m.completedMissions == null) m.completedMissions = new ArrayList<>();
        if (m.unfinishedObjectives == null) m.unfinishedObjectives = new ArrayList<>();
        if (m.activeHeroes == null) m.activeHeroes = new ArrayList<>();
        if (m.discoveredRecipes == null) m.discoveredRecipes = new ArrayList<>();
        if (m.equipmentProgression == null) m.equipmentProgression = new ArrayList<>();
        if (m.installedMods == null) m.installedMods = new ArrayList<>();
        if (m.exhaustedAreas == null) m.exhaustedAreas = new ArrayList<>();
    }

    static void trim(WorldMemory m) {
        normalize(m);
        while (m.prompts.size() > MAX_PROMPTS) m.prompts.remove(0);
        while (m.inventoryHistory.size() > MAX_INVENTORY_SNAPSHOTS) m.inventoryHistory.remove(0);
        while (m.dangers.size() > MAX_DANGERS) m.dangers.remove(0);
        Map<String, List<WorldMemory.Location>> r = m.resources;
        r.values().forEach(l -> { while (l.size() > MAX_LOCATIONS_PER_RESOURCE) l.remove(l.size() - 1); });
    }
}
