package com.zmftechnologies.marvelai.engines;

import com.zmftechnologies.marvelai.engines.brain.*;
import com.zmftechnologies.marvelai.engines.universe.Relationship;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class BrainTest {
	static Snapshot base(int food, int edible, boolean hostile, int logs, int planks, int tier, int cobble) {
		return new Snapshot(food, 1f, edible, hostile, hostile ? 4 : 99, false, logs, planks, 0, tier, tier > 0,
				cobble, 0, 0, 0, 0, false, false, false, false, 0, 0, 0, 0, false, 2, 0);
	}

	@Test void freshSpawnGathersWood() {
		assertEquals(Objective.GATHER_WOOD, new UtilityBrain(Personality.balanced(), new StrategyMemory()).choose(base(20, 0, false, 0, 0, 0, 0)));
	}

	@Test void craftsWhenItHasWood() {
		assertEquals(Objective.CRAFT_GEAR, new UtilityBrain(Personality.balanced(), new StrategyMemory()).choose(base(20, 5, false, 4, 0, 0, 0)));
	}

	@Test void hungerAndDangerOverrideProgression() {
		UtilityBrain b = new UtilityBrain(Personality.balanced(), new StrategyMemory());
		assertEquals(Objective.SURVIVE_EAT, b.choose(base(4, 3, false, 0, 0, 0, 0)));
		assertEquals(Objective.DEFEND, b.choose(base(20, 3, true, 0, 0, 0, 0)));
	}

	@Test void personalityChangesDecisions() {
		Snapshot s = new Snapshot(20, 1f, 5, false, 99, false, 20, 20, 4, 2, true, 64, 0, 0, 0, 0, true, true, false, false,
				1, 5000, 0, 0, false, 0, 100);
		Personality social = new Personality(1, .5, .5, 0, 0, .5, 0, .5, .5, 0, 1, .5);
		Personality builder = new Personality(0, .5, .5, 1, .5, .5, 1, .5, .5, 1, 0, .5);
		assertEquals(Objective.SOCIALIZE, new UtilityBrain(social, new StrategyMemory()).choose(s));
		assertEquals(Objective.BUILD_HEADQUARTERS, new UtilityBrain(builder, new StrategyMemory()).choose(s));
	}

	@Test void repeatedFailureShiftsStrategy() {
		StrategyMemory m = new StrategyMemory();
		var methods = List.of(new StrategyMemory.Method("mine_deep", 10, 5, true),
				new StrategyMemory.Method("explore_caves", 10, 6, true),
				new StrategyMemory.Method("trade", 10, 3, false));
		assertEquals("mine_deep", m.best(methods).orElseThrow().key());
		for (int i = 0; i < 5; i++) m.failure("mine_deep", 600);
		m.success("explore_caves", 300);
		assertEquals("explore_caves", m.best(methods).orElseThrow().key());
		assertTrue(m.confidence("mine_deep") < m.confidence("explore_caves"));
	}

	@Test void watchdogDetectsStallsAndBlacklists() {
		TaskWatchdog w = new TaskWatchdog(100, 1000);
		w.start(0);
		assertFalse(w.stalled(50, 10));
		assertFalse(w.stalled(120, 8));     // progress
		assertTrue(w.stalled(300, 8));      // no progress for > 100 ticks
		w.fail(42, 300); assertFalse(w.blacklisted(42, 301));
		w.fail(42, 302); assertTrue(w.blacklisted(42, 303));
		assertFalse(w.blacklisted(42, 10_000));
	}

	@Test void relationshipsEvolveButFamilyStaysFamily() {
		Relationship r = new Relationship();
		r.interact(35, "mined together"); assertEquals(Relationship.Type.FRIEND, r.type);
		r.interact(40, "fought a creeper"); assertEquals(Relationship.Type.BEST_FRIEND, r.type);
		r.interact(-200, "stole diamonds"); assertEquals(Relationship.Type.ENEMY, r.type);
		Relationship fam = new Relationship(Relationship.Type.FAMILY, 50);
		fam.interact(-150, "argued"); assertEquals(Relationship.Type.FAMILY, fam.type);
	}
}
