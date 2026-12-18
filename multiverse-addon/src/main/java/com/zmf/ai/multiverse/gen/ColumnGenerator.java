package com.zmf.ai.multiverse.gen;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderGetter;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.NoiseColumn;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.level.Level;

import java.util.EnumSet;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/**
 * Base for the multiverse's column-based generators (Earth-Prime, planets, server clones):
 * each column of a chunk is written by {@link #fill}, straight into the chunk sections.
 * No vanilla structures (villages etc.) are placed; subclasses opt in to biome decoration.
 */
public abstract class ColumnGenerator extends ChunkGenerator {
    /** The world seed, known once the first chunk is generated (used by queries that get no seed). */
    protected volatile long worldSeed;

    protected ColumnGenerator(BiomeSource biomes) { super(biomes); }

    /** Writes one column. {@code w} accepts any y inside the dimension. Returns the surface y. */
    protected abstract int fill(int x, int z, Column w, long seed);
    /** Surface y without writing (for spawn search and structure queries). */
    protected abstract int surface(int x, int z, long seed);
    protected abstract BlockState fluid();
    protected abstract int fluidLevel();
    protected boolean decorate() { return false; }

    /** A column writer bound to one chunk. */
    public static final class Column {
        final ChunkAccess chunk; int lx, lz; final int minY, maxY;
        Column(ChunkAccess c) { chunk = c; minY = c.getMinY(); maxY = c.getMinY() + c.getHeight() - 1; }
        public int minY() { return minY; }
        public int maxY() { return maxY; }
        public void set(int y, BlockState s) {
            if (y < minY || y > maxY || s.isAir()) return;
            LevelChunkSection sec = chunk.getSection(chunk.getSectionIndex(y));
            sec.setBlockState(lx, y & 15, lz, s, false);
        }
        public void fill(int fromY, int toY, BlockState s) {
            fromY = Math.max(minY, fromY); toY = Math.min(maxY, toY);
            for (int y = fromY; y <= toY; y++) set(y, s);
        }
        public void clear(int y) {
            if (y < minY || y > maxY) return;
            chunk.getSection(chunk.getSectionIndex(y)).setBlockState(lx, y & 15, lz, Blocks.AIR.defaultBlockState(), false);
        }
    }

    @Override
    public CompletableFuture<ChunkAccess> buildTerrain(ChunkAccess chunk, Blender blender, RandomState random, StructureManager structures, WorldGenRegion region, Set<Holder<Biome>> biomes) {
        long seed = region.getSeed();
        worldSeed = seed;
        ChunkPos pos = chunk.getPos();
        Column col = new Column(chunk);
        beginChunk(pos, seed);
        for (int lx = 0; lx < 16; lx++) for (int lz = 0; lz < 16; lz++) {
            col.lx = lx; col.lz = lz;
            fill(pos.getMinBlockX() + lx, pos.getMinBlockZ() + lz, col, seed);
        }
        for (LevelChunkSection s : chunk.getSections()) s.recalcBlockCounts();
        Heightmap.primeHeightmaps(chunk, EnumSet.of(Heightmap.Types.OCEAN_FLOOR_WG, Heightmap.Types.WORLD_SURFACE_WG));
        return CompletableFuture.completedFuture(chunk);
    }

    /** Called once per chunk before its columns (e.g. to prefetch map data). */
    protected void beginChunk(ChunkPos pos, long seed) {}

    @Override
    public CompletableFuture<ChunkAccess> createStructures(HolderGetter.Provider registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk, StructureTemplateManager templates, ResourceKey<Level> level) {
        return CompletableFuture.completedFuture(chunk);
    }

    @Override public void createReferences(WorldGenLevel level, StructureManager structures, ChunkAccess chunk) {}

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
        if (decorate()) super.applyBiomeDecoration(level, chunk, structures);
    }

    @Override public void spawnOriginalMobs(WorldGenRegion region) {}

    @Override public int getSeaLevel() { return fluidLevel(); }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        NoiseColumn c = new NoiseColumn(level.getMinY(), level.getHeight());
        int s = surface(x, z, worldSeed);
        for (int y = level.getMinY(); y <= Math.min(s, level.getMaxY()); y++) c.setSolid(y - level.getMinY());
        if (!fluid().isAir()) for (int y = s + 1; y <= Math.min(fluidLevel(), level.getMaxY()); y++) c.setFluid(y - level.getMinY(), fluid());
        return c;
    }
}
