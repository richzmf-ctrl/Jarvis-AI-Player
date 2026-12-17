package com.zmf.ai.actiondna;

public interface Goal {
    boolean reached(Pos feet);
    double heuristic(Pos feet);

    static Goal block(Pos target) {
        return new Goal() {
            public boolean reached(Pos p) { return p.equals(target); }
            public double heuristic(Pos p) { return octile(p, target); }
            public String toString() { return "block " + target; }
        };
    }

    /** Within `radius` blocks (horizontal) and 2 blocks vertical of target. */
    static Goal near(Pos target, double radius) {
        return new Goal() {
            public boolean reached(Pos p) {
                double dx = p.x() - target.x(), dz = p.z() - target.z();
                return dx * dx + dz * dz <= radius * radius && Math.abs(p.y() - target.y()) <= 2;
            }
            public double heuristic(Pos p) { return Math.max(0, octile(p, target) - radius); }
            public String toString() { return "near " + target + " r=" + radius; }
        };
    }

    /** Close enough to interact with (mine / use) the target block from the player's eyes. */
    static Goal interact(Pos target, double reach) {
        return new Goal() {
            public boolean reached(Pos p) {
                if (p.equals(target) || p.up().equals(target)) return false;
                return target.distSq(p.x() + 0.5, p.y() + 1.62, p.z() + 0.5) <= reach * reach;
            }
            public double heuristic(Pos p) { return Math.max(0, octile(p, target) - reach + 1); }
            public String toString() { return "interact " + target; }
        };
    }

    static double octile(Pos a, Pos b) {
        int dx = Math.abs(a.x() - b.x()), dz = Math.abs(a.z() - b.z()), dy = Math.abs(a.y() - b.y());
        int mn = Math.min(dx, dz), mx = Math.max(dx, dz);
        return mx - mn + mn * 1.4142 + dy * 1.2;
    }
}
