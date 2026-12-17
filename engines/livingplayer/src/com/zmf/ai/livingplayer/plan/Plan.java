package com.zmf.ai.livingplayer.plan;

import java.util.ArrayList;
import java.util.List;

public final class Plan {
    public final List<PlanStep> steps = new ArrayList<>();
    public boolean feasible = true;
    public double cost;
    public final List<String> missing = new ArrayList<>();
    public String goal = "";

    public static Plan infeasible(String goal, String why) {
        Plan p = new Plan();
        p.goal = goal; p.feasible = false; p.missing.add(why); p.cost = Double.POSITIVE_INFINITY;
        return p;
    }

    public long count(StepType t) { return steps.stream().filter(s -> s.type == t).count(); }

    @Override public String toString() {
        StringBuilder sb = new StringBuilder("Plan[" + goal + ", feasible=" + feasible + ", cost=" + String.format("%.1f", cost) + "]\n");
        for (int i = 0; i < steps.size(); i++) sb.append("  ").append(i + 1).append(". ").append(steps.get(i).describe()).append('\n');
        if (!missing.isEmpty()) sb.append("  missing: ").append(missing).append('\n');
        return sb.toString();
    }
}
