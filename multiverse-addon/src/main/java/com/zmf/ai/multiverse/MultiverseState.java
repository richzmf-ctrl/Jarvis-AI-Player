package com.zmf.ai.multiverse;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * MultiverseDNA of one world save ({@code <world>/zmf-multiverse/multiverse.json}): which
 * multiverse it belongs to, the decision it branched from, its child timelines, and which
 * universes' casts already live in it. Written atomically.
 */
public final class MultiverseState {
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final class Child { public String levelId, name, decision; public long created; }
    public static final class Divergence {
        public String type = "", character = "", value = "", decision = "";
        public boolean applied;
    }

    public int schema = 1;
    /** Shared by every timeline that descends from the same original world. */
    public String multiverseId = UUID.randomUUID().toString();
    public String timelineId = UUID.randomUUID().toString();
    public String name = "Prime Timeline";
    public String parentLevelId = "", parentName = "", decision = "";
    public int depth;
    public long created = System.currentTimeMillis();
    public List<Child> children = new ArrayList<>();
    public List<String> nativesSpawned = new ArrayList<>();
    public Map<String, Long> universeVisits = new LinkedHashMap<>();
    public Divergence divergence;

    public static Path file(Path worldDir) { return worldDir.resolve("zmf-multiverse").resolve("multiverse.json"); }

    public static MultiverseState load(Path worldDir) {
        Path f = file(worldDir);
        try {
            if (Files.isRegularFile(f)) {
                MultiverseState s = GSON.fromJson(Files.readString(f, StandardCharsets.UTF_8), MultiverseState.class);
                if (s != null) { if (s.children == null) s.children = new ArrayList<>(); if (s.nativesSpawned == null) s.nativesSpawned = new ArrayList<>(); if (s.universeVisits == null) s.universeVisits = new LinkedHashMap<>(); return s; }
            }
        } catch (Exception e) { System.err.println("[ZMF-Multiverse] could not read " + f + ": " + e); }
        return new MultiverseState();
    }

    public void save(Path worldDir) {
        Path f = file(worldDir);
        try {
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling("multiverse.json.tmp");
            Files.writeString(tmp, GSON.toJson(this), StandardCharsets.UTF_8);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { System.err.println("[ZMF-Multiverse] could not save " + f + ": " + e); }
    }
}
