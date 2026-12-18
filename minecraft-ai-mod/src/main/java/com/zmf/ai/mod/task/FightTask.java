package com.zmf.ai.mod.task;

import com.mojang.blaze3d.platform.InputConstants;
import com.zmf.ai.mod.Agent;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.HitResult;

/**
 * Melee combat with a single target: equips the best weapon, closes distance, aims and clicks
 * attack only when the attack cooldown is charged and the crosshair is on the target.
 */
public final class FightTask extends Task {
    private final LivingEntity target;
    private final int maxTicks;
    private final boolean pursue;
    private NavigateTask nav;
    private net.minecraft.core.BlockPos navTo;

    public FightTask(LivingEntity target, boolean pursue, int maxTicks) { this.target = target; this.pursue = pursue; this.maxTicks = maxTicks; }

    @Override public String describe() { return "Fight " + Agent.id(target).replace("minecraft:", ""); }

    @Override
    protected Status run(Agent a) {
        if (!target.isAlive() || target.isRemoved()) { a.input.clearAll(); return Status.SUCCESS; }
        if (ticks > maxTicks) return fail("fight timed out");
        double dist = a.player().distanceTo(target);
        if (dist > 24) return pursue ? fail("target escaped") : Status.SUCCESS;
        equipWeapon(a);
        // Pursuit over terrain (out of a pit, around trees): use the pathfinder until close.
        if (pursue && (dist > 4.5 || dist > 2.5 && !a.player().hasLineOfSight(target))) {
            var b = target.blockPosition();
            if (nav == null || navTo == null || navTo.distSqr(b) > 9 || ticks % 60 == 0) {
                if (nav != null) nav.stop(a);
                nav = new NavigateTask(com.zmf.ai.actiondna.Goal.near(new com.zmf.ai.actiondna.Pos(b.getX(), b.getY(), b.getZ()), 2.0), Agent.id(target).replace("minecraft:", ""), 3);
                navTo = b;
            }
            Status s = nav.tick(a);
            if (s == Status.FAILURE) return fail("cannot reach the " + Agent.id(target).replace("minecraft:", "") + ": " + nav.failure());
            if (s == Status.RUNNING) return Status.RUNNING;
        }
        a.input.lookAt(target.getBoundingBox().getCenter(), 45f);
        double reach = a.player().entityInteractionRange();
        a.input.forward(dist > reach - 0.6 && (pursue || dist < 6));
        a.input.sprint(dist > 4);
        a.input.jump(a.player().horizontalCollision || a.player().isInWater());
        HitResult hit = a.mc.hitResult;
        if (hit instanceof EntityHitResult eh && eh.getEntity() == target && a.player().getAttackStrengthScale(0.5f) >= 0.95f) {
            InputConstants.Key key = KeyMappingHelper.getBoundKeyOf(a.mc.options.keyAttack);
            KeyMapping.click(key);
        }
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (nav != null) nav.stop(a); super.stop(a); }

    public LivingEntity target() { return target; }

    private void equipWeapon(Agent a) {
        if (a.rt.kb() == null) return;
        var inv = a.player().getInventory();
        double best = -1; String bestId = null;
        for (int i = 0; i < 36; i++) {
            var st = inv.getItem(i);
            if (st.isEmpty()) continue;
            var rec = a.rt.kb().item(Agent.id(st));
            if (rec == null) continue;
            double dps = rec.attr("attack_damage") * Math.max(0.3, 4.0 + rec.attr("attack_speed"));
            if (rec.attr("attack_damage") > 1.0 && dps > best) { best = dps; bestId = rec.id; }
        }
        if (bestId != null) a.holdItem(bestId);
    }
}
