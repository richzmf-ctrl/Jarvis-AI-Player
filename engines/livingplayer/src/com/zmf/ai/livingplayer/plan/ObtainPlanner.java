package com.zmf.ai.livingplayer.plan;

import com.zmf.ai.itemdna.GatherRule;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.RecipeKind;
import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.itemdna.ToolTiers;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Hierarchical task-network style planner for "obtain N of item X".
 *
 * Compound task obtain(X, n) decomposes into one of: gather from the world (gather rule),
 * craft (recipe, possibly requiring a crafting table), smelt (furnace + fuel) or smithing.
 * Ingredients and tools are obtained recursively against a simulated inventory. Every
 * feasible method is costed and the cheapest is chosen. Cycles (e.g. ingot <-> block)
 * and runaway searches are cut off.
 */
public final class ObtainPlanner {
    public static final String CRAFTING_TABLE = "minecraft:crafting_table";
    public static final String FURNACE = "minecraft:furnace";
    public static final String SMITHING_TABLE = "minecraft:smithing_table";

    private static final Map<String, Double> FUEL_UNITS = new LinkedHashMap<>();
    static {
        FUEL_UNITS.put("minecraft:coal", 8.0);
        FUEL_UNITS.put("minecraft:charcoal", 8.0);
        FUEL_UNITS.put("minecraft:coal_block", 80.0);
        FUEL_UNITS.put("minecraft:blaze_rod", 12.0);
    }

    private final ItemKnowledgeBase kb;
    private int budget;
    private int maxDepth = 14;
    private int maxAlternatives = 4;

    public ObtainPlanner(ItemKnowledgeBase kb) { this.kb = kb; }

    public ObtainPlanner maxDepth(int d) { this.maxDepth = d; return this; }
    public ObtainPlanner maxAlternatives(int a) { this.maxAlternatives = a; return this; }

    /** Simulated world/inventory state used while planning. */
    static final class State {
        final Map<String, Integer> inv;
        final Set<String> stations;
        final List<PlanStep> steps;
        double cost;
        final List<String> missing;

        State(Map<String, Integer> inv, Set<String> stations) {
            this.inv = new HashMap<>(inv); this.stations = new HashSet<>(stations);
            this.steps = new ArrayList<>(); this.missing = new ArrayList<>();
        }
        State copy() {
            State s = new State(inv, stations);
            s.steps.addAll(steps); s.cost = cost; s.missing.addAll(missing);
            return s;
        }
        int have(String id) { return inv.getOrDefault(id, 0); }
        void add(String id, int n) { inv.merge(id, n, Integer::sum); }
        void take(String id, int n) { inv.merge(id, -n, Integer::sum); }
    }

    public Plan planObtain(Map<String, Integer> inventory, Set<String> stationsNearby, String item, int count) {
        return planObtainAll(inventory, stationsNearby, Map.of(item, count));
    }

    /** Plans for several goal items in order, sharing the simulated inventory. */
    public Plan planObtainAll(Map<String, Integer> inventory, Set<String> stationsNearby, Map<String, Integer> goals) {
        budget = 60_000;
        State s = new State(inventory, stationsNearby);
        Plan plan = new Plan();
        plan.goal = goals.toString();
        for (var g : goals.entrySet()) {
            State next = s.copy();
            if (!obtain(next, g.getKey(), g.getValue(), new ArrayDeque<>(), 0)) {
                plan.feasible = false;
                plan.missing.addAll(next.missing.isEmpty() ? List.of(g.getKey()) : next.missing);
                continue; // keep planning the remaining goals
            }
            s = next;
        }
        plan.steps.addAll(s.steps);
        plan.cost = plan.feasible ? s.cost : Double.POSITIVE_INFINITY;
        return plan;
    }

    /** Ensures the simulated inventory holds n of item (does not consume them). */
    boolean obtain(State s, String item, int n, Deque<String> stack, int depth) {
        if (s.have(item) >= n) return true;
        if (--budget < 0) { s.missing.add(item + " (planning budget exhausted)"); return false; }
        if (depth > maxDepth || stack.contains(item)) return false;
        int need = n - s.have(item);
        stack.push(item);
        try {
            State best = null;
            for (State cand : candidates(s, item, need, stack, depth)) {
                if (best == null || cand.cost < best.cost) best = cand;
            }
            if (best == null) { s.missing.add(item); return false; }
            s.inv.clear(); s.inv.putAll(best.inv);
            s.stations.clear(); s.stations.addAll(best.stations);
            s.steps.clear(); s.steps.addAll(best.steps);
            s.cost = best.cost;
            return true;
        } finally {
            stack.pop();
        }
    }

    private List<State> candidates(State s, String item, int need, Deque<String> stack, int depth) {
        List<State> out = new ArrayList<>();
        for (GatherRule g : kb.gatherRulesFor(item)) {
            if (g.method == GatherRule.Method.LOOT) {
                // Loot is a long-horizon exploration objective; only offered when nothing else exists.
                continue;
            }
            State c = s.copy();
            if (gather(c, g, item, need, stack, depth)) out.add(c);
        }
        List<RecipeRecord> recipes = new ArrayList<>();
        for (RecipeRecord r : kb.recipesFor(item)) {
            if (r.kind != RecipeKind.CRAFTING && r.kind != RecipeKind.SMELTING && r.kind != RecipeKind.SMITHING) continue;
            if (r.ingredients.stream().anyMatch(alts -> alts.contains(item))) continue; // self-referencing (dyeing etc.)
            recipes.add(r);
        }
        // Prefer recipes whose ingredients are held or directly gatherable, then simpler ones.
        recipes.sort(Comparator.comparingInt((RecipeRecord r) -> -directness(s, r)).thenComparingInt(r -> r.ingredients.size()));
        int tried = 0;
        for (RecipeRecord r : recipes) {
            if (tried >= 6) break;
            tried++;
            State c = s.copy();
            boolean ok = switch (r.kind) {
                case CRAFTING -> craft(c, r, item, need, stack, depth);
                case SMELTING, BLASTING, SMOKING -> r.kind == RecipeKind.SMELTING && smelt(c, r, item, need, stack, depth);
                case SMITHING -> smith(c, r, item, need, stack, depth);
                default -> false;
            };
            if (ok) out.add(c);
        }
        if (out.isEmpty()) {
            for (GatherRule g : kb.gatherRulesFor(item)) {
                if (g.method != GatherRule.Method.LOOT) continue;
                State c = s.copy();
                PlanStep st = new PlanStep(StepType.EXPLORE, item, need);
                st.rule = g;
                st.arg("target", String.join(",", g.sources)).arg("dimension", g.dimension);
                st.reason = "No recipe exists; " + item + " is only found as loot. " + g.note;
                st.completion = "inventory contains " + need + "x " + item;
                st.onFailure = "keep exploring; this is a long-term objective";
                c.steps.add(st);
                c.cost += g.effort * need;
                c.add(item, need);
                out.add(c);
            }
        }
        return out;
    }

    /** How many ingredient slots are already satisfiable from inventory or a direct gather rule. */
    private int directness(State s, RecipeRecord r) {
        int d = 0;
        for (List<String> alts : r.ingredients) {
            for (String a : alts) {
                if (s.have(a) > 0) { d += 2; break; }
                if (!kb.gatherRulesFor(a).isEmpty()) { d += 1; break; }
            }
        }
        return d;
    }

    private boolean gather(State s, GatherRule g, String item, int need, Deque<String> stack, int depth) {
        if (g.yield <= 0) return false;
        boolean needsTool = g.minTier > 0 || g.tool.equals("shears");
        if (needsTool && !ensureTool(s, g.tool, g.minTier, stack, depth)) return false;
        int sources = (int) Math.ceil(need / g.yield);
        PlanStep st = new PlanStep(StepType.GATHER, item, need);
        st.rule = g;
        st.arg("sources", String.join(",", g.sources)).arg("method", g.method.name()).arg("count", String.valueOf(sources));
        if (!g.tool.isEmpty()) st.arg("tool", g.tool + ">=" + g.minTier);
        st.requirement = needsTool ? "a " + g.tool + " of tier " + g.minTier + "+" : "none";
        st.completion = "inventory gains " + need + "x " + item;
        st.onFailure = "widen search radius, then explore new chunks; mark area exhausted in memory";
        st.reason = "Need " + need + "x " + item + " (" + g.method.name().toLowerCase() + " " + String.join("/", g.sources) + ")";
        s.steps.add(st);
        double dimPenalty = g.dimension.equals("minecraft:overworld") ? 1 : 4;
        s.cost += sources * g.effort * dimPenalty * (1 + 0.25 * g.minTier);
        s.add(item, need);
        return true;
    }

    private boolean ensureTool(State s, String kind, int tier, Deque<String> stack, int depth) {
        for (var e : s.inv.entrySet()) {
            if (e.getValue() > 0 && ToolTiers.kindOf(e.getKey()).equals(kind)
                    && (kind.equals("shears") || ToolTiers.tierOf(e.getKey()) >= tier)) return true;
        }
        String tool = ToolTiers.cheapest(kind, Math.max(1, tier));
        if (kind.equals("shears")) return obtain(s, tool, 1, stack, depth + 1);
        // Price the next tier up as well: if it is barely more work from what we hold (e.g. a
        // stone pickaxe while carrying cobblestone), the longer-lasting tool is the better plan.
        State base = s.copy();
        if (!obtain(base, tool, 1, stack, depth + 1)) return obtain(s, tool, 1, stack, depth + 1);
        State chosen = base;
        String better = ToolTiers.cheapest(kind, Math.max(1, tier) + 1);
        if (!better.equals(tool) && Math.max(1, tier) + 1 <= 2) {
            State up = s.copy();
            if (obtain(up, better, 1, stack, depth + 1) && up.cost - s.cost <= (base.cost - s.cost) + 3) chosen = up;
        }
        s.inv.clear(); s.inv.putAll(chosen.inv);
        s.stations.clear(); s.stations.addAll(chosen.stations);
        s.steps.clear(); s.steps.addAll(chosen.steps);
        s.missing.clear(); s.missing.addAll(chosen.missing);
        s.cost = chosen.cost;
        return true;
    }

    private boolean ensureStation(State s, String station, Deque<String> stack, int depth) {
        if (s.stations.contains(station)) return true;
        if (!obtain(s, station, 1, stack, depth + 1)) return false;
        s.take(station, 1);
        s.stations.add(station);
        PlanStep st = new PlanStep(StepType.PLACE_STATION, station, 1);
        st.completion = station + " placed within reach";
        st.reason = "Required work station";
        s.steps.add(st);
        s.cost += 1;
        return true;
    }

    /** Groups identical ingredient alternative lists and counts how many of each are needed per craft. */
    static Map<List<String>, Integer> groupIngredients(List<List<String>> ingredients) {
        Map<List<String>, Integer> m = new LinkedHashMap<>();
        for (List<String> alts : ingredients) if (alts != null && !alts.isEmpty()) m.merge(alts, 1, Integer::sum);
        return m;
    }

    private boolean craft(State s, RecipeRecord r, String item, int need, Deque<String> stack, int depth) {
        int times = (int) Math.ceil(need / (double) Math.max(1, r.count));
        for (var e : groupIngredients(r.ingredients).entrySet()) {
            if (!obtainOneOf(s, e.getKey(), e.getValue() * times, stack, depth)) return false;
        }
        String station = null;
        if (r.needsCraftingTable()) {
            if (!ensureStation(s, CRAFTING_TABLE, stack, depth)) return false;
            station = CRAFTING_TABLE;
        }
        PlanStep st = new PlanStep(StepType.CRAFT, item, times * r.count);
        st.recipeId = r.id;
        st.station = station;
        st.arg("times", String.valueOf(times));
        st.requirement = "ingredients in inventory" + (station != null ? ", crafting table in reach" : "");
        st.completion = "inventory gains " + times * r.count + "x " + item;
        st.onFailure = "re-check ingredients and re-plan; if the recipe is unavailable on this server, try another recipe";
        st.reason = "Craft " + item + " via " + r.id;
        s.steps.add(st);
        s.cost += 0.5 * times;
        s.add(item, times * r.count);
        return true;
    }

    /** Obtain `qty` of any one alternative, consuming them from the simulated inventory. */
    private boolean obtainOneOf(State s, List<String> alts, int qty, Deque<String> stack, int depth) {
        for (String a : alts) if (s.have(a) >= qty) { s.take(a, qty); return true; }
        List<String> order = new ArrayList<>(alts);
        order.sort(Comparator.comparingInt((String a) -> -s.have(a)).thenComparingInt(a -> a.contains("oak_") && !a.contains("dark") && !a.contains("pale") ? 0 : 1));
        State best = null;
        int tried = 0;
        for (String a : order) {
            if (tried++ >= maxAlternatives) break;
            State c = s.copy();
            if (obtain(c, a, qty, stack, depth + 1)) {
                c.take(a, qty);
                if (best == null || c.cost < best.cost) best = c;
            }
        }
        if (best == null) return false;
        copyInto(best, s);
        return true;
    }

    private boolean smelt(State s, RecipeRecord r, String item, int need, Deque<String> stack, int depth) {
        List<String> input = r.ingredients.isEmpty() ? List.of() : r.ingredients.get(0);
        if (input.isEmpty()) return false;
        int times = (int) Math.ceil(need / (double) Math.max(1, r.count));
        if (!obtainOneOf(s, input, times, stack, depth)) return false;
        if (!ensureStation(s, FURNACE, stack, depth)) return false;
        // fuel
        String fuel = null; int fuelCount = 0;
        for (var f : FUEL_UNITS.entrySet()) {
            int c = (int) Math.ceil(times / f.getValue());
            if (s.have(f.getKey()) >= c) { fuel = f.getKey(); fuelCount = c; break; }
        }
        if (fuel == null) {
            // planks/logs: 1.5 items each
            int c = (int) Math.ceil(times / 1.5);
            List<String> woods = new ArrayList<>();
            for (var e : s.inv.entrySet()) if (e.getValue() >= c && (e.getKey().endsWith("_planks") || e.getKey().endsWith("_log"))) woods.add(e.getKey());
            if (!woods.isEmpty()) { fuel = woods.get(0); fuelCount = c; }
        }
        if (fuel == null) {
            State coal = s.copy();
            int cc = (int) Math.ceil(times / 8.0);
            boolean coalOk = obtain(coal, "minecraft:coal", cc, stack, depth + 1);
            State wood = s.copy();
            int wc = (int) Math.ceil(times / 1.5);
            boolean woodOk = obtain(wood, "minecraft:oak_log", wc, stack, depth + 1);
            if (!coalOk && !woodOk) return false;
            if (coalOk && (!woodOk || coal.cost <= wood.cost)) { copyInto(coal, s); fuel = "minecraft:coal"; fuelCount = cc; }
            else { copyInto(wood, s); fuel = "minecraft:oak_log"; fuelCount = wc; }
        }
        s.take(fuel, fuelCount);
        PlanStep st = new PlanStep(StepType.SMELT, item, times * r.count);
        st.recipeId = r.id;
        st.station = FURNACE;
        st.fuel = fuel; st.fuelCount = fuelCount;
        st.arg("input", input.get(0)).arg("times", String.valueOf(times));
        st.requirement = "furnace in reach, input and fuel in inventory";
        st.completion = "inventory gains " + times * r.count + "x " + item;
        st.onFailure = "wait for smelting; if the furnace is missing or broken, place a new one";
        st.reason = "Smelt " + input.get(0) + " into " + item;
        s.steps.add(st);
        s.cost += 0.3 * times;
        s.add(item, times * r.count);
        return true;
    }

    private boolean smith(State s, RecipeRecord r, String item, int need, Deque<String> stack, int depth) {
        for (int i = 0; i < need; i++) {
            for (List<String> alts : r.ingredients) {
                if (alts == null || alts.isEmpty()) continue;
                if (!obtainOneOf(s, alts, 1, stack, depth)) return false;
            }
        }
        if (!ensureStation(s, SMITHING_TABLE, stack, depth)) return false;
        PlanStep st = new PlanStep(StepType.SMITH, item, need);
        st.recipeId = r.id;
        st.station = SMITHING_TABLE;
        st.requirement = "template, base item and addition in inventory; smithing table in reach";
        st.completion = "inventory gains " + need + "x " + item;
        st.reason = "Smithing upgrade into " + item;
        s.steps.add(st);
        s.cost += 1.0 * need;
        s.add(item, need);
        return true;
    }

    private static void copyInto(State from, State to) {
        to.inv.clear(); to.inv.putAll(from.inv);
        to.stations.clear(); to.stations.addAll(from.stations);
        to.steps.clear(); to.steps.addAll(from.steps);
        to.cost = from.cost;
        to.missing.clear(); to.missing.addAll(from.missing);
    }
}
