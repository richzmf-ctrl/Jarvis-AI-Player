package com.zmftechnologies.marvelai.engines;

import com.zmftechnologies.marvelai.engines.architecture.*;
import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.engines.language.*;
import org.junit.jupiter.api.*;

import static com.zmftechnologies.marvelai.engines.language.Intent.Type.*;
import static org.junit.jupiter.api.Assertions.*;

class LanguageAndArchitectureTest {
	static IntentParser parser;
	@BeforeAll static void init() throws Exception { parser = new IntentParser(Presets.fromClasspath().heroes().keySet(), BlueprintLibrary.ids()); }

	void is(String text, Intent.Type t, String arg) {
		Intent i = parser.parse(text);
		assertEquals(t, i.type(), text);
		if (arg != null) assertEquals(arg, i.argument(), text);
	}

	@Test void documentedCommands() {
		is("Become God Emperor Doom.", GOD_EMPEROR, null);
		is("Unlock every available superpower.", UNLOCK_ALL_POWERS, null);
		is("Build Castle Doom.", BUILD, "castle_doom");
		is("Gather Power Cores for me.", GATHER_CORES, null);
		is("Become Iron Man.", BECOME_HERO, "iron_man");
		is("Build Stark Tower.", BUILD, "stark_tower");
		is("Protect my family.", PROTECT, "family");
		is("Help my friends establish a village.", HELP_VILLAGE, null);
		is("Find the strongest available equipment.", FIND_EQUIPMENT, null);
		is("Research every available power.", RESEARCH_POWERS, null);
		is("Build an Avengers headquarters.", BUILD, "avengers_hq");
		is("Continue playing while I watch.", AUTONOMOUS, null);
		is("Give me control again.", MANUAL_CONTROL, null);
		is("go mine some diamonds", GATHER_RESOURCE, "diamond");
		is("hello there", CHAT, null);
	}

	@Test void modelLabelsAreValidatedNotExecuted() {
		assertEquals(BUILD, IntentParser.validateLabel(" build\n").orElseThrow());
		assertTrue(IntentParser.validateLabel("Runtime.exec('rm -rf')").isEmpty());
		assertTrue(IntentParser.validateLabel(null).isEmpty());
	}

	@Test void everyBlueprintGenerates() {
		assertEquals(8, BlueprintLibrary.ids().size());
		for (String id : BlueprintLibrary.ids()) {
			Blueprint b = BlueprintLibrary.get(id).orElseThrow();
			assertTrue(b.blockCount() > 20, id);
			assertTrue(b.placements().stream().anyMatch(p -> p.role() == Blueprint.Role.DOOR_GAP), id + " needs an entrance");
			int prevY = Integer.MIN_VALUE;
			for (var p : b.placements()) { assertTrue(p.dy() >= prevY, "built bottom-up"); prevY = p.dy(); }
		}
		assertTrue(BlueprintLibrary.get("castle_doom").orElseThrow().blockCount() > BlueprintLibrary.get("shelter").orElseThrow().blockCount());
	}
}
