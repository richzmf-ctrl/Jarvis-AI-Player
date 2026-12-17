package com.zmf.ai.promptdna;

import com.zmf.ai.architecturedna.BlueprintRegistry;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.livingplayer.ControlMode;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Allowlist validation for intents coming from the language model (or anywhere else). */
public final class IntentValidator {
    private static final Set<String> CATEGORIES = Set.of("armor", "weapon", "tools", "ranged", "all");
    private static final Set<String> STRUCTURES = Set.of("village", "trial_chambers", "ocean_monument", "nether_fortress", "bastion", "stronghold", "end_city", "woodland_mansion", "ruined_portal");
    private static final Set<String> TARGETS = Set.of("ender_dragon", "wither", "warden", "elder_guardian", "nether", "end", "night", "raid");

    private final HeroRegistry heroes;
    private final BlueprintRegistry blueprints;
    private final ItemKnowledgeBase kb;

    public IntentValidator(HeroRegistry h, BlueprintRegistry b, ItemKnowledgeBase kb) { heroes = h; blueprints = b; this.kb = kb; }

    public List<String> validate(Intent i) {
        List<String> e = new ArrayList<>();
        if (i == null || i.type == null) { e.add("missing type"); return e; }
        for (String k : i.args.keySet()) if (!k.matches("[a-z_]{1,24}")) e.add("bad arg name " + k);
        for (String v : i.args.values()) if (v == null || v.length() > 96) e.add("arg too long");
        switch (i.type) {
            case BECOME_HERO -> { if (heroes.get(i.arg("hero")) == null) e.add("unknown hero " + i.arg("hero")); }
            case BUILD -> { if (blueprints.get(i.arg("blueprint")) == null) e.add("unknown blueprint " + i.arg("blueprint")); }
            case OBTAIN -> {
                if (kb.item(i.arg("item")) == null) e.add("unknown item " + i.arg("item"));
                else if (kb.recipesFor(i.arg("item")).isEmpty() && kb.gatherRulesFor(i.arg("item")).isEmpty())
                    e.add(i.arg("item") + " cannot be obtained in survival gameplay (no recipe or source)");
                try { int c = Integer.parseInt(i.args.getOrDefault("count", "1")); if (c < 1 || c > 2304) e.add("count out of range"); }
                catch (NumberFormatException ex) { e.add("count not a number"); }
            }
            case OBTAIN_BEST, UPGRADE -> { if (!CATEGORIES.contains(i.args.getOrDefault("category", "all"))) e.add("bad category"); }
            case FIND_STRUCTURE, ESTABLISH_BASE -> { String s = i.arg("structure"); if (s != null && !STRUCTURES.contains(s)) e.add("unknown structure " + s); }
            case PREPARE_FOR -> { if (!TARGETS.contains(i.args.getOrDefault("target", ""))) e.add("unknown target"); }
            case SET_MODE -> { try { ControlMode.valueOf(i.args.getOrDefault("mode", "").toUpperCase()); } catch (IllegalArgumentException ex) { e.add("unknown mode"); } }
            default -> {}
        }
        return e;
    }
}
