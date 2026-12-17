package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.util.Set;
import java.util.function.Predicate;

/**
 * Finds a work station (crafting table, furnace, smithing table...), places one from the
 * inventory if none is nearby, walks to it and right-clicks it until its menu opens.
 */
public final class OpenStationTask extends Task {
    private final Set<String> blockIds;
    private final String placeItem;
    private final Predicate<AbstractContainerMenu> isOpen;
    private BlockPos station;
    private Task sub;
    private int clickCooldown;
    private int blockedTicks;

    public OpenStationTask(Set<String> blockIds, String placeItem, Predicate<AbstractContainerMenu> isOpen) {
        this.blockIds = blockIds; this.placeItem = placeItem; this.isOpen = isOpen;
    }

    @Override public String describe() { return "Open " + placeItem.replace("minecraft:", "").replace('_', ' '); }

    @Override
    protected Status run(Agent a) {
        if (isOpen.test(a.player().containerMenu)) return Status.SUCCESS;
        if (sub != null) {
            Status s = sub.tick(a);
            if (s == Status.RUNNING) return s;
            sub.stop(a); sub = null;
            if (s == Status.FAILURE) station = null;
        }
        if (station == null || !blockIds.contains(Agent.id(a.level().getBlockState(station)))) {
            station = a.findBlock(st -> blockIds.contains(Agent.id(st)), 24, 8, null);
            if (station == null) {
                if (ticks > 400) return fail("could not set up a " + placeItem);
                if (a.count(placeItem) == 0) return fail("no " + placeItem + " nearby or in inventory");
                BlockPos spot = PlaceStationTask.findSpot(a);
                if (spot == null) return fail("no free spot to place " + placeItem);
                sub = new PlaceBlockTask(spot, placeItem);
                return Status.RUNNING;
            }
        }
        double reach = a.player().blockInteractionRange();
        if (a.player().getEyePosition().distanceTo(Agent.center(station)) > reach - 0.4) {
            sub = new NavigateTask(Goal.interact(new Pos(station.getX(), station.getY(), station.getZ()), reach - 0.8), placeItem, 6);
            return Status.RUNNING;
        }
        a.input.clearMovement();
        // Aim at the centre, then cycle through the faces until the crosshair really hits the station.
        net.minecraft.world.phys.Vec3 aim = Agent.center(station);
        if (blockedTicks > 0) {
            net.minecraft.core.Direction d = net.minecraft.core.Direction.values()[(blockedTicks / 8) % 6];
            aim = aim.add(net.minecraft.world.phys.Vec3.atLowerCornerOf(d.getUnitVec3i()).scale(0.45));
        }
        boolean aimed = a.input.lookAt(aim, 40f);
        if (clickCooldown > 0) { clickCooldown--; return Status.RUNNING; }
        HitResult hit = a.mc.hitResult;
        if (hit instanceof BlockHitResult bh && bh.getType() == HitResult.Type.BLOCK && bh.getBlockPos().equals(station)) {
            a.mc.gameMode.useItemOn(a.player(), InteractionHand.MAIN_HAND, bh);
            a.player().swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            clickCooldown = 10;
        } else if (aimed) {
            blockedTicks++;
            if (blockedTicks > 60 && hit instanceof BlockHitResult ob && ob.getType() == HitResult.Type.BLOCK) {
                var st = a.level().getBlockState(ob.getBlockPos());
                if (st.getDestroySpeed(a.level(), ob.getBlockPos()) >= 0 && st.getFluidState().isEmpty() && !blockIds.contains(Agent.id(st))) {
                    sub = new MineBlockTask(ob.getBlockPos(), false); // clear the obstruction
                    blockedTicks = 0;
                    return Status.RUNNING;
                }
            }
            if (blockedTicks > 120) {
                blockedTicks = 0;
                sub = new NavigateTask(Goal.near(new Pos(station.getX(), station.getY(), station.getZ()), 1.6), placeItem, 4);
                return Status.RUNNING;
            }
        }
        if (ticks > 600) return fail("the station menu did not open");
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (sub != null) sub.stop(a); super.stop(a); }
}
