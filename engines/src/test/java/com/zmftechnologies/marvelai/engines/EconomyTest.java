package com.zmftechnologies.marvelai.engines;

import com.zmftechnologies.marvelai.engines.data.Presets;
import com.zmftechnologies.marvelai.engines.economy.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class EconomyTest {
	@Test void defaultSacrificeTable() throws Exception {
		Economy e = new Economy(Presets.fromClasspath());
		Economy.Mode s = Economy.Mode.SURVIVAL;
		assertEquals(0.25, e.sacrificeValue("minecraft:dirt", 64, s), 1e-9);
		assertEquals(0.5, e.sacrificeValue("minecraft:oak_log", 32, s), 1e-9);
		assertEquals(2, e.sacrificeValue("minecraft:iron_ingot", 16, s), 1e-9);
		assertEquals(4, e.sacrificeValue("minecraft:gold_ingot", 16, s), 1e-9);
		assertEquals(5, e.sacrificeValue("minecraft:diamond", 1, s), 1e-9);
		assertEquals(2, e.sacrificeValue("minecraft:emerald", 1, s), 1e-9);
		assertEquals(25, e.sacrificeValue("minecraft:netherite_ingot", 1, s), 1e-9);
		assertEquals(100, e.sacrificeValue("minecraft:nether_star", 1, s), 1e-9);
		assertEquals(250, e.sacrificeValue("minecraft:dragon_egg", 1, s), 1e-9);
		assertEquals(0, e.sacrificeValue("minecraft:stick", 10, s));
		assertEquals(25 * 5, e.sacrificeValue("minecraft:diamond", 1, Economy.Mode.COSMIC), 1e-9);
	}

	@Test void xpConversionUsesPointsReserveAndPercent() throws Exception {
		Economy e = new Economy(Presets.fromClasspath());
		var c = e.planXp(100, 0, 100, Economy.Mode.SURVIVAL);
		assertEquals(100, c.pointsUsed()); assertEquals(5, c.cores(), 1e-9);
		c = e.planXp(399, 150, 100, Economy.Mode.SURVIVAL);
		assertEquals(200, c.pointsUsed()); assertEquals(10, c.cores(), 1e-9);
		c = e.planXp(1000, 0, 50, Economy.Mode.ENHANCED);
		assertEquals(500, c.pointsUsed()); assertEquals(125, c.cores(), 1e-9);
		assertEquals(0, e.planXp(99, 0, 100, Economy.Mode.SURVIVAL).pointsUsed());
	}

	@Test void vanillaXpMath() {
		assertEquals(0, XpMath.pointsAtLevel(0));
		assertEquals(160, XpMath.pointsAtLevel(10));
		assertEquals(315, XpMath.pointsAtLevel(15));
		assertEquals(1395, XpMath.pointsAtLevel(30));
		assertEquals(160 + 14, XpMath.totalPoints(10, 0.5f)); // 0.5 * 27 rounds to 14
	}

	@Test void fractionalCoresAccumulateExactly() {
		CoreLedger l = new CoreLedger();
		for (int i = 0; i < 64; i++) l.credit(0.25 / 64);   // one dirt at a time
		assertEquals(0.25, l.cores(), 1e-12);
		l.credit(1.75);
		assertTrue(l.trySpend(2));
		assertFalse(l.trySpend(0.5));
		assertTrue(l.cores() >= 0);
		assertThrows(IllegalArgumentException.class, () -> l.credit(-1));
	}
}
