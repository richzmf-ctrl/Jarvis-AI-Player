package com.zmf.ai.mod.task;

import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;

/** Places a work station next to the player unless one is already within reach. */
public final class PlaceStationTask extends Task {
    private final String item;
    private PlaceBlockTask place;

    public PlaceStationTask(String item) { this.item = item; }

    @Override public String describe() { return "Place " + item.replace("minecraft:", "").replace('_', ' '); }

    @Override
    protected Status run(Agent a) {
        if (place == null) {
            if (a.findBlock(st -> Agent.id(st).equals(item), 6, 3, null) != null) return Status.SUCCESS;
            BlockPos spot = findSpot(a);
            if (spot == null) return fail("no free spot to place " + item);
            place = new PlaceBlockTask(spot, item);
        }
        Status s = place.tick(a);
        return s == Status.FAILURE ? fail(place.failure()) : s;
    }

    /** Air block next to the player, at foot level, with solid ground below it. */
    static BlockPos findSpot(Agent a) {
        BlockPos feet = a.player().blockPosition();
        for (int r = 1; r <= 3; r++) for (Direction d : Direction.Plane.HORIZONTAL) {
            for (int dy = 0; dy >= -1; dy--) {
                BlockPos p = feet.relative(d, r).above(dy);
                var st = a.level().getBlockState(p);
                var below = a.level().getBlockState(p.below());
                if (st.canBeReplaced() && st.getFluidState().isEmpty() && below.isCollisionShapeFullBlock(a.level(), p.below())
                        && !a.player().getBoundingBox().intersects(new net.minecraft.world.phys.AABB(p))) return p;
            }
        }
        return null;
    }

    @Override public void stop(Agent a) { if (place != null) place.stop(a); super.stop(a); }
}
