package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.levelgen.Heightmap;

import java.util.function.Predicate;

/**
 * Walks to points on the surface in a chosen direction, avoiding areas already marked as
 * exhausted. Optionally stops as soon as a block signature (e.g. a village bell) is seen.
 */
public final class ExploreTask extends Task {
    private final int distance;
    private final Predicate<net.minecraft.world.level.block.state.BlockState> lookFor;
    private NavigateTask nav;
    private int legs;
    private boolean climbTried;
    private double angle = Double.NaN;
    private static double lastHeading = Double.NaN;
    public BlockPos found;

    public ExploreTask(int distance) { this(distance, null); }
    public ExploreTask(int distance, Predicate<net.minecraft.world.level.block.state.BlockState> lookFor) { this.distance = distance; this.lookFor = lookFor; }

    @Override public String describe() { return "Explore (" + distance + " blocks)"; }

    @Override
    protected Status run(Agent a) {
        if (lookFor != null && ticks % 20 == 1) {
            found = a.findBlock(lookFor, 64, 32, null);
            if (found != null) return Status.SUCCESS;
        }
        if (nav == null) {
            if (legs * 32 >= distance) return lookFor == null ? Status.SUCCESS : fail("not found within " + distance + " blocks");
            if (!climbTried && TravelTask.underground(a)) {
                // Underground (cave or a mine): get back to the surface first, digging/pillaring up.
                climbTried = true;
                a.rt.feed().log("explore", "Underground - climbing back to the surface first");
                nav = TravelTask.toSurfaceNav(a);
                return Status.RUNNING;
            }
            // Keep heading the same general way as the previous exploration, so repeated searches
            // cover new ground instead of circling the same area.
            if (Double.isNaN(angle)) angle = Double.isNaN(lastHeading) ? a.player().getRandom().nextDouble() * Math.PI * 2 : lastHeading;
            else angle += (a.player().getRandom().nextDouble() - 0.5) * 0.8;
            BlockPos here = a.player().blockPosition();
            lastHeading = angle;
            int tx = here.getX() + (int) (Math.cos(angle) * 32), tz = here.getZ() + (int) (Math.sin(angle) * 32);
            if (!a.level().hasChunk(tx >> 4, tz >> 4)) { tx = here.getX() + (int) (Math.cos(angle) * 16); tz = here.getZ() + (int) (Math.sin(angle) * 16); }
            int ty = a.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, tx, tz);
            nav = new NavigateTask(Goal.near(new Pos(tx, ty, tz), 4), "exploration waypoint", 3);
            legs++;
        }
        Status s = nav.tick(a);
        if (s != Status.RUNNING) {
            nav.stop(a); nav = null;
            if (s == Status.FAILURE) angle += Math.PI / 2; // blocked: turn
            else climbTried = false;
        }
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (nav != null) nav.stop(a); super.stop(a); }
}
