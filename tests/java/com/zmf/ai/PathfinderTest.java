package com.zmf.ai;

import com.zmf.ai.actiondna.BlockInfo;
import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.GridWorld;
import com.zmf.ai.actiondna.MoveType;
import com.zmf.ai.actiondna.PathResult;
import com.zmf.ai.actiondna.PathSettings;
import com.zmf.ai.actiondna.Pathfinder;
import com.zmf.ai.actiondna.Pos;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PathfinderTest {
    static PathSettings noBreak() { PathSettings s = new PathSettings(); s.allowBreaking = false; s.allowPillaring = false; return s; }

    @Test void flatWalk() {
        GridWorld w = new GridWorld(63);
        PathResult r = new Pathfinder(w, noBreak()).find(new Pos(0, 64, 0), Goal.block(new Pos(10, 64, 5)));
        assertTrue(r.complete());
        assertEquals(new Pos(10, 64, 5), r.nodes().get(r.nodes().size() - 1).pos());
        assertTrue(r.nodes().size() <= 12, "diagonals should shorten the path");
    }

    @Test void stepsUpOneBlock() {
        GridWorld w = new GridWorld(63);
        w.fill(5, 64, -5, 20, 64, 5, BlockInfo.solid("minecraft:dirt", 0.5f));
        PathResult r = new Pathfinder(w, noBreak()).find(new Pos(0, 64, 0), Goal.block(new Pos(8, 65, 0)));
        assertTrue(r.complete());
        assertTrue(r.nodes().stream().anyMatch(n -> n.move() == MoveType.STEP_UP));
    }

    @Test void neverWalksThroughLava() {
        GridWorld w = new GridWorld(63);
        // lava moat across the direct line, with a gap at z=6
        for (int z = -20; z <= 20; z++) if (z != 6) w.set(5, 63, z, BlockInfo.lavaBlock());
        PathResult r = new Pathfinder(w, noBreak()).find(new Pos(0, 64, 0), Goal.block(new Pos(10, 64, 0)));
        assertTrue(r.complete());
        assertTrue(r.nodes().stream().noneMatch(n -> n.pos().x() == 5 && n.pos().z() != 6), "path must use the safe gap");
    }

    @Test void breaksThroughWallWhenAllowed() {
        GridWorld w = new GridWorld(63);
        // sealed stone room around the goal
        w.fill(8, 64, -2, 12, 67, 2, BlockInfo.solid("minecraft:stone", 1.5f));
        w.fill(9, 64, -1, 11, 65, 1, BlockInfo.AIR);
        PathResult blocked = new Pathfinder(w, noBreak()).find(new Pos(0, 64, 0), Goal.block(new Pos(10, 64, 0)));
        assertFalse(blocked.complete());
        PathSettings s = new PathSettings();
        PathResult r = new Pathfinder(w, s).find(new Pos(0, 64, 0), Goal.block(new Pos(10, 64, 0)));
        assertTrue(r.complete());
        assertTrue(r.nodes().stream().anyMatch(n -> n.move() == MoveType.BREAK_THROUGH));
    }

    @Test void safeDropOnly() {
        GridWorld w = new GridWorld(40);
        w.fill(-5, 41, -5, 3, 63, 5, BlockInfo.solid("minecraft:stone", 1.5f)); // cliff top at y=63
        PathResult r = new Pathfinder(w, noBreak()).find(new Pos(0, 64, 0), Goal.near(new Pos(10, 41, 0), 1.5));
        // a 22-block fall is not allowed and there is no water: no complete path
        assertFalse(r.complete());
    }

    @Test void interactGoalStopsWithinReach() {
        GridWorld w = new GridWorld(63);
        Pos ore = new Pos(6, 63, 0);
        PathResult r = new Pathfinder(w, noBreak()).find(new Pos(0, 64, 0), Goal.interact(ore, 4.5));
        assertTrue(r.complete());
        Pos end = r.nodes().get(r.nodes().size() - 1).pos();
        assertTrue(ore.distSq(end.x() + 0.5, end.y() + 1.62, end.z() + 0.5) <= 4.5 * 4.5);
    }
}
