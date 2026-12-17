package com.zmf.ai.actiondna;

public record Pos(int x, int y, int z) {
    public Pos offset(int dx, int dy, int dz) { return new Pos(x + dx, y + dy, z + dz); }
    public Pos up() { return offset(0, 1, 0); }
    public Pos down() { return offset(0, -1, 0); }
    public double dist(Pos o) { double dx = x - o.x, dy = y - o.y, dz = z - o.z; return Math.sqrt(dx * dx + dy * dy + dz * dz); }
    public double distSq(double ox, double oy, double oz) { double dx = x + 0.5 - ox, dy = y + 0.5 - oy, dz = z + 0.5 - oz; return dx * dx + dy * dy + dz * dz; }
    public int manhattan(Pos o) { return Math.abs(x - o.x) + Math.abs(y - o.y) + Math.abs(z - o.z); }
    public long pack() { return ((long) (x & 0x3FFFFFF) << 38) | ((long) (z & 0x3FFFFFF) << 12) | (y & 0xFFF); }
    @Override public String toString() { return x + "," + y + "," + z; }
}
