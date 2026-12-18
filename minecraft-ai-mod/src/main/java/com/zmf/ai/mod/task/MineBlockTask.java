package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Breaks one block the way a player does: walk within reach, aim the crosshair at it, choose
 * the fastest correct tool and hold the attack button until it breaks.
 */
public final class MineBlockTask extends Task {
    private final BlockPos target;
    private final boolean approach;
    private NavigateTask nav;
    private int aimTicks, holdTicks, reachTicks;
    private final BlockState initial;
    private String initialId;

    /** Blocks that must never be broken as obstructions (e.g. parts of a structure being built). */
    private java.util.function.Predicate<BlockPos> protectedPos = p -> false;

    public MineBlockTask(BlockPos target, boolean approach) { this.target = target; this.approach = approach; this.initial = null; }

    public MineBlockTask protect(java.util.function.Predicate<BlockPos> p) { this.protectedPos = p; return this; }

    @Override public String describe() { return "Mine " + (initialId == null ? "block" : initialId.replace("minecraft:", "")) + " at " + target.toShortString() + (nav != null && nav.ticks > 0 && !nav.done ? " > " + nav.describe() : ""); }

    @Override
    protected Status run(Agent a) {
        BlockState st = a.level().getBlockState(target);
        if (initialId == null) initialId = Agent.id(st);
        if (st.isAir() || !st.getFluidState().isEmpty() && st.getCollisionShape(a.level(), target).isEmpty()) { a.input.attack(false); return Status.SUCCESS; }
        if (st.getDestroySpeed(a.level(), target) < 0) return fail(initialId + " is unbreakable");
        if (lavaBehind(a, target)) return fail("lava next to " + initialId + " - not breaking it");
        double reach = a.player().blockInteractionRange();
        double d = a.player().getEyePosition().distanceTo(Agent.center(target));
        if (d > reach - 0.3) {
            if (!approach) return fail("out of reach");
            if (nav == null) nav = new NavigateTask(Goal.interact(new Pos(target.getX(), target.getY(), target.getZ()), reach - 0.5), target.toShortString(), 6);
            Status s = nav.tick(a);
            if (s == Status.FAILURE) return fail(nav.failure());
            return Status.RUNNING;
        }
        if (nav != null) nav.done = true;
        a.input.clearMovement();
        a.holdBestToolFor(st);
        boolean aimed = a.input.lookAt(Agent.center(target), 35f);
        HitResult hit = a.mc.hitResult;
        if (hit instanceof BlockHitResult bh && hit.getType() == HitResult.Type.BLOCK) {
            BlockPos hp = bh.getBlockPos();
            if (hp.equals(target)) { a.input.attack(true); holdTicks++; }
            else if (++aimTicks > 10) {
                // Something is in the way: mine the obstruction first if it is safe to do so.
                BlockState ob = a.level().getBlockState(hp);
                if (protectedPos.test(hp)) return fail("line of sight blocked by part of the structure");
                if (ob.getDestroySpeed(a.level(), hp) >= 0 && ob.getFluidState().isEmpty()) {
                    a.input.attack(true); holdTicks++;
                } else return fail("line of sight blocked by " + Agent.id(ob));
            }
        } else if (++aimTicks > 40) return fail("cannot aim at the block");
        if (holdTicks > 20 * 30) return fail("took too long to break " + initialId);
        if (++reachTicks > 20 * 40) return fail("could not break " + initialId + " from here");
        return Status.RUNNING;
    }

    /** True if breaking this block would open it to lava (lava touching any face). */
    public static boolean lavaBehind(Agent a, BlockPos p) {
        for (net.minecraft.core.Direction d : net.minecraft.core.Direction.values())
            if (a.level().getFluidState(p.relative(d)).is(net.minecraft.tags.FluidTags.LAVA)) return true;
        return false;
    }

    @Override public void stop(Agent a) { if (nav != null) nav.stop(a); a.input.attack(false); super.stop(a); }
}
