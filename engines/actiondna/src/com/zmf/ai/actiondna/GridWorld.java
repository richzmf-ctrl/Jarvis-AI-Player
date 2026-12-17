package com.zmf.ai.actiondna;

import java.util.HashMap;
import java.util.Map;

/**
 * Simple sparse in-memory world. Used by unit tests and by the blueprint previewer;
 * everything not set is air above `groundY` and stone at/below it.
 */
public final class GridWorld implements WorldView {
    private final Map<Long, BlockInfo> blocks = new HashMap<>();
    private final int groundY;

    public GridWorld(int groundY) { this.groundY = groundY; }

    public GridWorld set(int x, int y, int z, BlockInfo b) { blocks.put(new Pos(x, y, z).pack(), b); return this; }
    public GridWorld fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockInfo b) {
        for (int x = Math.min(x1, x2); x <= Math.max(x1, x2); x++)
            for (int y = Math.min(y1, y2); y <= Math.max(y1, y2); y++)
                for (int z = Math.min(z1, z2); z <= Math.max(z1, z2); z++) set(x, y, z, b);
        return this;
    }

    @Override public BlockInfo block(int x, int y, int z) {
        BlockInfo b = blocks.get(new Pos(x, y, z).pack());
        if (b != null) return b;
        return y <= groundY ? BlockInfo.solid("minecraft:stone", 1.5f) : BlockInfo.AIR;
    }
}
