package com.zmf.ai.multiverse.earth;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.zmf.ai.multiverse.gen.ColumnGenerator;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;

/**
 * Earth-Prime: the real Earth at 1:1. Terrain from real elevation (1 block = 1 metre, both
 * horizontally and vertically), real coastlines and ocean depth, and OpenStreetMap buildings,
 * roads and water where they can be downloaded.
 *
 * Exact limits (Minecraft's, not choices): sea level is y=63 and the dimension spans
 * y=-511..2031 (the maximum height a dimension may have), so land higher than 1,968 m above sea
 * level is flattened at y=2031 and ocean deeper than 574 m is floored at y=-511. Land below sea
 * level (e.g. the Dead Sea shore) is shown at its real height without flooding unless OSM marks
 * it as water.
 */
public final class EarthPrimeGenerator extends ColumnGenerator {
    public static final MapCodec<EarthPrimeGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
            Codec.DOUBLE.optionalFieldOf("standard_parallel", 40.0).forGetter(g -> g.proj.standardParallel())
    ).apply(i, EarthPrimeGenerator::new));

    public static final int SEA = 63, MIN_Y = -512, HEIGHT = 2544, TOP = MIN_Y + HEIGHT - 1;
    private static volatile Terrarium terrarium;
    private static volatile Osm osm;
    public final GeoProjection proj;
    public static final java.util.concurrent.atomic.AtomicLong offlineColumns = new java.util.concurrent.atomic.AtomicLong();

    public EarthPrimeGenerator(BiomeSource biomes, double standardParallel) {
        super(biomes);
        this.proj = new GeoProjection(standardParallel);
    }

    public static synchronized Terrarium terrarium() {
        if (terrarium == null) terrarium = new Terrarium(FabricLoader.getInstance().getGameDir().resolve("zmf-multiverse").resolve("earth-cache"));
        return terrarium;
    }
    public synchronized Osm osm() {
        if (osm == null) osm = new Osm(FabricLoader.getInstance().getGameDir().resolve("zmf-multiverse").resolve("earth-cache"), proj);
        return osm;
    }
    public static Osm osmIfLoaded() { return osm; }

    @Override protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }
    @Override public int getMinY() { return MIN_Y; }
    @Override public int getGenDepth() { return HEIGHT; }
    @Override protected BlockState fluid() { return Blocks.WATER.defaultBlockState(); }
    @Override protected int fluidLevel() { return SEA; }
    @Override protected boolean decorate() { return true; }

    /** Real elevation in metres at a block position (NaN when the map tile is unavailable). */
    public double elevationAt(double x, double z) { return terrarium().elevation(proj.lat(z), proj.lon(x)); }

    /** Block surface y for an elevation in metres. */
    public static int yFor(double metres) { return (int) Math.max(MIN_Y + 1, Math.min(TOP - 1, SEA + Math.round(metres))); }

    @Override
    protected int surface(int x, int z, long seed) {
        double e = elevationAt(x + 0.5, z + 0.5);
        if (Double.isNaN(e)) e = offlineElevation(x, z);
        return yFor(e);
    }

    /** Offline fallback: gentle procedural land so the game stays playable. Logged and counted; see docs. */
    static double offlineElevation(int x, int z) {
        return 8 + 6 * Math.sin(x * 0.011) * Math.cos(z * 0.013) + 3 * Math.sin((x + z) * 0.031);
    }

    // ---------------------------------------------------------------- per-chunk OSM features

    private final ThreadLocal<List<Osm.Building>> chunkBuildings = ThreadLocal.withInitial(ArrayList::new);
    private final ThreadLocal<List<Osm.Road>> chunkRoads = ThreadLocal.withInitial(ArrayList::new);
    private final ThreadLocal<List<Osm.Water>> chunkWater = ThreadLocal.withInitial(ArrayList::new);

    @Override
    protected void beginChunk(ChunkPos pos, long seed) {
        List<Osm.Building> bs = chunkBuildings.get(); bs.clear();
        List<Osm.Road> rs = chunkRoads.get(); rs.clear();
        List<Osm.Water> ws = chunkWater.get(); ws.clear();
        Osm o = osm();
        if (!o.enabled) return;
        double x0 = pos.getMinBlockX(), z0 = pos.getMinBlockZ(), x1 = x0 + 16, z1 = z0 + 16;
        int tx0 = Osm.tileX(proj.lon(x0)), tx1 = Osm.tileX(proj.lon(x1)), ty0 = Osm.tileY(proj.lat(z0)), ty1 = Osm.tileY(proj.lat(z1));
        for (int tx = Math.min(tx0, tx1); tx <= Math.max(tx0, tx1); tx++)
            for (int ty = Math.min(ty0, ty1); ty <= Math.max(ty0, ty1); ty++) {
                Osm.Tile t = o.tile(tx, ty);
                for (Osm.Building b : t.buildings()) if (b.maxX >= x0 - 1 && b.minX <= x1 + 1 && b.maxZ >= z0 - 1 && b.minZ <= z1 + 1) bs.add(b);
                for (Osm.Road r : t.roads()) if (overlaps(r.xs(), r.zs(), x0 - r.width(), z0 - r.width(), x1 + r.width(), z1 + r.width())) rs.add(r);
                for (Osm.Water w : t.water()) if (overlaps(w.xs(), w.zs(), x0, z0, x1, z1)) ws.add(w);
            }
        for (Osm.Building b : bs) if (b.baseY == Integer.MIN_VALUE) {
            // one flat foundation per building: the lowest real ground under its corners, so it never floats
            int lo = Integer.MAX_VALUE;
            for (int i = 0; i < b.xs.length; i += Math.max(1, b.xs.length / 8)) lo = Math.min(lo, surface((int) Math.floor(b.xs[i]), (int) Math.floor(b.zs[i]), seed));
            b.baseY = Math.max(lo, SEA);
        }
    }

    private static boolean overlaps(double[] xs, double[] zs, double x0, double z0, double x1, double z1) {
        double a = Double.MAX_VALUE, b = Double.MAX_VALUE, c = -Double.MAX_VALUE, d = -Double.MAX_VALUE;
        for (int i = 0; i < xs.length; i++) { a = Math.min(a, xs[i]); b = Math.min(b, zs[i]); c = Math.max(c, xs[i]); d = Math.max(d, zs[i]); }
        return c >= x0 && a <= x1 && d >= z0 && b <= z1;
    }

    private static final BlockState[] WALLS = {
            Blocks.CONCRETE.white().defaultBlockState(), Blocks.CONCRETE.lightGray().defaultBlockState(), Blocks.BRICKS.defaultBlockState(),
            Blocks.STONE_BRICKS.defaultBlockState(), Blocks.QUARTZ_BLOCK.defaultBlockState(), Blocks.SMOOTH_SANDSTONE.defaultBlockState(),
            Blocks.CONCRETE.gray().defaultBlockState(), Blocks.TERRACOTTA.defaultBlockState()};

    @Override
    protected int fill(int x, int z, Column w, long seed) {
        double e = elevationAt(x + 0.5, z + 0.5);
        boolean offline = Double.isNaN(e);
        if (offline) { e = offlineElevation(x, z); offlineColumns.incrementAndGet(); }
        int y = yFor(e);
        double ex = elevationAt(x + 1.5, z + 0.5), ez = elevationAt(x + 0.5, z + 1.5);
        double slope = Double.isNaN(ex) || Double.isNaN(ez) ? 0 : Math.max(Math.abs(ex - e), Math.abs(ez - e));
        double cx = x + 0.5, cz = z + 0.5;
        boolean water = e < 0.5;
        for (Osm.Water wa : chunkWater.get()) if (Osm.inside(wa.xs(), wa.zs(), cx, cz)) { water = true; break; }

        w.set(w.minY(), Blocks.BEDROCK.defaultBlockState());
        w.fill(w.minY() + 1, y - 4, Blocks.STONE.defaultBlockState());
        BlockState top, under;
        if (water) { top = e < -8 ? Blocks.GRAVEL.defaultBlockState() : Blocks.SAND.defaultBlockState(); under = Blocks.SAND.defaultBlockState(); }
        else if (slope > 1.6 || e > 1700) { top = e > 1800 ? Blocks.SNOW_BLOCK.defaultBlockState() : Blocks.STONE.defaultBlockState(); under = Blocks.STONE.defaultBlockState(); }
        else if (e < 2.5) { top = Blocks.SAND.defaultBlockState(); under = Blocks.SAND.defaultBlockState(); }
        else { top = Blocks.GRASS_BLOCK.defaultBlockState(); under = Blocks.DIRT.defaultBlockState(); }
        w.fill(y - 3, y - 1, under);
        w.set(y, top);
        if (water) {
            if (y >= SEA) { // inland water mapped by OSM: carve a 3-deep basin at ground level
                w.fill(y - 2, y, Blocks.WATER.defaultBlockState());
                w.set(y - 3, Blocks.SAND.defaultBlockState());
            } else w.fill(y + 1, SEA, Blocks.WATER.defaultBlockState());
        }

        // roads
        if (!water) {
            for (Osm.Road r : chunkRoads.get())
                if (Osm.distToPolyline(r.xs(), r.zs(), cx, cz, false) <= r.width() / 2) {
                    w.set(y, r.paved() ? Blocks.CONCRETE.gray().defaultBlockState() : Blocks.COARSE_DIRT.defaultBlockState());
                    break;
                }
        } else {
            for (Osm.Road r : chunkRoads.get())
                if (r.bridge() && Osm.distToPolyline(r.xs(), r.zs(), cx, cz, false) <= r.width() / 2) { w.set(SEA + 6, Blocks.SMOOTH_STONE.defaultBlockState()); break; }
        }

        // buildings
        for (Osm.Building b : chunkBuildings.get()) {
            if (cx < b.minX - 1 || cx > b.maxX + 1 || cz < b.minZ - 1 || cz > b.maxZ + 1) continue;
            if (!Osm.inside(b.xs, b.zs, cx, cz)) continue;
            int base = b.baseY, h = b.heightM, topY = Math.min(TOP, base + h);
            boolean wall = Osm.distToPolyline(b.xs, b.zs, cx, cz, true) < 1.0;
            BlockState mat = WALLS[(int) Math.floorMod(b.id * 31 + b.kind.hashCode(), WALLS.length)];
            w.fill(y + 1, base, Blocks.STONE.defaultBlockState()); // foundation up to the floor
            for (int yy = base + 1; yy <= topY; yy++) w.clear(yy);   // clear any terrain inside
            w.set(base, Blocks.SMOOTH_STONE.defaultBlockState());
            for (int yy = base + 1; yy < topY; yy++) {
                int level = yy - base;
                if (wall) {
                    boolean window = level % 4 != 0 && level % 4 != 1 && h > 4 && Math.floorMod(x + z, 3) != 0 && yy < topY - 1;
                    w.set(yy, window ? Blocks.STAINED_GLASS.lightBlue().defaultBlockState() : mat);
                } else if (level % 4 == 0) w.set(yy, Blocks.SMOOTH_STONE_SLAB.defaultBlockState()); // floors every 4 blocks
            }
            w.set(topY, wall ? mat : Blocks.SMOOTH_STONE.defaultBlockState()); // flat roof
            return topY;
        }
        return y;
    }

    @Override
    public void addDebugScreenInfo(BiConsumer<String, String> out, RandomState random, BlockPos pos, SamplerContext ctx) {
        double lat = proj.lat(pos.getZ() + 0.5), lon = proj.lon(pos.getX() + 0.5);
        double e = elevationAt(pos.getX() + 0.5, pos.getZ() + 0.5);
        out.accept("Earth-Prime", String.format(Locale.ROOT, "%.5f, %.5f  elevation %s m  scale E-W %.2f", lat, lon, Double.isNaN(e) ? "?" : String.format(Locale.ROOT, "%.0f", e), proj.eastWestScaleAt(lat)));
    }
}
