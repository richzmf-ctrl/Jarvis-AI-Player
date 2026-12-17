package com.zmf.ai.herodna;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Loads HeroDNA presets from: bundled resources (zmf/presets/<pack>/index.json), the user's
 * preset folder, and imported files. User presets override bundled ones with the same id.
 */
public final class HeroRegistry {
    public static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Map<String, HeroPreset> presets = new LinkedHashMap<>();
    private final List<String> errors = new ArrayList<>();

    public Collection<HeroPreset> all() { return presets.values(); }
    public List<String> errors() { return errors; }
    public HeroPreset get(String id) { return id == null ? null : presets.get(id.toLowerCase(Locale.ROOT)); }

    public static HeroPreset parse(Reader r) { return GSON.fromJson(r, HeroPreset.class); }

    public HeroPreset register(HeroPreset p, String source) {
        p.source = source;
        List<String> problems = HeroValidator.validate(p);
        if (!problems.isEmpty()) {
            errors.add((p.id == null ? "<no id>" : p.id) + ": " + String.join("; ", problems));
            return null;
        }
        presets.put(p.id.toLowerCase(Locale.ROOT), p);
        return p;
    }

    /** Loads bundled presets listed in zmf/presets/<pack>/index.json on the classpath. */
    public int loadBundled(ClassLoader cl, String pack) {
        int n = 0;
        String base = "zmf/presets/" + pack + "/";
        try (InputStream idx = cl.getResourceAsStream(base + "index.json")) {
            if (idx == null) { errors.add("bundled pack " + pack + " has no index.json"); return 0; }
            String[] files = GSON.fromJson(new InputStreamReader(idx, StandardCharsets.UTF_8), String[].class);
            for (String f : files) {
                try (InputStream in = cl.getResourceAsStream(base + f)) {
                    if (in == null) { errors.add("missing bundled preset " + f); continue; }
                    if (register(parse(new InputStreamReader(in, StandardCharsets.UTF_8)), "bundled") != null) n++;
                }
            }
        } catch (IOException | RuntimeException e) {
            errors.add("failed to load bundled pack " + pack + ": " + e.getMessage());
        }
        return n;
    }

    /** Loads every *.json (except index.json) in a directory. */
    public int loadDirectory(Path dir, String source) {
        int n = 0;
        if (!Files.isDirectory(dir)) return 0;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir, "*.json")) {
            for (Path f : ds) {
                if (f.getFileName().toString().equals("index.json")) continue;
                try (Reader r = Files.newBufferedReader(f, StandardCharsets.UTF_8)) {
                    if (register(parse(r), source) != null) n++;
                } catch (IOException | RuntimeException e) {
                    errors.add(f.getFileName() + ": " + e.getMessage());
                }
            }
        } catch (IOException e) {
            errors.add("cannot read " + dir + ": " + e.getMessage());
        }
        return n;
    }

    /** Validates and copies an external preset file into the user preset folder. */
    public HeroPreset importPreset(Path file, Path userDir) throws IOException {
        HeroPreset p;
        try (Reader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) { p = parse(r); }
        List<String> problems = HeroValidator.validate(p);
        if (!problems.isEmpty()) throw new IOException("Invalid preset: " + String.join("; ", problems));
        Files.createDirectories(userDir);
        Files.copy(file, userDir.resolve(p.id + ".json"), StandardCopyOption.REPLACE_EXISTING);
        return register(p, "imported");
    }

    /** Saves a user-created preset. */
    public HeroPreset saveUserPreset(HeroPreset p, Path userDir) throws IOException {
        List<String> problems = HeroValidator.validate(p);
        if (!problems.isEmpty()) throw new IOException("Invalid preset: " + String.join("; ", problems));
        Files.createDirectories(userDir);
        Files.writeString(userDir.resolve(p.id + ".json"), GSON.toJson(p), StandardCharsets.UTF_8);
        return register(p, "user");
    }

    /** Fuzzy lookup by id, name, character or alias ("iron man", "tony stark", "cap"). */
    public HeroPreset find(String phrase) {
        if (phrase == null) return null;
        String q = norm(phrase);
        if (q.isEmpty()) return null;
        for (HeroPreset p : presets.values()) {
            if (norm(p.id).equals(q) || norm(p.name).equals(q) || norm(p.character).equals(q)) return p;
            for (String a : p.aliases) if (norm(a).equals(q)) return p;
        }
        HeroPreset best = null; int bestLen = 0;
        for (HeroPreset p : presets.values()) {
            List<String> names = new ArrayList<>(p.aliases);
            names.add(p.name); names.add(p.character); names.add(p.id);
            for (String n : names) {
                String nn = norm(n);
                if (nn.length() >= 3 && (q.contains(nn)) && nn.length() > bestLen) { best = p; bestLen = nn.length(); }
            }
        }
        return best;
    }

    static String norm(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9 ]", " ").replaceAll("\\s+", " ").trim();
    }
}
