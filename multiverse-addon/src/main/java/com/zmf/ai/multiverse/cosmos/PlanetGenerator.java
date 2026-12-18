package com.zmf.ai.multiverse.cosmos;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.zmf.ai.multiverse.gen.ColumnGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

import java.util.function.BiConsumer;

/**
 * Procedural planet surfaces for the Sol Cosmos and universe-specific worlds: rolling terrain
 * (fractal value noise), impact craters with raised rims, wind dunes and optional liquid seas.
 * Real planets (Moon, Mars) are procedural, not elevation-accurate: real lunar/Martian
 * elevation maps are not used yet (documented limitation).
 */
public final class PlanetGenerator extends ColumnGenerator {
    public static final MapCodec<PlanetGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
            BlockState.CODEC.fieldOf("surface").forGetter(g -> g.surface),
            BlockState.CODEC.fieldOf("subsurface").forGetter(g -> g.subsurface),
            Codec.INT.fieldOf("base_height").forGetter(g -> g.base),
            Codec.DOUBLE.fieldOf("amplitude").forGetter(g -> g.amplitude),
            Codec.DOUBLE.fieldOf("crater_density").forGetter(g -> g.craters),
            Codec.DOUBLE.optionalFieldOf("dunes", 0.0).forGetter(g -> g.dunes),
            BlockState.CODEC.fieldOf("liquid").forGetter(g -> g.liquid),
            Codec.INT.fieldOf("liquid_level").forGetter(g -> g.liquidLevel)
    ).apply(i, PlanetGenerator::new));

    final BlockState surface, subsurface, liquid; final int base, liquidLevel; final double amplitude, craters, dunes;
    private final long salt;

    public PlanetGenerator(BiomeSource b, BlockState surface, BlockState subsurface, int base, double amplitude, double craters, double dunes, BlockState liquid, int liquidLevel) {
        super(b);
        this.surface = surface; this.subsurface = subsurface; this.base = base; this.amplitude = amplitude; this.craters = craters;
        this.dunes = dunes; this.liquid = liquid; this.liquidLevel = liquidLevel;
        this.salt = surface.getBlock().getDescriptionId().hashCode() * 0x9E3779B97F4A7C15L + base;
    }

    @Override protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }
    @Override public int getMinY() { return -64; }
    @Override public int getGenDepth() { return 384; }
    @Override protected BlockState fluid() { return liquid; }
    @Override protected int fluidLevel() { return liquid.isAir() ? -64 : liquidLevel; }

    // ---------------------------------------------------------------- noise

    static long hash(long seed, int x, int z) {
        long h = seed ^ (x * 0x632BE59BD9B4E019L) ^ (z * 0x9E3779B97F4A7C15L);
        h ^= h >>> 33; h *= 0xff51afd7ed558ccdL; h ^= h >>> 33; h *= 0xc4ceb9fe1a85ec53L; h ^= h >>> 33;
        return h;
    }
    static double rnd(long seed, int x, int z) { return (hash(seed, x, z) >>> 11) * 0x1.0p-53; }

    static double value(long seed, double x, double z) {
        int x0 = (int) Math.floor(x), z0 = (int) Math.floor(z);
        double fx = x - x0, fz = z - z0;
        fx = fx * fx * (3 - 2 * fx); fz = fz * fz * (3 - 2 * fz);
        double a = rnd(seed, x0, z0), b = rnd(seed, x0 + 1, z0), c = rnd(seed, x0, z0 + 1), d = rnd(seed, x0 + 1, z0 + 1);
        return (a + (b - a) * fx) * (1 - fz) + (c + (d - c) * fx) * fz;
    }

    static double fbm(long seed, double x, double z) {
        double sum = 0, amp = 1, norm = 0;
        for (int o = 0; o < 5; o++) { sum += amp * (value(seed + o * 1013, x, z) * 2 - 1); norm += amp; amp *= 0.5; x *= 2.03; z *= 2.03; }
        return sum / norm;
    }

    /** Terrain height (double) at a block column. */
    public double height(int x, int z, long seed) {
        long s = seed ^ salt;
        double h = base + amplitude * fbm(s, x / 220.0, z / 220.0);
        if (dunes > 0) h += dunes * 4 * Math.sin((x + 30 * fbm(s + 7, x / 90.0, z / 90.0)) / 11.0);
        if (craters > 0) {
            // craters live on a 128-block grid; each cell has one crater with probability = density
            int cs = 128, gx = Math.floorDiv(x, cs), gz = Math.floorDiv(z, cs);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                int cx0 = gx + dx, cz0 = gz + dz;
                if (rnd(s + 99, cx0, cz0) > craters) continue;
                double r = 6 + rnd(s + 5, cx0, cz0) * 44;
                double ccx = cx0 * cs + rnd(s + 1, cx0, cz0) * cs, ccz = cz0 * cs + rnd(s + 2, cx0, cz0) * cs;
                double d = Math.hypot(x - ccx, z - ccz) / r;
                if (d < 1) h -= r * 0.35 * (1 - d * d);                 // bowl
                else if (d < 1.4) h += r * 0.09 * (1 - (d - 1) / 0.4);  // raised rim
            }
        }
        return h;
    }

    @Override protected int surface(int x, int z, long seed) { return (int) Math.round(height(x, z, seed)); }

    @Override
    protected int fill(int x, int z, Column w, long seed) {
        int y = Math.max(w.minY() + 2, Math.min(w.maxY() - 1, surface(x, z, seed)));
        w.set(w.minY(), Blocks.BEDROCK.defaultBlockState());
        w.fill(w.minY() + 1, y - 4, subsurface.is(Blocks.AMETHYST_BLOCK) && Math.floorMod(x * 7 + z * 13 + y, 23) != 0 ? Blocks.CALCITE.defaultBlockState() : subsurface);
        w.fill(y - 3, y - 1, subsurface);
        w.set(y, surface);
        if (!liquid.isAir() && y < liquidLevel) w.fill(y + 1, liquidLevel, liquid);
        return y;
    }

    @Override
    public void addDebugScreenInfo(BiConsumer<String, String> out, RandomState random, BlockPos pos, SamplerContext ctx) {
        out.accept("Planet", "surface " + surface(pos.getX(), pos.getZ(), worldSeed));
    }
}
