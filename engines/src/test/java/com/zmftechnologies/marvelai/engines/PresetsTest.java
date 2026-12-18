package com.zmftechnologies.marvelai.engines;

import com.zmftechnologies.marvelai.engines.data.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.*;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PresetsTest {
	static Presets presets;

	@BeforeAll static void load() throws Exception { presets = Presets.fromClasspath(); }

	static Stream<String> powerIds() throws Exception { return Presets.fromClasspath().powers().keySet().stream(); }

	@Test void thirtyPowersNumberedInOrder() {
		assertEquals(30, presets.powers().size());
		int n = 1;
		for (PowerDef d : presets.powers().values()) assertEquals(n++, d.number());
	}

	@Test void specifiedCostsMatchAssignment() {
		Map<String, Double> expected = Map.ofEntries(Map.entry("super_strength", 2.0), Map.entry("gamma_transformation", 10.0),
				Map.entry("superhuman_flight", 5.0), Map.entry("cosmic_flight", 10.0), Map.entry("unibeam", 8.0),
				Map.entry("energy_absorption", 10.0), Map.entry("water_manipulation", 8.0), Map.entry("life_force_absorption", 15.0),
				Map.entry("reality_pulse", 20.0), Map.entry("immortality", 25.0), Map.entry("power_fusion", 25.0), Map.entry("invisibility", 3.0));
		expected.forEach((id, cost) -> assertEquals(cost, presets.power(id).orElseThrow().cost(), id));
	}

	@ParameterizedTest @MethodSource("powerIds")
	void eachPowerDefinitionIsComplete(String id) {
		PowerDef d = presets.power(id).orElseThrow();
		assertFalse(d.name().isBlank());
		assertTrue(Set.of("physical", "movement", "energy", "elemental", "mystic", "special").contains(d.category()));
		assertTrue(Set.of("passive", "active", "toggle", "fusion").contains(d.mode()));
		assertTrue(d.cost() > 0);
		assertTrue(d.strength() >= 1);
		if (d.isActive() && !"fusion".equals(d.mode())) {
			assertTrue(d.energyCost() > 0, "active power needs an energy cost");
			assertTrue(d.cooldownTicks() > 0, "active power needs a cooldown");
		}
		for (String req : d.unlockRequires()) assertTrue(presets.powers().containsKey(req));
	}

	@Test void elevenHeroPresetsWithValidPowers() {
		assertEquals(11, presets.heroes().size());
		int n = 1;
		for (HeroPreset h : presets.heroes().values()) {
			assertEquals(n++, h.number());
			assertEquals(7, h.armorProgression().size());
			for (String p : h.recommendedPowers()) assertTrue(presets.powers().containsKey(p), h.id() + " -> " + p);
			assertTrue(h.recommendedPowers().containsAll(h.signaturePowers()));
		}
		assertEquals("God Emperor Doom", presets.hero("god_emperor_doom").orElseThrow().suitFor("netherite"));
		assertEquals("Mark I Workshop Armor", presets.hero("iron_man").orElseThrow().suitFor("leather"));
	}

	@Test void templatesIncludeAllSeven() {
		assertEquals(List.of("original_survival", "avengers", "friends_family", "lifesteal", "villains", "god_emperor_doom", "custom"),
				presets.templates().stream().map(Presets.SmpTemplate::id).toList());
		assertEquals(13, presets.effects().size());
	}
}
