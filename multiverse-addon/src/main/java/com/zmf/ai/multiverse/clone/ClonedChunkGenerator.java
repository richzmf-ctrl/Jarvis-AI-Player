package com.zmf.ai.multiverse.clone;

import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.zmf.ai.multiverse.gen.ColumnGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.densityfunction.SamplerContext;

import java.util.List;
import java.util.function.BiConsumer;

/**
 * Builds a single-player universe from a capture: every captured chunk is reproduced block for
 * block; areas that were never captured are empty void. Containers' contents, signs' text and
 * entities are not part of a capture (the server never sent them, or they are not blocks).
 */
public final class ClonedChunkGenerator extends ColumnGenerator {
    public static final MapCodec<ClonedChunkGenerator> CODEC = RecordCodecBuilder.mapCodec(i -> i.group(
            BiomeSource.CODEC.fieldOf("biome_source").forGetter(ChunkGenerator::getBiomeSource),
            Codec.STRING.fieldOf("capture").forGetter(g -> g.capture)
    ).apply(i, ClonedChunkGenerator::new));

    final String capture;
    private final ThreadLocal<List<CloneStore.Section>> current = new ThreadLocal<>();
    private final ThreadLocal<BlockState[][]> palettes = new ThreadLocal<>();

    public ClonedChunkGenerator(BiomeSource b, String capture) { super(b); this.capture = capture; }

    @Override protected MapCodec<? extends ChunkGenerator> codec() { return CODEC; }
    @Override public int getMinY() { return -64; }
    @Override public int getGenDepth() { return 384; }
    @Override protected BlockState fluid() { return Blocks.AIR.defaultBlockState(); }
    @Override protected int fluidLevel() { return -64; }

    @Override
    protected void beginChunk(ChunkPos pos, long seed) {
        CompoundTag c = CloneStore.chunk(capture, pos.x(), pos.z());
        List<CloneStore.Section> secs = c == null ? List.of() : CloneStore.sections(c);
        current.set(secs);
        BlockState[][] pals = new BlockState[secs.size()][];
        for (int i = 0; i < secs.size(); i++) {
            String[] p = secs.get(i).palette();
            pals[i] = new BlockState[p.length];
            for (int j = 0; j < p.length; j++) pals[i][j] = CloneStore.state(p[j]);
        }
        palettes.set(pals);
    }

    @Override
    protected int fill(int x, int z, Column w, long seed) {
        List<CloneStore.Section> secs = current.get();
        BlockState[][] pals = palettes.get();
        int top = w.minY() - 1, lx = x & 15, lz = z & 15;
        for (int i = 0; i < secs.size(); i++) {
            CloneStore.Section s = secs.get(i);
            short[] idx = s.indices();
            if (idx.length != 4096) continue;
            for (int ly = 0; ly < 16; ly++) {
                BlockState st = pals[i][Math.min(pals[i].length - 1, idx[ly << 8 | lz << 4 | lx] & 0xffff)];
                if (st.isAir()) continue;
                int y = s.sectionY() * 16 + ly;
                w.set(y, st);
                top = Math.max(top, y);
            }
        }
        return top;
    }

    @Override
    protected int surface(int x, int z, long seed) {
        CompoundTag c = CloneStore.chunk(capture, x >> 4, z >> 4);
        if (c == null) return getMinY() - 1;
        int top = getMinY() - 1;
        for (CloneStore.Section s : CloneStore.sections(c)) {
            for (int ly = 0; ly < 16; ly++) {
                String p = s.palette()[Math.min(s.palette().length - 1, s.indices()[ly << 8 | (z & 15) << 4 | (x & 15)] & 0xffff)];
                if (!CloneStore.state(p).isAir()) top = Math.max(top, s.sectionY() * 16 + ly);
            }
        }
        return top;
    }

    @Override
    public void addDebugScreenInfo(BiConsumer<String, String> out, RandomState random, BlockPos pos, SamplerContext ctx) {
        out.accept("Universe clone", capture);
    }
}
