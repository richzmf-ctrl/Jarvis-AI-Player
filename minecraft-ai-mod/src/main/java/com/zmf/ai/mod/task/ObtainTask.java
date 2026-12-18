package com.zmf.ai.mod.task;

import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.livingplayer.plan.ObtainPlanner;
import com.zmf.ai.livingplayer.plan.Plan;
import com.zmf.ai.livingplayer.plan.PlanStep;
import com.zmf.ai.livingplayer.plan.StepType;
import com.zmf.ai.mod.Agent;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Obtains items with the HTN planner, re-planning from the real inventory after every step
 * so extra drops, losses and the user's own actions are taken into account.
 */
public final class ObtainTask extends Task {
    private final String item;
    private final int count;
    private Task step;
    private PlanStep stepPlan;
    private int stepFailures;
    private int planned;
    public String lastPlan = "";

    public ObtainTask(String item, int count) { this.item = item; this.count = count; }

    @Override public String describe() { return step != null ? step.describe() : "Obtain " + count + "x " + item.replace("minecraft:", "").replace('_', ' '); }

    @Override
    protected Status run(Agent a) {
        if (step != null) {
            Status s = step.tick(a);
            if (s == Status.RUNNING) return s;
            step.stop(a);
            if (s == Status.FAILURE) {
                a.rt.feed().log("plan", "Step failed: " + step.describe() + " - " + step.failure());
                if (++stepFailures >= 3) { Task t = step; step = null; return fail(t.describe() + ": " + t.failure()); }
            } else stepFailures = 0;
            step = null;
            return Status.RUNNING;
        }
        Map<String, Integer> inv = a.inventory();
        if (inv.getOrDefault(item, 0) >= count) return Status.SUCCESS;
        if (planned++ > 400) return fail("too many planning rounds");
        Plan plan = new ObtainPlanner(a.rt.kb()).planObtain(inv, stationsNearby(a), item, count);
        if (!plan.feasible) return fail("no known way to obtain " + item + (plan.missing.isEmpty() ? "" : " (missing: " + String.join(", ", plan.missing) + ")"));
        if (plan.steps.isEmpty()) return Status.SUCCESS;
        PlanStep first = plan.steps.get(0);
        // Batch consecutive steps of the same kind and item (e.g. several log gathers).
        int total = first.count;
        for (int i = 1; i < plan.steps.size(); i++) {
            PlanStep n = plan.steps.get(i);
            if (n.type == first.type && first.item.equals(n.item) && (first.type == StepType.GATHER)) total += n.count; else break;
        }
        if (planned == 1 || !lastPlan.equals(first.describe())) {
            lastPlan = first.describe();
            a.rt.feed().log("plan", (planned == 1 ? "Plan for " + item + " (" + plan.steps.size() + " steps). " : "") + "Next: " + first.describe());
        }
        stepPlan = first;
        step = toTask(a, first, inv.getOrDefault(first.item, 0) + total);
        if (step == null) return fail("cannot execute plan step: " + first.describe());
        return Status.RUNNING;
    }

    static Set<String> stationsNearby(Agent a) {
        Set<String> out = new HashSet<>();
        for (String s : new String[]{ObtainPlanner.CRAFTING_TABLE, ObtainPlanner.FURNACE, ObtainPlanner.SMITHING_TABLE}) {
            if (a.findBlock(st -> Agent.id(st).equals(s), 16, 6, null) != null) out.add(s);
        }
        return out;
    }

    private Task toTask(Agent a, PlanStep st, int targetCount) {
        RecipeRecord r = st.recipeId == null ? null : a.rt.kb().recipe(st.recipeId);
        return switch (st.type) {
            // Interchangeable materials only for recipe ingredients; the requested item itself must be exact.
            case GATHER -> st.rule == null ? null : new GatherTask(st.rule, st.item, targetCount, !st.item.equals(item));
            case CRAFT -> r == null ? null : new CraftTask(r, Integer.parseInt(st.args.getOrDefault("times", "1")));
            case SMELT -> r == null ? null : new FurnaceTask(r, st.count, st.fuel, st.fuelCount);
            case SMITH -> r == null ? null : new SmithTask(r, Math.max(1, st.count / Math.max(1, r.count)));
            case PLACE_STATION -> new PlaceStationTask(st.item);
            case EXPLORE -> new FailTask("Find " + st.item, st.item + " is only available as structure loot (" + st.args.getOrDefault("target", "") + "); "
                    + "locating and looting structures is not automated in V0.1.0. " + st.reason);
            default -> null;
        };
    }

    @Override public void stop(Agent a) { if (step != null) step.stop(a); super.stop(a); }
}
