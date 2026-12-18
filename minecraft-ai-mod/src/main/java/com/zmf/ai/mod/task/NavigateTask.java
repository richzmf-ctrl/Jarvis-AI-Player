package com.zmf.ai.mod.task;

import com.zmf.ai.actiondna.Goal;
import com.zmf.ai.actiondna.MoveType;
import com.zmf.ai.actiondna.PathNode;
import com.zmf.ai.actiondna.PathResult;
import com.zmf.ai.actiondna.Pathfinder;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.mod.Agent;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import java.util.List;

/**
 * Plans an A* path (ActionDNA) through the loaded world and follows it with the movement keys:
 * walking, sprinting, jumping, swimming, climbing, breaking through obstacles, pillaring and
 * digging down. Replans when stuck or when a partial path runs out.
 */
public final class NavigateTask extends Task {
    private final Goal goal;
    private final String label;
    private List<PathNode> path;
    private int index;
    private int replans;
    private int stuckTicks;
    private Vec3 lastPos;
    private MineBlockTask breaking;
    private int pillarPhase;
    private int digTicks;
    boolean done;
    private double bestH = Double.MAX_VALUE;
    private int sinceProgress;
    private int idleTicks;
    private Vec3 idlePos;
    private final int maxReplans;

    public NavigateTask(Goal goal, String label) { this(goal, label, 12); }
    public NavigateTask(Goal goal, String label, int maxReplans) { this.goal = goal; this.label = label; this.maxReplans = maxReplans; }

    @Override public String describe() { return "Navigate to " + label + (breaking != null ? " > " + breaking.describe() : path != null && index < path.size() ? " [" + path.get(index).move() + "]" : ""); }

    @Override
    protected Status run(Agent a) {
        Pos feet = a.feet();
        // Progress watchdog: give up if we have not got any closer for 30 s (e.g. bobbing under
        // an unreachable block), so the caller can choose another target.
        double h = goal.heuristic(feet);
        if (h < bestH - 0.5) { bestH = h; sinceProgress = 0; }
        else if (++sinceProgress > 20 * 30) return fail("no progress towards " + label + " for 30 s");
        if (goal.reached(feet) && a.player().onGround() || goal.reached(feet) && a.player().isInWater()) { a.input.clearMovement(); return Status.SUCCESS; }
        if (path == null || index >= path.size()) {
            if (replans++ > maxReplans) return fail("could not reach " + label + " after " + maxReplans + " attempts");
            a.invalidateView();
            PathResult r = new Pathfinder(a.view(), a.pathSettings()).find(feet, goal);
            if (r.empty()) {
                if (goal.reached(feet)) return Status.SUCCESS;
                return fail("no path to " + label + " in the loaded area");
            }
            path = r.nodes(); index = 1; stuckTicks = 0;
        }
        if (breaking != null) {
            Status s = breaking.tick(a);
            idleTicks = 0;
            if (s == Status.RUNNING) return s;
            breaking.stop(a);
            breaking = null;
            if (s == Status.FAILURE) { path = null; return Status.RUNNING; }
        }
        Vec3 now = a.player().position();
        if (idlePos == null || idlePos.distanceTo(now) > 0.5) { idlePos = now; idleTicks = 0; }
        else if (++idleTicks > 200) { idleTicks = 0; a.input.clearMovement(); path = null; return Status.RUNNING; }
        PathNode node = path.get(index);
        // Clear blocks this move must break first.
        for (Pos b : node.toBreak()) {
            if (!a.level().getBlockState(Agent.bp(b)).isAir() && a.level().getBlockState(Agent.bp(b)).getFluidState().isEmpty()) {
                a.input.clearMovement();
                breaking = new MineBlockTask(Agent.bp(b), false);
                return Status.RUNNING;
            }
        }
        Vec3 pos = a.player().position();
        Vec3 target = new Vec3(node.pos().x() + 0.5, node.pos().y(), node.pos().z() + 0.5);
        double hd = Math.hypot(target.x - pos.x, target.z - pos.z);

        if (node.move() == MoveType.PILLAR_UP) return pillar(a, node, pos);
        if (node.move() == MoveType.DIG_DOWN) {
            if (a.player().getY() <= node.pos().y() + 0.01 && a.player().onGround()) { index++; digTicks = 0; return Status.RUNNING; }
            a.input.clearMovement();
            BlockPos below = a.player().blockPosition().below();
            if (!a.level().getBlockState(below).isAir()) { breaking = new MineBlockTask(below, false); }
            else if (a.player().onGround()) {
                // Standing on the rim of the hole: step to the centre of the column so we drop in.
                a.input.lookAt(new Vec3(target.x, a.player().getEyeY(), target.z), 30f);
                if (hd > 0.15) a.input.forward(true);
            }
            if (++digTicks > 20 * 20) { digTicks = 0; path = null; }
            return Status.RUNNING;
        }

        boolean arrivedY = Math.abs(pos.y - node.pos().y()) < 0.6 || node.move() == MoveType.DROP && pos.y <= node.pos().y() + 0.5;
        if (hd < 0.3 && arrivedY) { index++; stuckTicks = 0; return Status.RUNNING; }

        a.input.lookAt(new Vec3(target.x, a.player().getEyeY(), target.z), 30f);
        a.input.forward(true);
        boolean needUp = node.pos().y() > Math.floor(pos.y + 0.01);
        a.input.jump(needUp && (node.move() == MoveType.STEP_UP || node.move() == MoveType.CLIMB || a.player().horizontalCollision)
                || a.player().isInWater() && node.move() != MoveType.DROP || a.player().isInLava());
        boolean straight = index + 2 < path.size() && path.get(index + 1).move() == MoveType.WALK && path.get(index + 2).move() == MoveType.WALK;
        // Next to a ledge deeper than a safe fall (ravine, cave opening): no sprinting, and sneak
        // so the game itself keeps us from walking off the edge. Intended drops are separate moves.
        boolean ledge = node.move() != MoveType.DROP && ledgeNear(a);
        a.input.sprint(!ledge && straight && a.player().getFoodData().getFoodLevel() > 6 && !a.player().isInWater());
        a.input.sneak(ledge && a.player().onGround() && !a.player().isInWater());

        if (lastPos != null && lastPos.distanceTo(pos) < 0.02) stuckTicks++; else stuckTicks = Math.max(0, stuckTicks - 1);
        lastPos = pos;
        if (stuckTicks > 40) { a.input.clearMovement(); path = null; stuckTicks = 0; }
        return Status.RUNNING;
    }

    /** True if a horizontally adjacent column drops more than 4 blocks below our feet. */
    private static boolean ledgeNear(Agent a) {
        BlockPos feet = a.player().blockPosition();
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            if (dx == 0 && dz == 0) continue;
            int depth = 0;
            for (int k = 1; k <= 5; k++) {
                var st = a.level().getBlockState(feet.offset(dx, -k, dz));
                if (!st.getCollisionShape(a.level(), feet.offset(dx, -k, dz)).isEmpty() || !st.getFluidState().isEmpty()) break;
                depth = k;
            }
            if (depth >= 5) return true;
        }
        return false;
    }

    private Status pillar(Agent a, PathNode node, Vec3 pos) {
        a.input.clearMovement();
        if (pos.y >= node.pos().y() - 0.01 && a.player().onGround()) { index++; pillarPhase = 0; return Status.RUNNING; }
        if (!a.holdItem(s -> Agent.isScaffold(Agent.id(s)))) return fail("no scaffold blocks to pillar up");
        a.input.setPitch(90f);
        a.input.jump(true);
        BlockPos under = Agent.bp(node.pos()).below();
        if (a.player().getY() > under.getY() + 1.05 && a.level().getBlockState(under).isAir()) {
            var hit = a.mc.hitResult;
            if (hit instanceof net.minecraft.world.phys.BlockHitResult bh && bh.getBlockPos().equals(under.below())) {
                a.mc.gameMode.useItemOn(a.player(), net.minecraft.world.InteractionHand.MAIN_HAND, bh);
                a.player().swing(net.minecraft.world.InteractionHand.MAIN_HAND, net.minecraft.world.item.component.SwingAnimation.DEFAULT, true);
            }
        }
        if (++pillarPhase > 60) { path = null; pillarPhase = 0; }
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (breaking != null) breaking.stop(a); super.stop(a); }
}
