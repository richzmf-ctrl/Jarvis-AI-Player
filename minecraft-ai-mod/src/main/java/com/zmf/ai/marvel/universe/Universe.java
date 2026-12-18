package com.zmf.ai.marvel.universe;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.zmf.ai.marvel.power.PowerProfile;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * UniverseDNA V1: the persistent identity of one world (one AI SMP). Stored next to the world
 * save in {@code zmf-universe/}, so every SMP keeps its own characters, history and progression.
 * Files are written atomically with a .bak copy (crash recovery), and carry a schema version
 * (save migration). Existing worlds are never replaced: a world without universe data simply
 * gets a new universe record the first time it is opened.
 */
public final class Universe {
    public static final int SCHEMA = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final class Info {
        public int schema = SCHEMA;
        public String id = UUID.randomUUID().toString();
        public String name = "";
        public long seed;
        public String preset = "";
        public long created = System.currentTimeMillis();
        public String createdBy = "Minecraft: Marvel AI V0.1.2";
        public Map<String, String> rules = new LinkedHashMap<>();
        public String civilization = "";
        /** Saga/multiverse placeholders kept stable for V0.2.0+ (MultiverseDNA). */
        public String multiverseId = "";
        public List<String> variantOf = new ArrayList<>();
    }

    public record Event(long time, long gameTime, String type, String text, List<String> characters) {}

    public final Path root;
    public Info info = new Info();
    public final Map<String, PowerProfile> profiles = new LinkedHashMap<>();
    public final List<Event> history = new ArrayList<>();
    private boolean dirtyInfo;

    public Universe(Path root) { this.root = root; }

    public static Universe load(Path worldDir, String worldName, long seed) {
        Universe u = new Universe(worldDir.resolve("zmf-universe"));
        try { Files.createDirectories(u.root.resolve("powers")); Files.createDirectories(u.root.resolve("characters")); } catch (IOException ignored) {}
        Info i = readJson(u.root.resolve("universe.json"), Info.class);
        if (i == null) {
            i = new Info();
            i.name = worldName;
            i.seed = seed;
            u.dirtyInfo = true;
        }
        if (i.rules == null) i.rules = new LinkedHashMap<>();
        if (i.variantOf == null) i.variantOf = new ArrayList<>();
        i.schema = SCHEMA;
        u.info = i;
        try {
            Path h = u.root.resolve("history.jsonl");
            if (Files.exists(h)) for (String line : Files.readAllLines(h, StandardCharsets.UTF_8)) {
                if (line.isBlank()) continue;
                try { u.history.add(GSON.fromJson(line, Event.class)); } catch (RuntimeException ignored) {}
            }
        } catch (IOException ignored) {}
        if (u.dirtyInfo) u.saveInfo();
        return u;
    }

    public PowerProfile profile(String id, String name) {
        return profiles.computeIfAbsent(id, k -> {
            PowerProfile p = readJson(root.resolve("powers").resolve(safe(k) + ".json"), PowerProfile.class);
            if (p == null) { p = new PowerProfile(); p.id = k; }
            p.migrate();
            if (name != null && !name.isEmpty()) p.name = name;
            return p;
        });
    }

    public void saveProfile(PowerProfile p) { writeJson(root.resolve("powers").resolve(safe(p.id) + ".json"), p); }

    public void saveAll() {
        saveInfo();
        for (PowerProfile p : profiles.values()) saveProfile(p);
    }

    public void saveInfo() { writeJson(root.resolve("universe.json"), info); dirtyInfo = false; }

    public Event record(long gameTime, String type, String text, List<String> characters) {
        Event e = new Event(System.currentTimeMillis(), gameTime, type, text, characters == null ? List.of() : List.copyOf(characters));
        history.add(e);
        try {
            Files.writeString(root.resolve("history.jsonl"), GSON.toJson(e).replace("\n", "") + "\n", StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE, java.nio.file.StandardOpenOption.APPEND);
        } catch (IOException ignored) {}
        return e;
    }

    public List<Event> recent(int n) { return history.subList(Math.max(0, history.size() - n), history.size()); }

    public Path charactersDir() { return root.resolve("characters"); }

    public static String safe(String s) { return s.replaceAll("[^A-Za-z0-9_.-]", "_"); }

    public static <T> T readJson(Path p, Class<T> type) { return readJson(p, (java.lang.reflect.Type) type); }

    public static <T> T readJson(Path p, java.lang.reflect.Type type) {
        for (Path candidate : new Path[]{p, p.resolveSibling(p.getFileName() + ".bak")}) {
            try {
                if (!Files.exists(candidate)) continue;
                T t = GSON.fromJson(Files.readString(candidate, StandardCharsets.UTF_8), type);
                if (t != null) return t;
            } catch (IOException | RuntimeException ignored) {
                // corrupt file (e.g. crash while writing): fall back to the backup copy
            }
        }
        return null;
    }

    public static void writeJson(Path p, Object o) {
        try {
            Files.createDirectories(p.getParent());
            Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            if (Files.exists(p)) Files.copy(p, p.resolveSibling(p.getFileName() + ".bak"), StandardCopyOption.REPLACE_EXISTING);
            try { Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException e) { Files.move(tmp, p, StandardCopyOption.REPLACE_EXISTING); }
        } catch (IOException e) {
            System.err.println("[ZMF] Could not save " + p + ": " + e);
        }
    }

    public static Gson gson() { return GSON; }
}
