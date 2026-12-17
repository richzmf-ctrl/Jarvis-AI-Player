package com.zmf.ai.herodna;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Combines several active hero inspirations into one synthetic preset (e.g. "Iron Man + Thor"). */
public final class HeroBlend {
    private HeroBlend() {}

    public static HeroPreset blend(List<HeroPreset> heroes, List<Double> weights) {
        if (heroes.size() == 1) return heroes.get(0);
        HeroPreset out = new HeroPreset();
        StringBuilder id = new StringBuilder("blend");
        StringBuilder name = new StringBuilder();
        double total = 0;
        for (int i = 0; i < heroes.size(); i++) total += weight(weights, i);
        Map<String, HeroPreset.Ability> abilities = new LinkedHashMap<>();
        Map<String, HeroPreset.Equivalent> equivalents = new LinkedHashMap<>();
        out.combat.aggression = 0;
        out.combat.caution = 0;
        for (int i = 0; i < heroes.size(); i++) {
            HeroPreset h = heroes.get(i);
            double w = weight(weights, i) / total;
            id.append('_').append(h.id);
            if (name.length() > 0) name.append(" + ");
            name.append(h.name);
            for (HeroPreset.Ability a : h.abilities) {
                HeroPreset.Ability c = abilities.computeIfAbsent(h.id + "." + a.id, k -> {
                    HeroPreset.Ability n = new HeroPreset.Ability();
                    n.id = k; n.name = a.name; n.primary = a.primary; n.tags = a.tags; n.weight = 0;
                    return n;
                });
                c.weight += a.weight * w;
            }
            for (HeroPreset.Equivalent q : h.vanillaEquivalents) equivalents.putIfAbsent(q.item + "|" + q.enchantments, q);
            out.moddedPriorities.addAll(h.moddedPriorities);
            out.limitations.addAll(h.limitations);
            out.visual.colors.addAll(h.visual.colors);
            out.visual.keywords.addAll(h.visual.keywords);
            out.combat.aggression += h.combat.aggression * w;
            out.combat.caution += h.combat.caution * w;
            out.combat.useShield |= h.combat.useShield;
            out.combat.preferStealth |= h.combat.preferStealth;
            out.movement.preferred.addAll(h.movement.preferred);
        }
        out.id = id.toString().length() > 48 ? id.substring(0, 48) : id.toString();
        out.name = name.toString();
        out.character = name.toString();
        out.description = "Blended inspiration: " + name;
        out.abilities.addAll(abilities.values());
        out.abilities.forEach(a -> a.weight = Math.max(0.01, Math.min(10, a.weight)));
        out.vanillaEquivalents.addAll(equivalents.values());
        out.headquarters = heroes.get(0).headquarters;
        out.armor = heroes.get(0).armor;
        out.combat.range = heroes.get(0).combat.range;
        out.source = "blend";
        return out;
    }

    private static double weight(List<Double> w, int i) { return w != null && i < w.size() ? Math.max(0.01, w.get(i)) : 1.0; }
}
