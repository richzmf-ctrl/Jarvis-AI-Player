package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.mod.Agent;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/** Smaller objective tasks: return to base, follow a player, survive the night, wait. */
public final class MiscTasks {
    private MiscTasks() {}

    public static Task returnToBase(Agent a) {
        WorldMemory mem = a.rt.memory();
        if (mem == null || mem.base == null) return new FailTask("Return to base", "no base has been established in this world yet");
        if (!mem.base.dimension().equals(a.level().dimension().identifier().toString()))
            return new FailTask("Return to base", "the base is in " + mem.base.dimension() + "; dimension travel is not automated in V0.1.0");
        return new NavigateTask(Goal.near(new Pos(mem.base.x(), mem.base.y(), mem.base.z()), 3), "base", 30);
    }

    /** Follows a named (or the nearest) other player at a short distance until stopped. */
    public static final class Follow extends Task {
        private final String name;
        private NavigateTask nav;
        public Follow(String name) { this.name = name; }
        @Override public String describe() { return "Follow " + (name == null ? "nearest player" : name); }
        @Override protected Status run(Agent a) {
            var players = a.entities(AbstractClientPlayer.class, 64, p -> name == null || p.getName().getString().equalsIgnoreCase(name));
            if (players.isEmpty()) return fail("player not in view");
            var t = players.get(0);
            if (a.player().distanceTo(t) < 3.5) { a.input.clearMovement(); a.input.lookAt(t.getEyePosition(), 20f); nav = null; return Status.RUNNING; }
            if (nav == null || ticks % 30 == 0) { BlockPos b = t.blockPosition(); nav = new NavigateTask(Goal.near(new Pos(b.getX(), b.getY(), b.getZ()), 2.5), t.getName().getString(), 2); }
            if (nav.tick(a) != Status.RUNNING) nav = null;
            return Status.RUNNING;
        }
        @Override public void stop(Agent a) { if (nav != null) nav.stop(a); super.stop(a); }
    }

    /**
     * Gets through the night legitimately: sleeps in a nearby bed if possible (a normal game
     * mechanic), otherwise stays at the base / under cover until morning while defending itself.
     */
    public static final class SurviveNight extends Task {
        private Task sub;
        private BlockPos bed;
        private int cooldown;
        @Override public String describe() { return sub != null ? "Survive the night: " + sub.describe() : "Survive the night (waiting for morning)"; }
        @Override protected Status run(Agent a) {
            if (!a.level().isDarkOutside() && !a.player().isSleeping()) return Status.SUCCESS;
            if (a.player().isSleeping()) return Status.RUNNING;
            if (sub != null) { Status s = sub.tick(a); if (s == Status.RUNNING) return s; sub.stop(a); sub = null; }
            if (bed == null && ticks % 100 == 1) bed = a.findBlock(st -> st.getBlock() instanceof BedBlock, 32, 8, null);
            if (bed != null) {
                if (a.player().getEyePosition().distanceTo(Agent.center(bed)) > a.player().blockInteractionRange() - 0.5) {
                    sub = new NavigateTask(Goal.interact(new Pos(bed.getX(), bed.getY(), bed.getZ()), 3.5), "bed", 4);
                    return Status.RUNNING;
                }
                a.input.clearMovement();
                boolean aimed = a.input.lookAt(Agent.center(bed), 30f);
                if (cooldown-- <= 0 && aimed && a.mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(bed)) {
                    a.mc.gameMode.useItemOn(a.player(), InteractionHand.MAIN_HAND, bh);
                    cooldown = 60; // the server tells us if it is not possible (monsters nearby, not night yet)
                }
                return Status.RUNNING;
            }
            WorldMemory mem = a.rt.memory();
            if (mem != null && mem.base != null && a.player().blockPosition().distSqr(new BlockPos(mem.base.x(), mem.base.y(), mem.base.z())) > 36 && ticks < 40) {
                sub = returnToBase(a);
                return Status.RUNNING;
            }
            a.input.clearMovement();
            return Status.RUNNING;
        }
        @Override public void stop(Agent a) { if (sub != null) sub.stop(a); super.stop(a); }
    }

    /** Waits for a number of ticks (used between autonomous objectives). */
    public static final class Wait extends Task {
        private final int duration; private final String label;
        public Wait(int duration, String label) { this.duration = duration; this.label = label; }
        @Override public String describe() { return label; }
        @Override protected Status run(Agent a) { a.input.clearMovement(); return ticks >= duration ? Status.SUCCESS : Status.RUNNING; }
    }
}
