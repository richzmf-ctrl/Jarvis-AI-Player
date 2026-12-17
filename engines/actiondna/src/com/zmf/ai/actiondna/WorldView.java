package com.zmf.ai.actiondna;

/** Read-only view of the world used by pathfinding and site selection. */
public interface WorldView {
    BlockInfo block(int x, int y, int z);
    default BlockInfo block(Pos p) { return block(p.x(), p.y(), p.z()); }
    default int minY() { return -64; }
    default int maxY() { return 320; }
}
