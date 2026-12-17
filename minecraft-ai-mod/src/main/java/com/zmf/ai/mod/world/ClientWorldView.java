package com.zmf.ai.mod.world;

import com.zmf.ai.actiondna.BlockInfo;
import com.zmf.ai.actiondna.WorldView;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;

/** ActionDNA view of the loaded client world. Unloaded chunks are reported as impassable. */
public final class ClientWorldView implements WorldView {
    private final ClientLevel level;
    private final Map<BlockState, BlockInfo> cache = new HashMap<>();
    private final BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();

    public ClientWorldView(ClientLevel level) { this.level = level; }

    @Override public int minY() { return level.getMinY(); }
    @Override public int maxY() { return level.getMaxY(); }

    @Override
    public BlockInfo block(int x, int y, int z) {
        if (y < level.getMinY() || y > level.getMaxY()) return BlockInfo.AIR;
        if (!level.hasChunk(x >> 4, z >> 4)) return BlockInfo.UNLOADED;
        m.set(x, y, z);
        BlockState s = level.getBlockState(m);
        if (s.isAir()) return BlockInfo.AIR;
        BlockInfo cached = cache.get(s);
        if (cached != null) return cached;
        BlockInfo info = describe(s, m);
        // Shapes of most states don't depend on position; cache by state.
        cache.put(s, info);
        return info;
    }

    private BlockInfo describe(BlockState s, BlockPos pos) {
        String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString();
        boolean water = s.getFluidState().is(FluidTags.WATER);
        boolean lava = s.getFluidState().is(FluidTags.LAVA);
        boolean noCollision = s.getCollisionShape(level, pos).isEmpty();
        boolean full = s.isCollisionShapeFullBlock(level, pos);
        boolean climbable = s.is(BlockTags.CLIMBABLE);
        boolean dangerous = lava || s.is(Blocks.FIRE) || s.is(Blocks.SOUL_FIRE) || s.is(Blocks.MAGMA_BLOCK) || s.is(Blocks.CAMPFIRE)
                || s.is(Blocks.SOUL_CAMPFIRE) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.CACTUS) || s.is(Blocks.POWDER_SNOW)
                || s.is(Blocks.WITHER_ROSE) || s.is(Blocks.POINTED_DRIPSTONE);
        float hardness = s.getDestroySpeed(level, pos);
        boolean breakable = hardness >= 0 && !water && !lava;
        boolean solid = !noCollision && (full || !climbable);
        boolean passable = noCollision && !dangerous;
        boolean falling = s.getBlock() instanceof FallingBlock;
        return new BlockInfo(id, solid, passable, water, lava, climbable, dangerous, hardness, breakable, falling);
    }
}
