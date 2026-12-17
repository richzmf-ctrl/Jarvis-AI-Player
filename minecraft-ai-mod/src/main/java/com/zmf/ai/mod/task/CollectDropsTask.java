package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.world.entity.item.ItemEntity;

import java.util.List;

/** Walks over nearby dropped items so they are picked up. */
public final class CollectDropsTask extends Task {
    private final double radius;
    private final int maxTicks;
    private NavigateTask nav;
    private ItemEntity targetEntity;

    public CollectDropsTask(double radius, int maxTicks) { this.radius = radius; this.maxTicks = maxTicks; }

    @Override public String describe() { return "Collect dropped items"; }

    @Override
    protected Status run(Agent a) {
        if (ticks > maxTicks) return Status.SUCCESS;
        if (targetEntity == null || !targetEntity.isAlive()) {
            List<ItemEntity> items = a.entities(ItemEntity.class, radius, e -> Math.abs(e.getY() - a.player().getY()) < 4);
            if (items.isEmpty()) return Status.SUCCESS;
            if (a.freeSlots() == 0) return Status.SUCCESS;
            targetEntity = items.get(0);
            var b = targetEntity.blockPosition();
            nav = new NavigateTask(Goal.near(new Pos(b.getX(), b.getY(), b.getZ()), 0.8), "dropped item", 3);
        }
        Status s = nav.tick(a);
        if (s != Status.RUNNING) { targetEntity = null; nav = null; if (s == Status.FAILURE) return Status.SUCCESS; }
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (nav != null) nav.stop(a); super.stop(a); }
}
