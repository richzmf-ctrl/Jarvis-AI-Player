package com.zmf.ai.mod.task;

import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Places a work station next to the player unless one is already within reach. */
public final class PlaceStationTask extends Task {
    private final String item;
    private PlaceBlockTask place;
    private final java.util.Set<BlockPos> tried = new java.util.HashSet<>();
    private NavigateTask descend;

    public PlaceStationTask(String item) { this.item = item; }

    @Override public String describe() { return "Place " + item.replace("minecraft:", "").replace('_', ' '); }

    @Override
    protected Status run(Agent a) {
        if (descend != null) {
            Status d = descend.tick(a);
            if (d == Status.RUNNING) return d;
            descend.stop(a); descend = null;
        }
        if (place == null) {
            if (a.findBlock(st -> Agent.id(st).equals(item), 6, 3, null) != null) return Status.SUCCESS;
            BlockPos spot = findSpot(a, tried);
            if (spot == null) {
                if (tried.size() < 12 && a.player().blockPosition().getY() > groundY(a) + 1 && descendTries++ < 2) {
                    // Probably standing on a tree or a pillar: get down to the ground and try there.
                    BlockPos g = a.player().blockPosition();
                    descend = new NavigateTask(com.zmf.ai.actiondna.Goal.near(new com.zmf.ai.actiondna.Pos(g.getX(), groundY(a), g.getZ()), 2), "the ground", 3);
                    return Status.RUNNING;
                }
                return fail("no free spot to place " + item + " (" + tried.size() + " spots tried)");
            }
            tried.add(spot);
            place = new PlaceBlockTask(spot, item);
        }
        Status s = place.tick(a);
        if (s == Status.FAILURE) {
            // Try another spot (e.g. leaves blocking the view) before giving up.
            a.rt.feed().log("place", "Could not place " + item.replace("minecraft:", "") + " at " + place.describe() + ": " + place.failure() + " - trying another spot");
            place.stop(a); place = null;
            if (tried.size() >= 12) return fail("could not place " + item + " at any of " + tried.size() + " spots");
            return Status.RUNNING;
        }
        return s;
    }

    /** Air block next to the player, at foot level, with solid ground below it. */
    private int descendTries;

    private static int groundY(Agent a) {
        BlockPos g = a.player().blockPosition();
        int y = g.getY();
        while (y > a.level().getMinY() && !a.level().getBlockState(new BlockPos(g.getX(), y - 1, g.getZ())).isSolidRender()) y--;
        return y;
    }

    static BlockPos findSpot(Agent a) { return findSpot(a, java.util.Set.of()); }

    static BlockPos findSpot(Agent a, java.util.Set<BlockPos> exclude) {
        BlockPos feet = a.player().blockPosition();
        for (int r = 1; r <= 3; r++) for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int dy = 0; dy >= -1; dy--) {
                BlockPos p = feet.relative(d, r).above(dy);
                var st = a.level().getBlockState(p);
                var below = a.level().getBlockState(p.below());
                if (!exclude.contains(p) && st.canBeReplaced() && st.getFluidState().isEmpty() && below.isCollisionShapeFullBlock(a.level(), p.below())
                        && !a.player().getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p))) return p;
            }
        }
        return null;
    }

    @Override public void stop(Agent a) { if (place != null) place.stop(a); super.stop(a); }
}
