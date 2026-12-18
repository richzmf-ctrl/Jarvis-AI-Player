package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.function.Predicate;

/**
 * Right-clicks a block (e.g. picks sweet berries from a bush) the way a player does: walk
 * within reach, aim at it, press use once, and wait until the block changes.
 */
public final class UseBlockTask extends Task {
    private final BlockPos target;
    private final Predicate<BlockState> stillToDo;
    private final String label;
    private NavigateTask nav;
    private int uses, wait;

    public UseBlockTask(BlockPos target, Predicate<BlockState> stillToDo, String label) { this.target = target; this.stillToDo = stillToDo; this.label = label; }

    @Override public String describe() { return label + " at " + target.toShortString(); }

    @Override protected Status run(Agent a) {
        BlockState st = a.level().getBlockState(target);
        if (!stillToDo.test(st)) return Status.SUCCESS;
        double reach = a.player().blockInteractionRange();
        if (a.player().getEyePosition().distanceTo(Agent.center(target)) > reach - 0.4) {
            if (nav == null) nav = new NavigateTask(Goal.interact(new Pos(target.getX(), target.getY(), target.getZ()), reach - 0.8), target.toShortString(), 4);
            Status s = nav.tick(a);
            if (s == Status.FAILURE) return fail(nav.failure());
            return Status.RUNNING;
        }
        a.input.clearMovement();
        // Never use bone meal or a block item here: hold something harmless (or nothing special).
        var held = a.player().getMainHandItem();
        if (!held.isEmpty() && (held.getItem() instanceof net.minecraft.world.item.BlockItem || Agent.id(held).equals("minecraft:bone_meal"))) a.holdItem(s -> !(s.getItem() instanceof net.minecraft.world.item.BlockItem) && !Agent.id(s).equals("minecraft:bone_meal"));
        boolean aimed = a.input.lookAt(Agent.center(target), 35f);
        if (wait > 0) { wait--; return Status.RUNNING; }
        if (aimed && a.mc.hitResult instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(target)) {
            a.mc.gameMode.useItemOn(a.player(), InteractionHand.MAIN_HAND, bh);
            a.player().swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            wait = 6;
            if (++uses > 4) return fail("the block did not react");
        } else if (ticks > 200) return fail("could not aim at " + label);
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (nav != null) nav.stop(a); super.stop(a); }
}
