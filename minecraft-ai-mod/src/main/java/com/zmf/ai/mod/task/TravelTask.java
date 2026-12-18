package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.Heightmap;

/** Moves the player somewhere before other work: back to the surface, or to a work site. */
public final class TravelTask extends Task {
    private final NavigateTask nav;
    private final String label;

    private TravelTask(NavigateTask nav, String label) { this.nav = nav; this.label = label; }

    /** True when the player is in the overworld more than 3 blocks below the surface of its column. */
    public static boolean underground(Agent a) {
        if (a.level().dimension() != Level.OVERWORLD) return false;
        BlockPos at = a.player().blockPosition();
        return at.getY() < a.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ()) - 3;
    }

    static NavigateTask toSurfaceNav(Agent a) {
        BlockPos at = a.player().blockPosition();
        int surface = a.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
        return new NavigateTask(Goal.near(new Pos(at.getX(), surface, at.getZ()), 3), "the surface", 6);
    }

    public static TravelTask toSurface(Agent a) {
        BlockPos at = a.player().blockPosition();
        int surface = a.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
        return new TravelTask(new NavigateTask(Goal.near(new Pos(at.getX(), surface, at.getZ()), 3), "the surface", 6), "Climb to the surface");
    }

    public static TravelTask to(BlockPos p, double radius, String label) {
        return new TravelTask(new NavigateTask(Goal.near(new Pos(p.getX(), p.getY(), p.getZ()), radius), label, 8), "Go to " + label);
    }

    @Override public String describe() { return label + " > " + nav.describe(); }

    @Override protected Status run(Agent a) {
        Status s = nav.tick(a);
        if (s == Status.FAILURE) return fail(nav.failure());
        return s;
    }

    @Override public void stop(Agent a) { nav.stop(a); super.stop(a); }
}
