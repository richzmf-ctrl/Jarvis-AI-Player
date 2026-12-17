package com.zmf.ai.architecturedna;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Rasterises a blueprint at a given scale into ordered placements (bottom-up, stage by stage). */
public final class BlueprintCompiler {
    private BlueprintCompiler() {}

    public static List<Placement> compile(Blueprint bp, int scale) {
        int s = Math.max(bp.minScale, Math.min(bp.maxScale, scale));
        Map<Long, Placement> out = new LinkedHashMap<>();
        for (int si = 0; si < bp.stages.size(); si++) {
            for (Blueprint.Part p : bp.stages.get(si).parts) emit(out, p, s, si);
        }
        List<Placement> list = new ArrayList<>(out.values());
        list.sort(Comparator.comparingInt(Placement::stage).thenComparingInt(Placement::dy)
                .thenComparing(Placement::isClear, Comparator.reverseOrder())
                .thenComparingInt(Placement::dx).thenComparingInt(Placement::dz));
        return list;
    }

    private static void put(Map<Long, Placement> out, int x, int y, int z, String role, int stage) {
        long k = (((long) x & 0xFFFFF) << 40) | (((long) y & 0xFFFFF) << 20) | ((long) z & 0xFFFFF);
        out.put(k, new Placement(x, y, z, role, stage));
    }

    private static void emit(Map<Long, Placement> out, Blueprint.Part p, int s, int stage) {
        // positions and horizontal sizes scale; vertical sizes scale too, but shells stay 1 thick
        int x0 = p.x * s, z0 = p.z * s, y0 = p.y * s;
        int w = Math.max(1, p.w * s), d = Math.max(1, p.d * s), h = Math.max(1, p.h * s);
        if (p.shape.equals("pillar") || p.shape.equals("single") || p.shape.equals("door")) { w = Math.max(1, p.w); d = Math.max(1, p.d); }
        if (p.shape.equals("door")) h = 2;
        if (p.shape.equals("single")) { h = Math.max(1, p.h); }
        switch (p.shape) {
            case "floor", "platform" -> { for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) put(out, x0 + x, y0, z0 + z, p.role, stage); }
            case "box" -> box(out, x0, y0, z0, w, h, d, p.role, stage, false);
            case "hollow_box" -> box(out, x0, y0, z0, w, h, d, p.role, stage, true);
            case "clear" -> { for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) put(out, x0 + x, y0 + y, z0 + z, "air", stage); }
            case "walls" -> {
                for (int y = 0; y < h; y++) for (int x = 0; x < w; x++) for (int z = 0; z < d; z++)
                    if (x == 0 || z == 0 || x == w - 1 || z == d - 1) put(out, x0 + x, y0 + y, z0 + z, p.role, stage);
            }
            case "roof_flat" -> { for (int x = -1; x <= w; x++) for (int z = -1; z <= d; z++) put(out, x0 + x, y0, z0 + z, p.role, stage); }
            case "roof_pyramid" -> {
                int layer = 0;
                for (int lx = -1, lz = -1, lw = w + 2, ld = d + 2; lw > 0 && ld > 0; lx++, lz++, lw -= 2, ld -= 2, layer++) {
                    for (int x = 0; x < lw; x++) for (int z = 0; z < ld; z++)
                        if (x == 0 || z == 0 || x == lw - 1 || z == ld - 1 || lw <= 2 || ld <= 2) put(out, x0 + lx + x, y0 + layer, z0 + lz + z, p.role, stage);
                }
            }
            case "pillar", "single" -> { for (int x = 0; x < w; x++) for (int z = 0; z < d; z++) for (int y = 0; y < h; y++) put(out, x0 + x, y0 + y, z0 + z, p.role, stage); }
            case "door" -> { for (int y = 0; y < 2; y++) put(out, x0, y0 + y, z0, "air", stage); }
            case "window_row" -> {
                int len = Math.max(w, d);
                boolean alongX = w >= d;
                int sp = Math.max(2, p.spacing);
                for (int i = 1; i < len - 1; i += sp)
                    for (int y = 0; y < h; y++) put(out, x0 + (alongX ? i : 0), y0 + y, z0 + (alongX ? 0 : i), p.role, stage);
            }
            case "stairs_up" -> {
                // a 1-wide staircase rising along +x (or +z) using full blocks as steps, clearing headroom
                boolean alongX = !"north".equals(p.facing) && !"south".equals(p.facing);
                for (int i = 0; i < h; i++) {
                    int sx = x0 + (alongX ? i : 0), sz = z0 + (alongX ? 0 : i);
                    put(out, sx, y0 + i, sz, p.role, stage);
                    for (int c = 1; c <= 3; c++) put(out, sx, y0 + i + c, sz, "air", stage);
                }
            }
            default -> throw new IllegalArgumentException("unknown shape " + p.shape);
        }
    }

    private static void box(Map<Long, Placement> out, int x0, int y0, int z0, int w, int h, int d, String role, int stage, boolean hollow) {
        for (int x = 0; x < w; x++) for (int y = 0; y < h; y++) for (int z = 0; z < d; z++) {
            boolean shell = x == 0 || y == 0 || z == 0 || x == w - 1 || y == h - 1 || z == d - 1;
            if (!hollow || shell) put(out, x0 + x, y0 + y, z0 + z, role, stage);
            else put(out, x0 + x, y0 + y, z0 + z, "air", stage);
        }
    }
}
