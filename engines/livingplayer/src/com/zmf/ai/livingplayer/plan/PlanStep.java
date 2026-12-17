package com.zmf.ai.livingplayer.plan;

import com.zmf.ai.itemdna.GatherRule;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * One executable task. Every step carries its requirement, completion condition,
 * failure handling and recovery behaviour, as required by PromptDNA.
 */
public final class PlanStep {
    public StepType type;
    public String item;
    /** Number of items this step must add to the inventory (or uses, for non-item steps). */
    public int count;
    public String recipeId;
    public GatherRule rule;
    public String station;
    public String fuel;
    public int fuelCount;
    public Map<String, String> args = new LinkedHashMap<>();
    public String reason = "";
    public String requirement = "";
    public String completion = "";
    public String onFailure = "retry, then re-plan from the current inventory";
    public String recovery = "release controls, retreat to a safe position, re-plan";
    public int maxAttempts = 3;

    public PlanStep() {}
    public PlanStep(StepType type, String item, int count) { this.type = type; this.item = item; this.count = count; }

    public PlanStep arg(String k, String v) { args.put(k, v); return this; }

    public String describe() {
        return switch (type) {
            case GATHER -> rule == null ? "Gather " + count + "x " + item
                    : (rule.method.name().charAt(0) + rule.method.name().substring(1).toLowerCase()) + " " + String.join("/", rule.sources) + " for " + count + "x " + item;
            case CRAFT -> "Craft " + count + "x " + item + (station != null ? " at " + station : "");
            case SMELT -> "Smelt " + count + "x " + item + " using " + fuelCount + "x " + fuel;
            case SMITH -> "Upgrade at smithing table into " + item;
            case PLACE_STATION -> "Place " + item;
            default -> type + (item != null ? " " + item : "") + (args.isEmpty() ? "" : " " + args);
        };
    }

    @Override public String toString() { return describe(); }
}
