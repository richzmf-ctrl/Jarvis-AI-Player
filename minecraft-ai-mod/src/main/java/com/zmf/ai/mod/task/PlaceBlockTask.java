package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * Places a block from the inventory at a position by right-clicking a face of a solid
 * neighbour, after verifying the crosshair really points at that face.
 */
public final class PlaceBlockTask extends Task {
    private final BlockPos target;
    private final String itemId;
    private NavigateTask nav;
    private int attempts;
    private int settle;
    private int aimTicks;
    private boolean repositioned, forceNav;

    /**
     * A free standing position within 4 blocks (inside or outside a structure) from which a
     * supporting face of the target is in reach and in clear view. Nearest to the player first.
     */
    private BlockPos vantagePoint(Agent a) {
        BlockPos best = null; double bestD = Double.MAX_VALUE;
        double reach = a.player().blockInteractionRange() - 0.5;
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) for (int dy = -3; dy <= 1; dy++) {
            BlockPos f = target.offset(dx, dy, dz);
            if (f.equals(target) || f.above().equals(target)) continue;
            var lvl = a.level();
            if (!lvl.getBlockState(f).getCollisionShape(lvl, f).isEmpty() || !lvl.getBlockState(f.above()).getCollisionShape(lvl, f.above()).isEmpty()) continue;
            if (!lvl.getBlockState(f.below()).isCollisionShapeFullBlock(lvl, f.below())) continue;
            if (!lvl.getFluidState(f).isEmpty()) continue;
            Vec3 eye = new Vec3(f.getX() + 0.5, f.getY() + a.player().getEyeHeight(), f.getZ() + 0.5);
            boolean ok = false;
            for (Direction d : Direction.values()) {
                BlockPos n = target.relative(d);
                BlockState ns = lvl.getBlockState(n);
                if (ns.isAir() || ns.canBeReplaced() || ns.getCollisionShape(lvl, n).isEmpty()) continue;
                Vec3 hp = Vec3.atCenterOf(n).add(Vec3.atLowerCornerOf(d.getUnitVec3i()).scale(-0.5));
                if (eye.distanceTo(hp) <= reach && visible(a, eye, hp, n, d.getOpposite(), target)) { ok = true; break; }
            }
            if (!ok) continue;
            double dd = a.player().position().distanceToSqr(Vec3.atBottomCenterOf(f));
            if (dd < bestD) { bestD = dd; best = f; }
        }
        return best;
    }

    static boolean visible(Agent a, Vec3 eye, Vec3 point, BlockPos expect, Direction face, BlockPos target) {
        Vec3 to = point.add(point.subtract(eye).normalize().scale(0.05));
        var r = a.level().clip(new net.minecraft.world.level.ClipContext(eye, to, net.minecraft.world.level.ClipContext.Block.OUTLINE,
                net.minecraft.world.level.ClipContext.Fluid.NONE, a.player()));
        // Grass or a snow layer in the target spot catches the ray: clicking it replaces it, which is fine.
        return r.getType() == HitResult.Type.BLOCK && (r.getBlockPos().equals(expect) && r.getDirection() == face || r.getBlockPos().equals(target));
    }

    public PlaceBlockTask(BlockPos target, String itemId) { this.target = target; this.itemId = itemId; }

    @Override public String describe() { return "Place " + itemId.replace("minecraft:", "") + " at " + target.toShortString(); }

    @Override
    protected Status run(Agent a) {
        BlockState st = a.level().getBlockState(target);
        if (Agent.id(st).equals(itemId) || st.getBlock().asItem() != net.minecraft.world.item.Items.AIR && Agent.id(new net.minecraft.world.item.ItemStack(st.getBlock().asItem())).equals(itemId)) return Status.SUCCESS;
        if (!st.canBeReplaced()) return fail("target occupied by " + Agent.id(st));
        if (!a.holdItem(itemId)) return fail("no " + itemId + " in inventory");
        // Don't place inside our own body.
        if (a.player().getBoundingBox().intersects(new AABB(target))) {
            // Face the target so "back" steps straight out of its column.
            a.input.lookAt(new Vec3(target.getX() + 0.5, a.player().getEyeY(), target.getZ() + 0.5), 60f);
            a.input.back(true);
            return ticks > 40 ? fail("standing in the target position") : Status.RUNNING;
        }
        a.input.back(false);
        Direction face = null; BlockPos against = null;
        Vec3 eye = a.player().getEyePosition();
        double best = Double.MAX_VALUE;
        boolean bestVisible = false;
        double reachNow = a.player().blockInteractionRange() - 0.3;
        for (Direction d : Direction.values()) {
            BlockPos n = target.relative(d);
            BlockState ns = a.level().getBlockState(n);
            if (ns.isAir() || ns.canBeReplaced() || ns.getCollisionShape(a.level(), n).isEmpty()) continue;
            Vec3 hitPoint = Vec3.atCenterOf(n).add(Vec3.atLowerCornerOf(d.getUnitVec3i()).scale(-0.5));
            double dist = eye.distanceTo(hitPoint);
            // Prefer faces the crosshair can actually reach (leaves or other blocks may be in the way).
            boolean visible = dist <= reachNow && visible(a, eye, hitPoint, n, d.getOpposite(), target);
            if (visible && !bestVisible || visible == bestVisible && dist < best) { best = dist; face = d.getOpposite(); against = n; bestVisible = visible; }
        }
        if (against == null) return fail("nothing to place against at " + target.toShortString());
        double reach = a.player().blockInteractionRange();
        if (forceNav && nav != null) {
            Status ns = nav.tick(a);
            if (ns == Status.RUNNING) return ns;
            forceNav = false;
        }
        if (best > reach - 0.3) {
            if (nav == null) nav = new NavigateTask(Goal.interact(new Pos(target.getX(), target.getY(), target.getZ()), reach - 0.8), target.toShortString(), 6);
            Status s = nav.tick(a);
            if (s == Status.FAILURE) return fail(nav.failure());
            return Status.RUNNING;
        }
        a.input.clearMovement();
        // The only supporting face is above eye level (e.g. the top of a wall we stand beside):
        // jump, and place at the top of the jump when the face comes into view.
        if (!bestVisible && Vec3.atLowerCornerOf(against).y + 1.0 > eye.y - 0.2 && a.player().onGround()) a.input.jump(true);
        Vec3 aim = Vec3.atCenterOf(against).add(Vec3.atLowerCornerOf(face.getUnitVec3i()).scale(0.5));
        boolean aimed = a.input.lookAt(aim, 40f);
        if (settle > 0) { settle--; return Status.RUNNING; }
        HitResult hit = a.mc.hitResult;
        boolean onFace = hit instanceof BlockHitResult bh0 && bh0.getType() == HitResult.Type.BLOCK && bh0.getBlockPos().equals(against) && bh0.getDirection() == face;
        boolean onReplaceable = hit instanceof BlockHitResult bh1 && bh1.getType() == HitResult.Type.BLOCK && bh1.getBlockPos().equals(target) && st.canBeReplaced();
        if ((aimed || onReplaceable) && (onFace || onReplaceable) && hit instanceof BlockHitResult bh) {
            a.mc.gameMode.useItemOn(a.player(), InteractionHand.MAIN_HAND, bh);
            a.player().swing(InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            settle = 4;
            if (++attempts > 5) return fail("placement was rejected");
        } else if (++aimTicks > (bestVisible ? 40 : 80)) {
            if (repositioned) return fail("could not aim at a face to place against");
            // Something is in the way of the crosshair: step closer once and try again.
            repositioned = true; aimTicks = 0;
            BlockPos stand = vantagePoint(a);
            if (stand == null) return fail("could not aim at a face to place against (no position nearby can see one)");
            nav = new NavigateTask(Goal.near(new Pos(stand.getX(), stand.getY(), stand.getZ()), 0.4), "a spot with a view of " + target.toShortString(), 6);
            forceNav = true;
        }
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (nav != null) nav.stop(a); super.stop(a); }
}
