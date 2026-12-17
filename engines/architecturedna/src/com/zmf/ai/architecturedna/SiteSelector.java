package com.zmf.ai.architecturedna;

import com.zmf.ai.actiondna.BlockInfo;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.actiondna.WorldView;

/**
 * Finds a construction site near a point: scores candidate origins by terrain flatness,
 * leveling work, and hazards (water/lava/dangerous blocks), or for underground sites a
 * solid volume below the surface.
 */
public final class SiteSelector {
    public record Site(Pos origin, double score, int cutBlocks, int fillBlocks, String reason) {}

    private final WorldView w;
    public SiteSelector(WorldView w) { this.w = w; }

    public int surfaceY(int x, int z, int startY) {
        int y = Math.min(w.maxY() - 2, startY + 24);
        while (y > w.minY() && !w.block(x, y, z).solid() && !w.block(x, y, z).liquid()) y--;
        return y;
    }

    public Site find(Pos center, int radius, int width, int depth, String siteType, int step) {
        Site best = null;
        for (int ox = -radius; ox <= radius; ox += step) {
            for (int oz = -radius; oz <= radius; oz += step) {
                Site s = evaluate(center.x() + ox, center.z() + oz, center.y(), width, depth, siteType);
                if (s != null) {
                    double distPenalty = Math.sqrt(ox * ox + oz * oz) / (radius + 1.0) * 0.15;
                    s = new Site(s.origin(), s.score() - distPenalty, s.cutBlocks(), s.fillBlocks(), s.reason());
                    if (best == null || s.score() > best.score()) best = s;
                }
            }
        }
        return best;
    }

    Site evaluate(int x0, int z0, int yHint, int width, int depth, String siteType) {
        int n = 0; double sum = 0, sumSq = 0; int hazards = 0;
        int[][] hs = new int[width][depth];
        for (int x = 0; x < width; x++) for (int z = 0; z < depth; z++) {
            int y = surfaceY(x0 + x, z0 + z, yHint);
            BlockInfo top = w.block(x0 + x, y, z0 + z);
            if (top.liquid() || top.dangerous()) hazards++;
            hs[x][z] = y; sum += y; sumSq += (double) y * y; n++;
        }
        if (hazards > n / 10) return null;
        double mean = sum / n;
        double var = sumSq / n - mean * mean;
        int base = (int) Math.round(mean);
        int cut = 0, fill = 0;
        for (int[] row : hs) for (int y : row) { if (y > base) cut += y - base; else fill += base - y; }
        if ("underground".equals(siteType)) {
            int floor = base - 12;
            int solid = 0, total = 0;
            for (int x = 0; x < width; x += 2) for (int z = 0; z < depth; z += 2) for (int y = floor; y < floor + 6; y++) {
                total++; BlockInfo b = w.block(x0 + x, y, z0 + z);
                if (b.solid() && !b.dangerous()) solid++;
                if (b.liquid() || b.dangerous()) return null;
            }
            double sc = solid / (double) Math.max(1, total);
            return new Site(new Pos(x0, floor, z0), sc - hazards * 0.05, 0, 0, String.format("underground, %.0f%% solid rock", sc * 100));
        }
        double score = 1.0 / (1.0 + var) - (cut + fill) / (double) (n * 6) - hazards * 0.05;
        return new Site(new Pos(x0, base + 1, z0), score, cut, fill, String.format("variance %.1f, cut %d, fill %d", var, cut, fill));
    }
}
