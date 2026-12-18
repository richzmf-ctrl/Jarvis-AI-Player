package com.zmf.ai.multiverse.earth;

import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Real-world elevation for Earth-Prime: Mapzen/AWS "Terrarium" tiles (public open data, no key,
 * no account), elevation in metres = R*256 + G + B/256 - 32768, including ocean bathymetry.
 * Tiles are downloaded once and cached on disk, so revisited areas work offline. When a tile
 * cannot be downloaded (no network), {@link #elevation} returns NaN and the generator uses its
 * documented offline fallback.
 */
public final class Terrarium {
    public static final String URL = "https://s3.amazonaws.com/elevation-tiles-prod/terrarium/%d/%d/%d.png";
    public static final int ZOOM = 15;

    private final Path cacheDir;
    private final HttpClient http;
    private final Map<Long, float[]> memory = new LinkedHashMap<>(64, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Long, float[]> e) { return size() > 96; }
    };
    private final ConcurrentHashMap<Long, CompletableFuture<float[]>> loading = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<Long, Long> failedUntil = new ConcurrentHashMap<>();
    public final AtomicLong downloads = new AtomicLong(), cacheHits = new AtomicLong(), failures = new AtomicLong();
    public volatile String lastError = "";
    public volatile boolean offline = Boolean.getBoolean("zmf.mv.offline");

    public Terrarium(Path cacheDir) {
        this.cacheDir = cacheDir;
        this.http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).proxy(ProxySelector.getDefault())
                .followRedirects(HttpClient.Redirect.NORMAL).build();
    }

    /** Zoom used where high-zoom tiles carry no data: open ocean (the set has flat 0 m tiles there; bathymetry lives at low zoom). */
    public static final int OCEAN_ZOOM = 10;
    private static final float[] FLAT = new float[0];

    /** Elevation in metres at a latitude/longitude (bilinear between tile pixels), or NaN if unavailable. */
    public double elevation(double lat, double lon) {
        double e = sample(lat, lon, ZOOM);
        if (e == FLAT_MARK) e = sample(lat, lon, OCEAN_ZOOM);
        return e == FLAT_MARK ? 0 : e;
    }

    private static final double FLAT_MARK = -1e9;

    private double sample(double lat, double lon, int zoom) {
        lat = Math.max(-85.05, Math.min(85.05, lat));
        double n = 1 << zoom;
        double fx = (lon + 180.0) / 360.0 * n * 256.0 - 0.5;
        double latR = Math.toRadians(lat);
        double fy = (1.0 - Math.log(Math.tan(latR) + 1.0 / Math.cos(latR)) / Math.PI) / 2.0 * n * 256.0 - 0.5;
        int px = (int) Math.floor(fx), py = (int) Math.floor(fy);
        double tx = fx - px, ty = fy - py;
        double a = pixel(zoom, px, py), b = pixel(zoom, px + 1, py), c = pixel(zoom, px, py + 1), d = pixel(zoom, px + 1, py + 1);
        if (a == FLAT_MARK || b == FLAT_MARK || c == FLAT_MARK || d == FLAT_MARK) return FLAT_MARK;
        if (Double.isNaN(a) || Double.isNaN(b) || Double.isNaN(c) || Double.isNaN(d)) return Double.isNaN(a) ? Double.NaN : a;
        return (a * (1 - tx) + b * tx) * (1 - ty) + (c * (1 - tx) + d * tx) * ty;
    }

    private double pixel(int zoom, int gx, int gy) {
        int n = 1 << zoom, size = n * 256;
        gx = Math.floorMod(gx, size);
        gy = Math.max(0, Math.min(size - 1, gy));
        float[] t = tile(zoom, gx >> 8, gy >> 8);
        if (t == FLAT) return zoom == ZOOM ? FLAT_MARK : 0;
        return t == null ? Double.NaN : t[(gy & 255) * 256 + (gx & 255)];
    }

    float[] tile(int zoom, int x, int y) {
        long key = (long) zoom << 58 | (long) x << 29 | (y & 0x1fffffffL);
        synchronized (memory) { float[] t = memory.get(key); if (t != null) return t; }
        Long until = failedUntil.get(key);
        if (until != null && System.currentTimeMillis() < until) return null;
        CompletableFuture<float[]> f = loading.computeIfAbsent(key, k -> CompletableFuture.supplyAsync(() -> load(zoom, x, y)));
        float[] t;
        try { t = f.join(); } catch (RuntimeException e) { t = null; }
        loading.remove(key, f);
        if (t == null) { failedUntil.put(key, System.currentTimeMillis() + 120_000); return null; }
        synchronized (memory) { memory.put(key, t); }
        return t;
    }

    private float[] load(int zoom, int x, int y) {
        Path file = cacheDir.resolve("terrarium").resolve(String.valueOf(zoom)).resolve(String.valueOf(x)).resolve(y + ".png");
        try {
            byte[] png;
            if (Files.isRegularFile(file)) { png = Files.readAllBytes(file); cacheHits.incrementAndGet(); }
            else {
                if (offline) { failures.incrementAndGet(); lastError = "offline mode"; return null; }
                HttpRequest req = HttpRequest.newBuilder(URI.create(String.format(URL, zoom, x, y))).timeout(Duration.ofSeconds(20))
                        .header("User-Agent", "ZMF-Multiverse/0.1 (Minecraft mod)").GET().build();
                HttpResponse<byte[]> r = http.send(req, HttpResponse.BodyHandlers.ofByteArray());
                if (r.statusCode() != 200) throw new IOException("HTTP " + r.statusCode());
                png = r.body();
                Files.createDirectories(file.getParent());
                Path tmp = file.resolveSibling(y + ".png.part");
                Files.write(tmp, png);
                Files.move(tmp, file, StandardCopyOption.REPLACE_EXISTING);
                downloads.incrementAndGet();
            }
            Png img = Png.decode(png);
            if (img.width != 256 || img.height != 256) throw new IOException("unexpected tile size");
            float[] e = new float[256 * 256];
            boolean flat = true;
            for (int i = 0; i < e.length; i++) { int c = img.rgb[i]; e[i] = (float) (((c >> 16) & 255) * 256 + ((c >> 8) & 255) + (c & 255) / 256.0 - 32768.0); if (e[i] != e[0]) flat = false; }
            return flat && zoom > OCEAN_ZOOM && Math.abs(e[0]) < 1 ? FLAT : e;
        } catch (IOException | InterruptedException e) {
            failures.incrementAndGet();
            lastError = e.toString();
            try { Files.deleteIfExists(file); } catch (IOException ignored) {}
            return null;
        }
    }
}
