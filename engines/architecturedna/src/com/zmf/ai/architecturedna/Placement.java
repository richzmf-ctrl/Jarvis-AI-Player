package com.zmf.ai.architecturedna;

/** One block to place (role != "air") or clear (role == "air") at a position relative to the build origin. */
public record Placement(int dx, int dy, int dz, String role, int stage) {
    public boolean isClear() { return "air".equals(role); }
}
