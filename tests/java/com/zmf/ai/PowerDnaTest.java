package com.zmf.ai;

import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.powerdna.CandidateScore;
import com.zmf.ai.powerdna.HeroLoadout;
import com.zmf.ai.powerdna.PowerMatcher;
import com.zmf.ai.powerdna.PowerWeights;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PowerDnaTest {
    static ItemKnowledgeBase kb;
    static HeroRegistry heroes;

    @BeforeAll static void load() throws Exception {
        kb = VanillaData.kb();
        assumeTrue(kb != null, "Minecraft 26.4 client jar not available");
        heroes = new HeroRegistry();
        heroes.loadBundled(PowerDnaTest.class.getClassLoader(), "avengers");
    }

    static String describe(HeroLoadout lo) {
        StringBuilder sb = new StringBuilder(lo.heroName + "\n");
        lo.slots.forEach((k, v) -> sb.append("  ").append(v).append('\n'));
        lo.support.forEach(v -> sb.append("  support ").append(v.item).append(' ').append(v.reason).append('\n'));
        lo.coverage.forEach(c -> sb.append("  ability ").append(c.abilityName()).append(" -> ").append(c.bestItem()).append(" [").append(c.status()).append("]\n"));
        lo.unavailable.forEach(u -> sb.append("  UNAVAILABLE ").append(u).append('\n'));
        return sb.toString();
    }

    @Test @DisplayName("Acceptance 12/13: all eleven presets selectable and produce different acquisition plans")
    void sixDistinctLoadouts() {
        assertEquals(11, heroes.all().size(), heroes.errors().toString());
        Set<String> signatures = new HashSet<>();
        for (HeroPreset h : heroes.all()) {
            HeroLoadout lo = new PowerMatcher(kb).match(h, Map.of(), new PowerWeights());
            System.out.println(describe(lo));
            assertFalse(lo.obtainGoals.isEmpty(), h.id);
            signatures.add(lo.obtainGoals.keySet().toString());
        }
        assertEquals(11, signatures.size(), "every hero must produce a different equipment plan");
    }

    @Test @DisplayName("Thor: lightning comes from a trident; Hulk transformation is reported unavailable in vanilla")
    void honestCoverage() {
        HeroLoadout thor = new PowerMatcher(kb).match(heroes.get("thor"), Map.of(), new PowerWeights());
        var lightning = thor.coverage.stream().filter(c -> c.abilityId().equals("lightning")).findFirst().orElseThrow();
        assertEquals("minecraft:trident", lightning.bestItem());
        HeroLoadout hulk = new PowerMatcher(kb).match(heroes.get("hulk"), Map.of(), new PowerWeights());
        var tr = hulk.coverage.stream().filter(c -> c.abilityId().equals("transformation")).findFirst().orElseThrow();
        assertTrue(tr.status().startsWith("UNAVAILABLE"), tr.status());
    }

    @Test @DisplayName("Captain America gets a shield; Hawkeye gets a bow")
    void signatureGear() {
        HeroLoadout cap = new PowerMatcher(kb).match(heroes.get("captain_america"), Map.of(), new PowerWeights());
        assertEquals("minecraft:shield", cap.slots.get("offhand").item);
        HeroLoadout hawk = new PowerMatcher(kb).match(heroes.get("hawkeye"), Map.of(), new PowerWeights());
        assertEquals("minecraft:bow", hawk.slots.get("ranged").item);
    }

    @Test @DisplayName("User-customised weights change the ranking")
    void customWeights() {
        PowerWeights eff = new PowerWeights();
        eff.abilitySimilarity = 0; eff.effectiveness = 1; eff.obtainability = 0; eff.compatibility = 0; eff.resourceEfficiency = 0; eff.visualSimilarity = 0;
        PowerWeights cheap = new PowerWeights();
        cheap.abilitySimilarity = 0; cheap.effectiveness = 0; cheap.obtainability = 1; cheap.compatibility = 0; cheap.resourceEfficiency = 1; cheap.visualSimilarity = 0;
        HeroPreset widow = heroes.get("black_widow");
        CandidateScore a = new PowerMatcher(kb).match(widow, Map.of(), eff).slots.get("chest");
        CandidateScore b = new PowerMatcher(kb).match(widow, Map.of(), cheap).slots.get("chest");
        assertNotEquals(a.item, b.item, "effectiveness-only and cost-only weights should pick different chest armor");
    }
}
