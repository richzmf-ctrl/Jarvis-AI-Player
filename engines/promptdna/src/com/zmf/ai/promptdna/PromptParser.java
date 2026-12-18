package com.zmf.ai.promptdna;

import com.zmf.ai.architecturedna.Blueprint;
import com.zmf.ai.architecturedna.BlueprintRegistry;
import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.ItemRecord;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Deterministic natural-language interpreter (always available, no model needed).
 * Splits a prompt into clauses and maps each to one or more validated intents.
 */
public final class PromptParser {
    private static final Pattern SPLIT = Pattern.compile("\\s*(?:;|\\.\\s|,?\\s+then\\s+|,?\\s+and then\\s+|,?\\s+and\\s+(?=(?:build|get|find|collect|become|make|establish|prepare|upgrade|craft|mine|gather|explore)\\b))\\s*");
    private static final Pattern NUM = Pattern.compile("\\b(\\d{1,4})\\b");
    private static final Pattern BECOME = Pattern.compile("\\b(?:become|turn (?:me )?into|transform (?:me )?into|make me (?:into )?|play as|be like|i want to be|suit up as|gear up as)\\s+(?:an?\\s+|the\\s+)?(.+)");
    private static final Pattern BUILD = Pattern.compile("\\b(?:build|construct|create|make)\\s+(?:me\\s+|us\\s+)?(?:an?\\s+|the\\s+|my\\s+|our\\s+)?(.+)");
    private static final Pattern FULL_ARMOR = Pattern.compile("\\bfull\\s+(netherite|diamond|iron|golden|gold|chainmail|leather|copper)\\s+(?:armou?r|set|gear)");
    private static final Pattern OBTAIN = Pattern.compile("\\b(?:get|collect|mine|gather|craft|obtain|fetch|grab|chop|harvest|smelt)\\s+(?:me\\s+|us\\s+)?(?:(\\d{1,4})|some|a stack of|a few|an?)?\\s*(.+)");
    private static final Pattern FIND_STRUCT = Pattern.compile("\\b(?:find|locate|go to|search for)\\s+(?:an?\\s+|the\\s+|nearest\\s+)?(village|trial chambers?|ocean monument|nether fortress|fortress|bastion|stronghold|end city|woodland mansion|mansion|ruined portal)");
    private static final Pattern PREPARE = Pattern.compile("\\bprepare\\s+(?:me\\s+|us\\s+)?(?:for\\s+)?(?:the\\s+)?(ender dragon|dragon|wither|warden|elder guardian|nether|the end|end|night|raid)");
    private static final Pattern MODE = Pattern.compile("\\b(autonomous|assistant|shared|cinematic|observer|manual)\\s+mode\\b");

    private final HeroRegistry heroes;
    private final BlueprintRegistry blueprints;
    private final ItemKnowledgeBase kb;

    public PromptParser(HeroRegistry heroes, BlueprintRegistry blueprints, ItemKnowledgeBase kb) {
        this.heroes = heroes; this.blueprints = blueprints; this.kb = kb;
    }

    public List<Intent> parse(String prompt) {
        List<Intent> out = new ArrayList<>();
        String p = prompt.toLowerCase(Locale.ROOT).trim().replaceAll("[!?]+$", "").replaceAll("\\s+", " ");
        for (String clause : SPLIT.split(p)) {
            if (clause.isBlank()) continue;
            out.addAll(parseClause(clause.trim()));
        }
        if (out.isEmpty()) {
            Intent u = new Intent(Intent.Type.UNKNOWN);
            u.matched = prompt; u.confidence = 0;
            out.add(u);
        }
        return out;
    }

    List<Intent> parseClause(String c) {
        List<Intent> out = new ArrayList<>();
        Matcher m;
        // ---- control ----
        if (c.matches(".*\\b(stop|cancel|halt|abort|emergency|freeze)\\b.*") || c.contains("take over") || c.contains("give me control") || c.contains("let me play")) {
            out.add(new Intent(Intent.Type.STOP).arg("reason", "user request"));
            return out;
        }
        if ((m = MODE.matcher(c)).find()) {
            String mode = m.group(1).equals("observer") ? "cinematic" : m.group(1);
            out.add(new Intent(Intent.Type.SET_MODE).arg("mode", mode));
        }
        boolean watch = c.matches(".*\\bwhile i (watch|observe)\\b.*");
        if (c.matches(".*\\b(continue|resume|keep going|carry on|pick up where)\\b.*")) { out.add(new Intent(Intent.Type.RESUME)); return out; }
        if (c.matches(".*\\b(ascend|ascension|power cores?|unlock (my |new |a |some )?(super)?powers?|earn (my |new |some )?(super)?powers?)\\b.*")) { out.add(new Intent(Intent.Type.ASCEND)); return out; }
        if (c.contains("surprise me")) { out.add(new Intent(Intent.Type.SURPRISE)); return out; }
        if (c.matches(".*\\b(status|what are you doing|report|progress)\\b.*") && out.isEmpty()) { out.add(new Intent(Intent.Type.STATUS)); return out; }

        // ---- hero ----
        boolean gatherOnly = c.matches(".*\\b(everything|all the (items|gear|stuff)|what i need|necessary|required)\\b.*") && c.contains("become");
        if ((m = BECOME.matcher(c)).find()) {
            HeroPreset h = heroes.find(m.group(1));
            if (h == null) h = heroes.find(c);
            if (h != null) {
                out.add(new Intent(Intent.Type.BECOME_HERO).arg("hero", h.id).arg("gather_only", gatherOnly));
                if (watch) out.add(new Intent(Intent.Type.SET_MODE).arg("mode", "cinematic"));
                return out;
            }
        }
        if (c.contains("superhero upgrade") || c.contains("hero upgrade")) { out.add(new Intent(Intent.Type.SURPRISE)); return out; }

        // ---- base / structures ----
        if ((m = FIND_STRUCT.matcher(c)).find()) {
            String s = structure(m.group(1));
            out.add(new Intent(Intent.Type.FIND_STRUCTURE).arg("structure", s));
            if (c.matches(".*\\b(base|settle|home|establish)\\b.*")) out.add(new Intent(Intent.Type.ESTABLISH_BASE).arg("structure", s));
            return out;
        }
        if (c.matches(".*\\b(establish|set up|setup|make|start)\\b.*\\bbase\\b.*")) { out.add(new Intent(Intent.Type.ESTABLISH_BASE)); return out; }

        // ---- preparation ----
        if ((m = PREPARE.matcher(c)).find()) {
            out.add(new Intent(Intent.Type.PREPARE_FOR).arg("target", target(m.group(1))));
            return out;
        }

        // ---- equipment ----
        if ((m = FULL_ARMOR.matcher(c)).find()) {
            String mat = m.group(1).equals("gold") ? "golden" : m.group(1);
            for (String piece : new String[]{"helmet", "chestplate", "leggings", "boots"}) {
                String id = "minecraft:" + mat + "_" + piece;
                if (kb.item(id) != null) out.add(new Intent(Intent.Type.OBTAIN).arg("item", id).arg("count", 1).arg("equip", true));
            }
            if (!out.isEmpty()) return out;
        }
        if (c.matches(".*\\b(strongest|best|better|stronger|top)\\b.*\\b(armou?r)\\b.*")) { out.add(new Intent(Intent.Type.OBTAIN_BEST).arg("category", "armor")); return out; }
        if (c.matches(".*\\b(strongest|best|better|stronger|alternative)\\b.*\\b(weapons?|sword)\\b.*")) { out.add(new Intent(Intent.Type.UPGRADE).arg("category", "weapon")); return out; }
        if (c.matches(".*\\bupgrade\\b.*")) {
            String cat = c.contains("armor") || c.contains("armour") ? "armor" : c.contains("weapon") || c.contains("sword") ? "weapon" : c.contains("tool") || c.contains("pickaxe") ? "tools" : "all";
            out.add(new Intent(Intent.Type.UPGRADE).arg("category", cat));
            return out;
        }

        // ---- building ----
        if ((m = BUILD.matcher(c)).find() || c.contains("headquarters") || c.contains("laboratory") || c.contains("tower")) {
            String what = m != null && m.find(0) ? m.group(1) : c;
            Blueprint b = blueprints.find(what);
            if (b == null) b = blueprints.find(c);
            if (b != null) { out.add(new Intent(Intent.Type.BUILD).arg("blueprint", b.id)); return out; }
        }

        // ---- supplies / exploration ----
        if (c.matches(".*\\b(supplies|provisions|resources|materials)\\b.*")) {
            out.add(new Intent(Intent.Type.GATHER_SUPPLIES));
            if (watch) out.add(new Intent(Intent.Type.SET_MODE).arg("mode", "cinematic"));
            return out;
        }
        if (c.matches(".*\\b(explore|wander|scout|look around)\\b.*")) { out.add(new Intent(Intent.Type.EXPLORE)); return out; }

        // ---- generic obtain ----
        if ((m = OBTAIN.matcher(c)).find()) {
            String what = m.group(2).replaceAll("\\b(for me|please|now|from the world)\\b", "").trim();
            String item = resolve(what);
            if (item != null) {
                int count = m.group(1) != null ? Integer.parseInt(m.group(1)) : defaultCount(item, c);
                out.add(new Intent(Intent.Type.OBTAIN).arg("item", item).arg("count", count));
                return out;
            }
        }
        if (out.isEmpty()) {
            // last resort: a hero name anywhere means "become"
            HeroPreset h = heroes.find(c);
            if (h != null) out.add(new Intent(Intent.Type.BECOME_HERO).arg("hero", h.id).arg("gather_only", gatherOnly));
        }
        return out;
    }

    private String resolve(String phrase) {
        String p = phrase.replaceAll("^(some|more|a|an|the)\\s+", "").replaceAll("\\s+(blocks?|items?)$", "").trim();
        if (p.endsWith("wood") || p.equals("logs") || p.equals("log") || p.equals("trees")) return "minecraft:oak_log";
        if (p.equals("stone")) return "minecraft:cobblestone";
        if (p.equals("food")) return "minecraft:cooked_beef";
        if (p.equals("iron")) return "minecraft:iron_ingot";
        if (p.equals("gold")) return "minecraft:gold_ingot";
        if (p.equals("diamonds") || p.equals("diamond")) return "minecraft:diamond";
        String id = kb.resolveItem(p);
        if (id == null && p.endsWith("s")) id = kb.resolveItem(p.substring(0, p.length() - 1));
        return id;
    }

    private int defaultCount(String item, String clause) {
        if (clause.contains("stack")) return 64;
        if (clause.contains("a few") || clause.contains("some")) return 8;
        ItemRecord r = kb.item(item);
        if (r != null && r.maxStack == 1) return 1;
        return 16;
    }

    private static String structure(String s) {
        return switch (s) {
            case "fortress" -> "nether_fortress";
            case "mansion" -> "woodland_mansion";
            case "trial chamber" -> "trial_chambers";
            default -> s.replace(' ', '_');
        };
    }

    private static String target(String s) {
        return switch (s) {
            case "dragon", "ender dragon" -> "ender_dragon";
            case "the end" -> "end";
            case "elder guardian" -> "elder_guardian";
            default -> s.replace(' ', '_');
        };
    }
}
