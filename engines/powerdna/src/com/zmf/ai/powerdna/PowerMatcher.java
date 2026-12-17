package com.zmf.ai.powerdna;

import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.itemdna.EquipSlot;
import com.zmf.ai.itemdna.ItemCategory;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.livingplayer.plan.ObtainPlanner;
import com.zmf.ai.livingplayer.plan.Plan;
import com.zmf.ai.livingplayer.plan.PlanStep;
import com.zmf.ai.livingplayer.plan.StepType;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * ZMF PowerDNA: matches a hero's desired abilities against what the CURRENT world really
 * offers (vanilla + installed mods, from ItemDNA) and picks the best obtainable equivalent
 * per equipment slot. Abilities with no real equivalent are reported as unavailable - the
 * engine never pretends an ability exists.
 */
public final class PowerMatcher {
    public static final List<String> SLOTS = List.of("head", "chest", "legs", "feet", "mainhand", "ranged", "offhand", "mobility");

    private final ItemKnowledgeBase kb;
    private final ObtainPlanner planner;
    private final Map<String, Plan> planCache = new HashMap<>();
    private int planLimitPerSlot = 6;

    public PowerMatcher(ItemKnowledgeBase kb) {
        this.kb = kb;
        this.planner = new ObtainPlanner(kb);
    }

    public PowerMatcher planLimitPerSlot(int n) { this.planLimitPerSlot = n; return this; }

    public HeroLoadout match(HeroPreset hero, Map<String, Integer> inventory, PowerWeights weights) {
        PowerWeights w = weights.normalized();
        planCache.clear();
        Map<String, Double> want = abilityVector(hero);
        double wantTotal = want.values().stream().mapToDouble(Double::doubleValue).sum();
        HeroLoadout out = new HeroLoadout();
        out.heroId = hero.id;
        out.heroName = hero.name;
        Set<String> heroTags = want.keySet();
        boolean wantsShield = hero.combat.useShield || heroTags.contains("shield_defense");

        for (String slot : SLOTS) {
            if (slot.equals("offhand") && !wantsShield) continue;
            List<ItemRecord> pool = candidates(slot);
            if (pool.isEmpty()) continue;
            List<CandidateScore> scored = new ArrayList<>();
            for (ItemRecord r : pool) scored.add(preScore(hero, r, slot, want, wantTotal, inventory, w));
            scored.sort(Comparator.comparingDouble((CandidateScore c) -> c.total).reversed());
            List<CandidateScore> finalists = new ArrayList<>(scored.subList(0, Math.min(planLimitPerSlot, scored.size())));
            for (CandidateScore c : finalists) finish(c, inventory, w);
            finalists.sort(Comparator.comparingDouble((CandidateScore c) -> (c.feasible ? 1 : 0) * 10 + c.total).reversed());
            CandidateScore best = finalists.get(0);
            if (!best.feasible) {
                out.notes.add(slot + ": best match " + best.item + " is not obtainable in this world; leaving slot as-is");
                continue;
            }
            out.slots.put(slot, best);
        }
        // keep the armour set coherent: elytra occupies the chest slot, so carry it as mobility gear only
        CandidateScore mob = out.slots.get("mobility");
        if (mob != null && "minecraft:elytra".equals(mob.item) && out.slots.containsKey("chest"))
            out.notes.add("Elytra and a chestplate share the chest slot: the AI wears the chestplate in combat and swaps to the elytra for flight.");

        // support items from the preset's curated equivalents that exist in this world
        for (HeroPreset.Equivalent q : hero.vanillaEquivalents) {
            if (!"support".equals(q.slot)) continue;
            ItemRecord r = kb.item(q.item);
            if (r == null) { out.unavailable.add(q.item + " does not exist in this game version/modpack"); continue; }
            CandidateScore c = new CandidateScore();
            c.item = q.item; c.slot = "support"; c.enchantments = q.enchantments;
            c.abilitiesCovered.addAll(q.abilities);
            finish(c, inventory, w);
            c.reason = q.purpose + (q.notes.isEmpty() ? "" : " - " + q.notes);
            if (c.feasible) { out.support.add(c); out.obtainGoals.merge(q.item, q.count, Math::max); }
            else out.unavailable.add(q.item + " cannot currently be obtained (" + q.requirement + ")");
        }
        // modded priorities: look for installed content by keyword/ability
        for (HeroPreset.ModdedPriority mp : hero.moddedPriorities) {
            ItemRecord bestMod = null; int bestHits = 0;
            for (ItemRecord r : kb.items()) {
                if (r.isVanilla()) continue;
                int hits = 0;
                String hay = (r.id + " " + r.displayName + " " + String.join(" ", r.description)).toLowerCase(Locale.ROOT);
                for (String k : mp.keywords) if (hay.contains(k.toLowerCase(Locale.ROOT))) hits += 2;
                for (String a : mp.abilities) if (r.hasAbility(a)) hits += r.hasVerifiedAbility(a) ? 2 : 1;
                if (hits > bestHits) { bestHits = hits; bestMod = r; }
            }
            if (bestMod != null && bestHits >= 2) {
                CandidateScore c = new CandidateScore();
                c.item = bestMod.id; c.slot = "mod:" + mp.name; c.fromMod = true;
                bestMod.abilities.forEach((a, v) -> { c.abilitiesCovered.add(a); if (!v) c.unverifiedAbilities.add(a); });
                finish(c, inventory, w);
                c.reason = "Installed mod content matching '" + mp.name + "'" + (c.unverifiedAbilities.isEmpty() ? "" : " (abilities unverified: " + c.unverifiedAbilities + ")");
                out.support.add(c);
                if (c.feasible) out.obtainGoals.merge(c.item, 1, Math::max);
            }
        }
        for (CandidateScore c : out.slots.values()) out.obtainGoals.merge(c.item, 1, Math::max);

        // ability coverage report
        for (HeroPreset.Ability a : hero.abilities) {
            String best = null; boolean verified = false; String status;
            List<CandidateScore> chosen = new ArrayList<>(out.slots.values());
            chosen.addAll(out.support);
            double bestScore = 0;
            for (CandidateScore c : chosen) {
                double sc = 0; boolean v = false;
                for (int ti = 0; ti < a.tags.size(); ti++) {
                    String t = a.tags.get(ti);
                    if (!c.abilitiesCovered.contains(t)) continue;
                    boolean tv = !c.unverifiedAbilities.contains(t);
                    sc += (ti == 0 ? 1.5 : 1.0) * (tv ? 1.0 : 0.5);
                    v |= tv;
                }
                if (sc > bestScore) { bestScore = sc; best = c.item; verified = v; }
            }
            if (best != null) status = verified ? "covered" : "covered (unverified)";
            else {
                ItemRecord any = null;
                for (String t : a.tags) for (ItemRecord r : kb.withAbility(t)) {
                    if (any == null || (r.hasVerifiedAbility(t) && !any.hasVerifiedAbility(t))) any = r;
                }
                if (any != null) { best = any.id; verified = a.tags.stream().anyMatch(any::hasVerifiedAbility); status = "available, not in loadout"; }
                else { status = "UNAVAILABLE - no item or installed mod provides this ability"; out.unavailable.add(a.name + ": no equivalent in this world"); }
            }
            out.coverage.add(new HeroLoadout.AbilityCoverage(a.id, a.name, best, verified, status));
        }
        out.notes.addAll(hero.limitations);
        return out;
    }

    static Map<String, Double> abilityVector(HeroPreset hero) {
        Map<String, Double> v = new LinkedHashMap<>();
        for (HeroPreset.Ability a : hero.abilities)
            for (String t : a.tags) v.merge(t, a.weight * (a.primary ? 1.0 : 0.6), Double::sum);
        return v;
    }

    private List<ItemRecord> candidates(String slot) {
        List<ItemRecord> out = new ArrayList<>();
        for (ItemRecord r : kb.items()) {
            boolean ok = switch (slot) {
                case "head" -> r.category == ItemCategory.ARMOR && r.equipSlot == EquipSlot.HEAD;
                case "chest" -> r.category == ItemCategory.ARMOR && r.equipSlot == EquipSlot.CHEST;
                case "legs" -> r.category == ItemCategory.ARMOR && r.equipSlot == EquipSlot.LEGS;
                case "feet" -> r.category == ItemCategory.ARMOR && r.equipSlot == EquipSlot.FEET;
                case "mainhand" -> r.category == ItemCategory.WEAPON;
                case "ranged" -> r.category == ItemCategory.RANGED_WEAPON || r.path().equals("trident");
                case "offhand" -> r.category == ItemCategory.SHIELD;
                case "mobility" -> r.category == ItemCategory.MOBILITY || (r.mobility >= 0.5 && r.equipSlot != EquipSlot.NONE);
                default -> false;
            };
            if (ok) out.add(r);
        }
        return out;
    }

    private CandidateScore preScore(HeroPreset hero, ItemRecord r, String slot, Map<String, Double> want, double wantTotal,
                                    Map<String, Integer> inv, PowerWeights w) {
        CandidateScore c = new CandidateScore();
        c.item = r.id; c.slot = slot; c.fromMod = !r.isVanilla();
        double hit = 0;
        for (var e : want.entrySet()) {
            Boolean verified = r.abilities.get(e.getKey());
            if (verified == null) continue;
            hit += e.getValue() * (verified ? 1.0 : 0.5);
            c.abilitiesCovered.add(e.getKey());
            if (!verified) c.unverifiedAbilities.add(e.getKey());
        }
        double sim = wantTotal <= 0 ? 0 : Math.min(1, hit / (0.4 * wantTotal));
        for (HeroPreset.Equivalent q : hero.vanillaEquivalents) {
            if (q.item.equals(r.id) && (q.slot.equals(slot) || "support".equals(q.slot))) {
                sim = Math.max(sim, 0.5 + 0.1 * (5 - Math.max(1, Math.min(5, q.priority))));
                c.enchantments = q.enchantments;
                for (String a : q.abilities) if (!c.abilitiesCovered.contains(a)) c.abilitiesCovered.add(a);
                c.reason = q.purpose;
            }
        }
        if (c.fromMod) {
            String hay = (r.id + " " + r.displayName + " " + String.join(" ", r.description)).toLowerCase(Locale.ROOT);
            for (HeroPreset.ModdedPriority mp : hero.moddedPriorities)
                for (String k : mp.keywords) if (hay.contains(k.toLowerCase(Locale.ROOT))) { sim = Math.max(sim, 0.85); c.reason = "matches modded priority '" + mp.name + "'"; }
        }
        c.ability = sim;
        c.effectiveness = switch (slot) {
            case "head", "chest", "legs", "feet", "offhand" -> r.defense;
            case "mainhand", "ranged" -> r.combat;
            case "mobility" -> r.mobility;
            default -> 0.5;
        };
        String hay = r.path();
        double vis = 0;
        List<String> visual = new ArrayList<>(hero.visual.keywords);
        visual.addAll(hero.armor.preferredMaterials);
        visual.addAll(hero.visual.colors);
        for (String k : visual) if (!k.isBlank() && hay.contains(k.toLowerCase(Locale.ROOT))) vis = 1;
        c.visual = vis;
        c.compatibility = c.fromMod && !c.unverifiedAbilities.isEmpty() ? 0.6 : "minecraft:elytra".equals(r.id) ? 0.7 : 1.0;
        c.inInventory = inv.getOrDefault(r.id, 0) > 0;
        // provisional obtainability/efficiency until planned
        c.obtainability = c.inInventory ? 1 : 0.5;
        c.efficiency = 0.5;
        c.total = total(c, w);
        return c;
    }

    private void finish(CandidateScore c, Map<String, Integer> inv, PowerWeights w) {
        c.inInventory = inv.getOrDefault(c.item, 0) > 0;
        if (c.inInventory) {
            c.feasible = true; c.obtainability = 1; c.efficiency = 1; c.planCost = 0;
        } else {
            Plan p = planCache.computeIfAbsent(c.item, id -> planner.planObtain(inv, Set.of(), id, 1));
            c.feasible = p.feasible;
            c.planCost = p.cost;
            c.obtainability = p.feasible ? 1.0 / (1.0 + p.cost / 80.0) : 0;
            int raw = 0;
            for (PlanStep s : p.steps) if (s.type == StepType.GATHER || s.type == StepType.EXPLORE) raw += s.count;
            c.efficiency = p.feasible ? 1.0 / (1.0 + raw / 40.0) : 0;
        }
        c.total = total(c, w);
    }

    private static double total(CandidateScore c, PowerWeights w) {
        return w.abilitySimilarity * c.ability + w.effectiveness * c.effectiveness + w.obtainability * c.obtainability
                + w.compatibility * c.compatibility + w.resourceEfficiency * c.efficiency + w.visualSimilarity * c.visual;
    }
}
