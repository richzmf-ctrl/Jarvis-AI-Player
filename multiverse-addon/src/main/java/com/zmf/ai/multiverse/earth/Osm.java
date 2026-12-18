package com.zmf.ai.multiverse.earth;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Buildings, roads and water for Earth-Prime from OpenStreetMap (data (c) OpenStreetMap
 * contributors, ODbL), downloaded per map tile through the public Overpass API and cached on
 * disk. Optional: without network the terrain still generates from elevation alone.
 */
public final class Osm {
    public static final String ENDPOINT = "https://overpass-api.de/api/interpreter";
    public static final int ZOOM = 15;

    public static final class Building {
        public final double[] xs, zs; public final double minX, minZ, maxX, maxZ; public final int heightM; public final String kind; public final long id;
        public volatile int baseY = Integer.MIN_VALUE;
        Building(long id, double[] xs, double[] zs, int h, String kind) {
            this.id = id; this.xs = xs; this.zs = zs; this.heightM = h; this.kind = kind;
            double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = -Double.MAX_VALUE, d = -Double.MAX_VALUE;
            for (int i = 0; i < xs.length; i++) { a = Math.min(a, xs[i]); b = Math.min(b, zs[i]); c = Math.max(c, xs[i]); d = Math.max(d, zs[i]); }
            minX = a; minZ = b; maxX = c; maxZ = d;
        }
        public double cx() { return (minX + maxX) / 2; }
        public double cz() { return (minZ + maxZ) / 2; }
    }
    public record Road(double[] xs, double[] zs, double width, boolean paved, boolean bridge) {}
    public record Water(double[] xs, double[] zs) {}
    public record Tile(List<Building> buildings, List<Road> roads, List<Water> water) {
        static final Tile EMPTY = new Tile(List.of(), List.of(), List.of());
    }

    private final Path cacheDir;
    private final GeoProjection proj;
    private final HttpClient http;
    private final Map<Long, Tile> memory = new LinkedHashMap<>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, Tile> e) { return size() > 48; }
    };
    private final ConcurrentHashMap<Long, CompletableFuture<Tile>> loading = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> failedUntil = new ConcurrentHashMap<>();
    private final Object throttle = new Object();
    private long lastRequest;
    public final AtomicLong downloads = new AtomicLong(), cacheHits = new AtomicLong(), failures = new AtomicLong(), buildingsLoaded = new AtomicLong();
    public volatile String lastError = "";
    public volatile boolean enabled = !Boolean.getBoolean("zmf.mv.noOsm");
    public volatile boolean offline = Boolean.getBoolean("zmf.mv.offline");

    public Osm(Path cacheDir, GeoProjection proj) {
        this.cacheDir = cacheDir; this.proj = proj;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).proxy(ProxySelector.getDefault()).build();
    }

    public static int tileX(double lon) { return (int) Math.floor((lon + 180.0) / 360.0 * (1 << ZOOM)); }
    public static int tileY(double lat) {
        double r = Math.toRadians(Math.max(-85.05, Math.min(85.05, lat)));
        return (int) Math.floor((1.0 - Math.log(Math.tan(r) + 1.0 / Math.cos(r)) / Math.PI) / 2.0 * (1 << ZOOM));
    }
    static double tileLon(int x) { return x / (double) (1 << ZOOM) * 360.0 - 180.0; }
    static double tileLat(int y) { double n = Math.PI - 2.0 * Math.PI * y / (1 << ZOOM); return Math.toDegrees(Math.atan(Math.sinh(n))); }

    public Path cacheFile(int x, int y) { return cacheDir.resolve("osm").resolve(String.valueOf(ZOOM)).resolve(String.valueOf(x)).resolve(y + ".json"); }

    public Tile tile(int x, int y) {
        if (!enabled) return Tile.EMPTY;
        long key = (long) x << 32 | (y & 0xffffffffL);
        synchronized (memory) { Tile t = memory.get(key); if (t != null) return t; }
        Long until = failedUntil.get(key);
        if (until != null && System.currentTimeMillis() < until) return Tile.EMPTY;
        CompletableFuture<Tile> f = loading.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> load(x, y)));
        Tile t;
        try { t = f.join(); } catch (RuntimeException e) { t = null; }
        loading.remove(key, f);
        if (t == null) { failedUntil.put(key, System.currentTimeMillis() + 300_000); return Tile.EMPTY; }
        synchronized (memory) { memory.put(key, t); }
        return t;
    }

    private Tile load(int x, int y) {
        Path file = cacheFile(x, y);
        try {
            String json;
            if (Files.isRegularFile(file)) { json = Files.readString(file); cacheHits.incrementAndGet(); }
            else {
                if (offline) return null;
                double s = tileLat(y + 1), n = tileLat(y), w = tileLon(x), e = tileLon(x + 1);
                String bbox = String.format(Locale.ROOT, "%.6f,%.6f,%.6f,%.6f", s, w, n, e);
                String q = "[out:json][timeout:25];(way[\"building\"](" + bbox + ");way[\"highway\"](" + bbox + ");way[\"natural\"=\"water\"](" + bbox + ");way[\"waterway\"=\"riverbank\"](" + bbox + ");way[\"landuse\"=\"reservoir\"](" + bbox + "););out geom;";
                synchronized (throttle) { // the public Overpass server asks for no more than about one request per second
                    long wait = lastRequest + 1100 - System.currentTimeMillis();
                    if (wait > 0) Thread.sleep(wait);
                    lastRequest = System.currentTimeMillis();
                }
                HttpRequest req = HttpRequest.newBuilder(URI.create(ENDPOINT)).timeout(Duration.ofSeconds(40))
                        .header("User-Agent", "ZMF-Multiverse/0.1 (Minecraft mod)").header("Content-Type", "application/x-www-form-urlencoded")
                        .POST(HttpRequest.BodyPublishers.ofString("data=" + URLEncoder.encode(q, StandardCharsets.UTF_8))).build();
                HttpResponse<String> r = http.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
                json = r.body();
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(y + ".json.part");
                Files.writeString(tmp, json);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                downloads.incrementAndGet();
            }
            return parse(json);
        } catch (IOException | InterruptedException | RuntimeException e) {
            failures.incrementAndGet();
            lastError = e.toString();
            return null;
        }
    }

    /** Parses an Overpass "out geom" JSON document into block-space features. */
    public Tile parse(String json) {
        JsonObject root = JsonParser.parseString(json).getAsJsonObject();
        List<Building> b = new ArrayList<>(); List<Road> r = new ArrayList<>(); List<Water> w = new ArrayList<>();
        JsonArray els = root.has("elements") ? root.getAsJsonArray("elements") : new JsonArray();
        for (JsonElement el : els) {
            JsonObject o = el.getAsJsonObject();
            if (!"way".equals(str(o, "type")) || !o.has("geometry")) continue;
            JsonObject tags = o.has("tags") ? o.getAsJsonObject("tags") : new JsonObject();
            JsonArray g = o.getAsJsonArray("geometry");
            double[] xs = new double[g.size()], zs = new double[g.size()];
            for (int i = 0; i < g.size(); i++) {
                JsonObject p = g.get(i).getAsJsonObject();
                xs[i] = proj.toX(p.get("lon").getAsDouble()); zs[i] = proj.toZ(p.get("lat").getAsDouble());
            }
            if (xs.length < 2) continue;
            if (tags.has("building")) {
                if (xs.length < 4) continue;
                b.add(new Building(o.has("id") ? o.get("id").getAsLong() : 0, xs, zs, heightOf(tags), str(tags, "building")));
            } else if (tags.has("highway")) {
                String h = str(tags, "highway");
                double width = switch (h) {
                    case "motorway", "trunk" -> 14; case "primary" -> 11; case "secondary" -> 9; case "tertiary" -> 8;
                    case "residential", "unclassified", "living_street" -> 6; case "service" -> 4;
                    case "footway", "path", "cycleway", "pedestrian", "steps", "track", "bridleway" -> 2; default -> 4;
                };
                boolean paved = !h.equals("path") && !h.equals("track") && !h.equals("bridleway") && !"unpaved".equals(str(tags, "surface")) && !"dirt".equals(str(tags, "surface"));
                r.add(new Road(xs, zs, width, paved, "yes".equals(str(tags, "bridge"))));
            } else if (xs.length >= 4) {
                w.add(new Water(xs, zs));
            }
        }
        buildingsLoaded.addAndGet(b.size());
        return new Tile(b, r, w);
    }

    static int heightOf(JsonObject tags) {
        double h = num(str(tags, "height"));
        if (Double.isNaN(h)) { double lv = num(str(tags, "building:levels")); if (!Double.isNaN(lv)) h = lv * 3.2 + 1.5; }
        if (Double.isNaN(h)) h = switch (str(tags, "building")) { case "house", "detached", "garage", "shed", "hut" -> 6; case "church", "cathedral" -> 22; default -> 10; };
        return (int) Math.max(3, Math.min(600, Math.round(h)));
    }

    private static double num(String s) {
        if (s == null || s.isBlank()) return Double.NaN;
        try { return Double.parseDouble(s.trim().split("[ ;]")[0].replace(",", ".")); } catch (NumberFormatException e) { return Double.NaN; }
    }
    private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }

    // ------------------------------------------------------------------ geometry helpers

    public static boolean inside(double[] xs, double[] zs, double x, double z) {
        boolean in = false;
        for (int i = 0, j = xs.length - 1; i < xs.length; j = i++)
            if ((zs[i] > z) != (zs[j] > z) && x < (xs[j] - xs[i]) * (z - zs[i]) / (zs[j] - zs[i]) + xs[i]) in = !in;
        return in;
    }

    public static double distToPolyline(double[] xs, double[] zs, double x, double z, boolean closed) {
        double best = Double.MAX_VALUE;
        int n = xs.length, segs = closed ? n : n - 1;
        for (int i = 0; i < segs; i++) {
            int j = (i + 1) % n;
            double dx = xs[j] - xs[i], dz = zs[j] - zs[i], len = dx * dx + dz * dz;
            double t = len == 0 ? 0 : Math.max(0, Math.min(1, ((x - xs[i]) * dx + (z - zs[i]) * dz) / len));
            double px = xs[i] + t * dx - x, pz = zs[i] + t * dz - z;
            best = Math.min(best, px * px + pz * pz);
        }
        return Math.sqrt(best);
    }
}
