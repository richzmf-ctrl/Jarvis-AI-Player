package com.zmf.ai.architecturedna;

import com.google.gson.Gson;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

public final class BlueprintRegistry {
    private static final Gson GSON = new Gson();
    private static final Set<String> SHAPES = Set.of("floor", "walls", "box", "hollow_box", "clear", "roof_flat",
            "roof_pyramid", "pillar", "door", "window_row", "stairs_up", "platform", "single");

    private final Map<String, Blueprint> blueprints = new LinkedHashMap<>();
    private final List<String> errors = new ArrayList<>();

    public Collection<Blueprint> all() { return blueprints.values(); }
    public Blueprint get(String id) { return id == null ? null : blueprints.get(id); }
    public List<String> errors() { return errors; }

    public static Blueprint parse(Reader r) { return GSON.fromJson(r, Blueprint.class); }

    public Blueprint register(Blueprint b) {
        List<String> e = validate(b);
        if (!e.isEmpty()) { errors.add((b == null || b.id == null ? "<no id>" : b.id) + ": " + String.join("; ", e)); return null; }
        blueprints.put(b.id, b);
        return b;
    }

    public static List<String> validate(Blueprint b) {
        List<String> e = new ArrayList<>();
        if (b == null) { e.add("empty"); return e; }
        if (b.id == null || !b.id.matches("[a-z0-9_\\-]{2,64}")) e.add("bad id");
        if (b.name == null || b.name.isBlank()) e.add("name required");
        if (b.stages.isEmpty()) e.add("at least one stage required");
        if (b.minScale < 1 || b.maxScale < b.minScale || b.maxScale > 4) e.add("scale range must satisfy 1 <= min <= max <= 4");
        for (Blueprint.Stage s : b.stages) {
            if (s.parts.isEmpty()) e.add("stage " + s.name + " has no parts");
            for (Blueprint.Part p : s.parts) {
                if (!SHAPES.contains(p.shape)) e.add("stage " + s.name + ": unknown shape " + p.shape);
                boolean clears = "clear".equals(p.shape) || "door".equals(p.shape);
                if (!clears && (p.role == null || !b.materials.containsKey(p.role))) e.add("stage " + s.name + ": role '" + p.role + "' has no material definition");
            }
        }
        for (var m : b.materials.entrySet()) {
            if (m.getValue().preferred.isEmpty() && m.getValue().fallback.isEmpty()) e.add("material " + m.getKey() + " has no blocks");
            for (String id : m.getValue().preferred) if (!id.contains(":")) e.add("material " + m.getKey() + ": block must be namespaced: " + id);
            for (String id : m.getValue().fallback) if (!id.contains(":")) e.add("material " + m.getKey() + ": block must be namespaced: " + id);
        }
        if (e.isEmpty()) {
            try { BlueprintCompiler.compile(b, b.minScale); } catch (RuntimeException ex) { e.add("does not compile: " + ex.getMessage()); }
        }
        return e;
    }

    public int loadBundled(ClassLoader cl) {
        int n = 0;
        try (InputStream idx = cl.getResourceAsStream("zmf/blueprints/index.json")) {
            if (idx == null) { errors.add("no bundled blueprint index"); return 0; }
            for (String f : GSON.fromJson(new InputStreamReader(idx, StandardCharsets.UTF_8), String[].class)) {
                try (InputStream in = cl.getResourceAsStream("zmf/blueprints/" + f)) {
                    if (in != null && register(parse(new InputStreamReader(in, StandardCharsets.UTF_8))) != null) n++;
                }
            }
        } catch (IOException | RuntimeException e) { errors.add("bundled blueprints: " + e.getMessage()); }
        return n;
    }

    public int loadDirectory(Path dir) {
        int n = 0;
        if (!Files.isDirectory(dir)) return 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json")) {
            for (Path f : ds) {
                if (f.getFileName().toString().equals("index.json")) continue;
                try (Reader r = Files.newBufferedReader(f)) { if (register(parse(r)) != null) n++; }
                catch (IOException | RuntimeException e) { errors.add(f.getFileName() + ": " + e.getMessage()); }
            }
        } catch (IOException e) { errors.add(e.getMessage()); }
        return n;
    }

    /** Fuzzy lookup: "stark tower", "avengers headquarters", "secret underground lab". */
    public Blueprint find(String phrase) {
        String q = phrase.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ");
        Blueprint best = null; int bestScore = 0;
        for (Blueprint b : blueprints.values()) {
            String hay = (b.id.replace('_', ' ') + " " + b.name + " " + b.description + " " + String.join(" ", b.rooms)).toLowerCase(Locale.ROOT);
            int s = 0;
            for (String t : q.split("\\s+")) if (t.length() > 2 && hay.contains(t)) s += t.length();
            if (b.name.toLowerCase(Locale.ROOT).contains(q.trim())) s += 50;
            if (s > bestScore) { bestScore = s; best = b; }
        }
        return bestScore >= 5 ? best : null;
    }
}
