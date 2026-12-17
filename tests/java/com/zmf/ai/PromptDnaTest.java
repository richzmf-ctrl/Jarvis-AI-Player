package com.zmf.ai;

import com.zmf.ai.architecturedna.BlueprintRegistry;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.livingplayer.Mission;
import com.zmf.ai.livingplayer.Objective;
import com.zmf.ai.promptdna.Intent;
import com.zmf.ai.promptdna.IntentValidator;
import com.zmf.ai.promptdna.LocalLanguageModel;
import com.zmf.ai.promptdna.MissionFactory;
import com.zmf.ai.promptdna.PromptEngine;
import com.zmf.ai.promptdna.PromptParser;
import com.zmf.ai.powerdna.PowerWeights;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PromptDnaTest {
    static ItemKnowledgeBase kb;
    static HeroRegistry heroes;
    static BlueprintRegistry bps;
    static PromptParser parser;

    @BeforeAll static void load() throws Exception {
        kb = VanillaData.kb();
        assumeTrue(kb != null, "Minecraft 26.4 client jar not available");
        heroes = new HeroRegistry();
        heroes.loadBundled(PromptDnaTest.class.getClassLoader(), "avengers");
        bps = new BlueprintRegistry();
        bps.loadBundled(PromptDnaTest.class.getClassLoader());
        parser = new PromptParser(heroes, bps, kb);
    }

    @ParameterizedTest(name = "{0}")
    @DisplayName("Acceptance 14: every example prompt maps to executable intents")
    @CsvSource(delimiter = '|', value = {
            "Become Iron Man.|BECOME_HERO|hero=iron_man",
            "Collect everything necessary to become Thor.|BECOME_HERO|hero=thor",
            "Build me an Avengers headquarters.|BUILD|blueprint=avengers_training_facility",
            "Find the strongest armor available.|OBTAIN_BEST|category=armor",
            "Get me full Netherite armor.|OBTAIN|item=minecraft:netherite_helmet",
            "Upgrade my weapons.|UPGRADE|category=weapon",
            "Build Stark Tower.|BUILD|blueprint=stark_tower",
            "Find a village and establish a base nearby.|FIND_STRUCTURE|structure=village",
            "Collect supplies while I watch.|GATHER_SUPPLIES|",
            "Become Hulk using the items available in this modpack.|BECOME_HERO|hero=hulk",
            "Prepare me for the Ender Dragon.|PREPARE_FOR|target=ender_dragon",
            "Find a better alternative to my current weapon.|UPGRADE|category=weapon",
            "Build a secret underground laboratory.|BUILD|blueprint=gamma_lab",
            "Continue the mission you were working on.|RESUME|",
            "Surprise me with a new superhero upgrade.|SURPRISE|",
            "Get me 20 iron|OBTAIN|item=minecraft:iron_ingot",
            "stop|STOP|"})
    void examplePrompts(String prompt, String type, String arg) {
        List<Intent> intents = parser.parse(prompt);
        Intent first = intents.get(0);
        assertEquals(Intent.Type.valueOf(type), first.type, prompt + " -> " + intents);
        if (arg != null && !arg.isEmpty()) {
            String[] kv = arg.split("=");
            assertEquals(kv[1], first.arg(kv[0]), prompt + " -> " + intents);
        }
        IntentValidator v = new IntentValidator(heroes, bps, kb);
        for (Intent i : intents) assertTrue(v.validate(i).isEmpty(), i + " " + v.validate(i));
        // every intent becomes objectives with requirement/completion/failure/recovery specs
        Mission m = new MissionFactory(1).create(prompt, intents, new MissionFactory.Context(kb, heroes, bps, Map.of(), new PowerWeights(), "iron_man"));
        if (first.type != Intent.Type.RESUME && first.type != Intent.Type.STOP) {
            assertFalse(m.objectives.isEmpty(), prompt);
            for (Objective o : m.objectives) {
                if (o.status == Objective.Status.BLOCKED) { assertFalse(o.lastError.isEmpty()); continue; }
                assertFalse(o.completion.isEmpty(), "completion condition missing for " + o);
                assertFalse(o.onFailure.isEmpty(), "failure handling missing for " + o);
                assertFalse(o.recovery.isEmpty(), "recovery missing for " + o);
            }
        }
    }

    @Test @DisplayName("Village + base prompt yields both objectives")
    void villageBase() {
        List<Intent> i = parser.parse("Find a village and establish a base nearby.");
        assertEquals(2, i.size(), i.toString());
        assertEquals(Intent.Type.ESTABLISH_BASE, i.get(1).type);
    }

    @Test @DisplayName("Become Iron Man produces an open-ended staged mission")
    void becomeIronMan() {
        Mission m = new MissionFactory(1).create("Become Iron Man", parser.parse("Become Iron Man"),
                new MissionFactory.Context(kb, heroes, bps, Map.of(), new PowerWeights(), null));
        m.objectives.forEach(o -> System.out.println("  " + o.type + " " + o.title + " " + o.args + (o.lastError.isEmpty() ? "" : " BLOCKED: " + o.lastError)));
        assertTrue(m.openEnded);
        assertEquals("iron_man", m.heroId);
        assertTrue(m.objectives.stream().anyMatch(o -> o.type == Objective.Type.ESTABLISH_BASE && "stark_tower".equals(o.arg("blueprint"))));
    }

    @Test @DisplayName("Language-model output is validated, never executed")
    void modelOutputValidated() {
        LocalLanguageModel evil = new LocalLanguageModel() {
            public boolean available() { return true; }
            public String name() { return "fake"; }
            public String complete(String p, int n) {
                return "{\"intents\":[{\"type\":\"RUN_CODE\",\"args\":{\"cmd\":\"rm -rf /\"}},{\"type\":\"OBTAIN\",\"args\":{\"item\":\"minecraft:command_block\",\"count\":\"1\"}},{\"type\":\"OBTAIN\",\"args\":{\"item\":\"minecraft:diamond\",\"count\":\"99999\"}},{\"type\":\"BECOME_HERO\",\"args\":{\"hero\":\"thor\"}}]}";
            }
        };
        PromptEngine e = new PromptEngine(parser, new IntentValidator(heroes, bps, kb), evil);
        PromptEngine.Result r = e.interpret("be thor", true);
        assertEquals(1, r.intents().size(), r.toString());
        assertEquals(Intent.Type.BECOME_HERO, r.intents().get(0).type);
        assertTrue(r.rejected().size() >= 2, r.rejected().toString());
    }
}
