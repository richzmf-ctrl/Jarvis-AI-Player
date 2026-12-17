package com.zmf.ai.actiondna;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * ZMF ActionDNA A* pathfinder over the block grid. Supports walking, diagonals (no corner
 * cutting), step-ups, safe drops, swimming, ladders/vines, breaking through soft obstacles,
 * pillaring with scaffold blocks and digging down. Never routes through lava, fire or other
 * dangerous blocks, never digs straight down into an unseen drop, and never breaks blocks
 * next to liquids (to avoid flooding).
 *
 * If the node budget runs out the best partial path (closest to the goal) is returned with
 * complete=false; the executor walks it and re-plans.
 */
public final class Pathfinder {
    private static final int[][] CARDINAL = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int[][] DIAGONAL = {{1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

    private final WorldView w;
    private final PathSettings s;

    public Pathfinder(WorldView world, PathSettings settings) { this.w = world; this.s = settings; }

    private static final class Node implements Comparable<Node> {
        final Pos pos; final MoveType move; final List<Pos> toBreak; final Pos placeAt;
        final Node parent; final double g, f; final int scaffoldUsed;
        Node(Pos pos, MoveType move, List<Pos> toBreak, Pos placeAt, Node parent, double g, double h, int scaffoldUsed) {
            this.pos = pos; this.move = move; this.toBreak = toBreak; this.placeAt = placeAt; this.parent = parent;
            this.g = g; this.f = g + h; this.scaffoldUsed = scaffoldUsed;
        }
        public int compareTo(Node o) { return Double.compare(f, o.f); }
    }

    public PathResult find(Pos start, Goal goal) {
        PriorityQueue<Node> open = new PriorityQueue<>();
        Map<Long, Double> best = new HashMap<>();
        Node startNode = new Node(start, MoveType.START, List.of(), null, null, 0, goal.heuristic(start), 0);
        open.add(startNode);
        best.put(start.pack(), 0.0);
        Node closest = startNode;
        double closestH = goal.heuristic(start);
        int expanded = 0;
        while (!open.isEmpty() && expanded < s.maxNodes) {
            Node cur = open.poll();
            if (cur.g > best.getOrDefault(cur.pos.pack(), Double.MAX_VALUE)) continue;
            expanded++;
            if (goal.reached(cur.pos)) return new PathResult(build(cur), true, expanded);
            double h = goal.heuristic(cur.pos);
            if (h < closestH) { closestH = h; closest = cur; }
            for (Node n : neighbors(cur, goal)) {
                long k = n.pos.pack();
                if (n.g < best.getOrDefault(k, Double.MAX_VALUE)) {
                    best.put(k, n.g);
                    open.add(n);
                }
            }
        }
        return new PathResult(build(closest), false, expanded);
    }

    private List<PathNode> build(Node end) {
        List<PathNode> out = new ArrayList<>();
        for (Node n = end; n != null; n = n.parent) out.add(new PathNode(n.pos, n.move, n.toBreak, n.placeAt));
        Collections.reverse(out);
        return out;
    }

    // ---------------- world predicates ----------------
    boolean passable(Pos p) { BlockInfo b = w.block(p); return b.passable() && !b.dangerous() && !b.lava(); }
    boolean solidGround(Pos p) { BlockInfo b = w.block(p); return b.solid() && !b.dangerous(); }
    boolean inWater(Pos p) { return w.block(p).water(); }
    boolean climbable(Pos p) { return w.block(p).climbable(); }

    /** Player can stand with feet at p. */
    boolean standable(Pos p) {
        if (p.y() <= w.minY() || p.y() + 1 >= w.maxY()) return false;
        if (!passable(p) || !passable(p.up())) return false;
        Pos below = p.down();
        BlockInfo b = w.block(below);
        if (b.dangerous() || b.lava()) return false;
        return b.solid() || inWater(p) || climbable(p) || b.water();
    }

    boolean breakableSafely(Pos p) {
        BlockInfo b = w.block(p);
        if (!s.allowBreaking || !b.breakable() || b.dangerous() || b.hardness() < 0 || b.hardness() > 50) return false;
        if (b.fallingBlock() && w.block(p.up()).solid()) return false; // would cascade
        // don't open liquids
        for (int[] d : new int[][]{{1, 0, 0}, {-1, 0, 0}, {0, 1, 0}, {0, 0, 1}, {0, 0, -1}}) {
            if (w.block(p.offset(d[0], d[1], d[2])).liquid()) return false;
        }
        return true;
    }

    double breakCost(Pos p) { return 2 + w.block(p).hardness() * s.breakCostPerHardness; }

    // ---------------- neighbour generation ----------------
    private List<Node> neighbors(Node cur, Goal goal) {
        List<Node> out = new ArrayList<>(16);
        Pos p = cur.pos;
        boolean swimming = inWater(p);

        for (int[] d : CARDINAL) {
            Pos t = p.offset(d[0], 0, d[1]);
            if (standable(t)) { add(out, cur, t, MoveType.WALK, swimming ? 2.5 : 1.0, List.of(), null, goal); continue; }
            // step up
            Pos up = t.up();
            if (standable(up) && passable(p.up().up())) {
                add(out, cur, up, MoveType.STEP_UP, 2.0, List.of(), null, goal);
            }
            // drop down
            if (passable(t) && passable(t.up())) {
                for (int k = 1; k <= Math.max(s.maxFall, 1) + (swimming ? 0 : 0); k++) {
                    Pos land = t.offset(0, -k, 0);
                    if (!passable(land)) break;
                    if (standable(land)) { add(out, cur, land, MoveType.DROP, 1.0 + 0.5 * k, List.of(), null, goal); break; }
                }
                // big drop into water is safe
                for (int k = s.maxFall + 1; k <= 20; k++) {
                    Pos land = t.offset(0, -k, 0);
                    BlockInfo b = w.block(land);
                    if (b.water()) { if (standable(land)) add(out, cur, land, MoveType.DROP, 3.0 + 0.2 * k, List.of(), null, goal); break; }
                    if (!b.passable()) break;
                }
            }
            // break through (feet and/or head blocked by breakable blocks)
            if (s.allowBreaking && solidGround(t.down())) {
                List<Pos> br = new ArrayList<>(2);
                double c = 1.0;
                boolean ok = true;
                for (Pos q : new Pos[]{t, t.up()}) {
                    if (passable(q)) continue;
                    if (!breakableSafely(q)) { ok = false; break; }
                    br.add(q); c += breakCost(q);
                }
                if (ok && !br.isEmpty() && !w.block(t.down()).dangerous()) add(out, cur, t, MoveType.BREAK_THROUGH, c, br, null, goal);
            }
        }
        for (int[] d : DIAGONAL) {
            Pos t = p.offset(d[0], 0, d[1]);
            Pos a = p.offset(d[0], 0, 0), b = p.offset(0, 0, d[1]);
            if (standable(t) && passable(a) && passable(a.up()) && passable(b) && passable(b.up()))
                add(out, cur, t, MoveType.DIAGONAL, swimming ? 3.5 : 1.4142, List.of(), null, goal);
        }
        // vertical: swim / climb
        Pos up = p.up();
        if ((swimming || climbable(p)) && passable(up.up()) && (standable(up) || inWater(up) || climbable(up)))
            add(out, cur, up, swimming ? MoveType.SWIM : MoveType.CLIMB, swimming ? 2.0 : 1.5, List.of(), null, goal);
        if (swimming && inWater(p.down()))
            add(out, cur, p.down(), MoveType.SWIM, 2.0, List.of(), null, goal);
        // pillar up with scaffold blocks
        if (s.allowPillaring && cur.scaffoldUsed < s.scaffoldBlocks && !swimming
                && solidGround(p.down()) && passable(up.up()) && passable(up)) {
            add(out, cur, up, MoveType.PILLAR_UP, 4.0, List.of(), p, goal, 1);
        }
        // dig down (only onto known solid ground two below, never into the unknown)
        Pos below = p.down();
        if (s.allowBreaking && !swimming && breakableSafely(below) && solidGround(below.down())
                && !w.block(below.down()).dangerous()) {
            add(out, cur, below, MoveType.DIG_DOWN, 1.5 + breakCost(below), List.of(below), null, goal);
        }
        return out;
    }

    private void add(List<Node> out, Node cur, Pos t, MoveType m, double cost, List<Pos> br, Pos place, Goal goal) {
        add(out, cur, t, m, cost, br, place, goal, 0);
    }

    private void add(List<Node> out, Node cur, Pos t, MoveType m, double cost, List<Pos> br, Pos place, Goal goal, int scaffold) {
        out.add(new Node(t, m, br, place, cur, cur.g + cost, goal.heuristic(t), cur.scaffoldUsed + scaffold));
    }
}
