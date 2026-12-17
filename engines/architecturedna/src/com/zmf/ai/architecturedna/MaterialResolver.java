package com.zmf.ai.architecturedna;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;

/**
 * Adapts a blueprint's material roles to the actual world: prefers the hero's preferred
 * blocks if they are in the inventory or obtainable, otherwise falls back. Produces the
 * bill of materials and the shortage list that drive resource gathering.
 */
public final class MaterialResolver {
    public record Result(Map<String, String> roleToBlock, Map<String, Integer> billOfMaterials,
                         Map<String, Integer> shortages, Map<String, String> notes) {}

    private MaterialResolver() {}

    /**
     * @param inInventory  count of a block item currently held
     * @param obtainable   whether the planner can obtain the block in this world
     */
    public static Result resolve(Blueprint bp, List<Placement> placements, ToIntFunction<String> inInventory,
                                 Predicate<String> obtainable, Map<String, String> overrides) {
        Map<String, Integer> roleCounts = new LinkedHashMap<>();
        for (Placement p : placements) if (!p.isClear()) roleCounts.merge(p.role(), 1, Integer::sum);
        Map<String, String> roleToBlock = new LinkedHashMap<>();
        Map<String, String> notes = new LinkedHashMap<>();
        for (var e : roleCounts.entrySet()) {
            String role = e.getKey();
            int needed = e.getValue();
            if (overrides != null && overrides.containsKey(role)) { roleToBlock.put(role, overrides.get(role)); notes.put(role, "user override"); continue; }
            Blueprint.Material m = bp.materials.get(role);
            if (m == null) { roleToBlock.put(role, "minecraft:cobblestone"); notes.put(role, "role not defined; using cobblestone"); continue; }
            String chosen = null;
            // 1) preferred block already fully in inventory
            for (String b : m.preferred) if (inInventory.applyAsInt(b) >= needed) { chosen = b; notes.put(role, "preferred, already in inventory"); break; }
            // 2) preferred and obtainable
            if (chosen == null) for (String b : m.preferred) if (obtainable.test(b)) { chosen = b; notes.put(role, "preferred, will be gathered/crafted"); break; }
            // 3) fallback in inventory, then obtainable
            if (chosen == null) for (String b : m.fallback) if (inInventory.applyAsInt(b) >= needed) { chosen = b; notes.put(role, "fallback, in inventory"); break; }
            if (chosen == null) for (String b : m.fallback) if (obtainable.test(b)) { chosen = b; notes.put(role, "fallback, preferred materials unavailable"); break; }
            if (chosen == null) { chosen = m.fallback.isEmpty() ? (m.preferred.isEmpty() ? "minecraft:cobblestone" : m.preferred.get(0)) : m.fallback.get(0); notes.put(role, "no obtainable option found; build will pause for this material"); }
            roleToBlock.put(role, chosen);
        }
        Map<String, Integer> bom = new LinkedHashMap<>();
        for (var e : roleCounts.entrySet()) bom.merge(roleToBlock.get(e.getKey()), e.getValue(), Integer::sum);
        Map<String, Integer> shortages = new LinkedHashMap<>();
        for (var e : bom.entrySet()) {
            int missing = e.getValue() - inInventory.applyAsInt(e.getKey());
            if (missing > 0) shortages.put(e.getKey(), missing);
        }
        return new Result(roleToBlock, bom, shortages, notes);
    }
}
