package com.zmftechnologies.marvelai.engines;

import com.zmftechnologies.marvelai.engines.data.*;
import com.zmftechnologies.marvelai.engines.economy.CoreLedger;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.PlayerRecord;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class PowerRulesTest {
	static Presets presets;
	@BeforeAll static void load() throws Exception { presets = Presets.fromClasspath(); }
	static Stream<String> powerIds() throws Exception { return Presets.fromClasspath().powers().keySet().stream(); }

	static PlayerRecord withCores(double c) {
		PlayerRecord r = new PlayerRecord();
		CoreLedger l = r.ledger(); l.credit(c); r.store(l);
		return r;
	}

	@ParameterizedTest @MethodSource("powerIds")
	void eachPowerUnlocksIndividually(String id) {
		PowerDef d = presets.power(id).orElseThrow();
		PlayerRecord r = withCores(1000);
		for (String req : d.unlockRequires()) r.unlockedPowers.add(req);
		double before = r.cores();
		assertEquals(PowerRules.UnlockResult.UNLOCKED, PowerRules.unlock(r, d, 1));
		assertEquals(before - d.cost(), r.cores(), 1e-6);
		assertTrue(r.powerEnabled(id));
		assertEquals(PowerRules.UnlockResult.ALREADY_UNLOCKED, PowerRules.unlock(r, d, 1));
	}

	@Test void insufficientCoresChangesNothing() {
		PlayerRecord r = withCores(4.999);
		assertEquals(PowerRules.UnlockResult.NOT_ENOUGH_CORES, PowerRules.unlock(r, presets.power("superhuman_flight").orElseThrow(), 1));
		assertEquals(4.999, r.cores(), 1e-9);
		assertFalse(r.hasPower("superhuman_flight"));
	}

	@Test void prerequisitesEnforced() {
		PlayerRecord r = withCores(100);
		assertEquals(PowerRules.UnlockResult.MISSING_PREREQUISITE, PowerRules.unlock(r, presets.power("cosmic_flight").orElseThrow(), 1));
	}

	@Test void godEmperorUnlocksEverything() {
		PlayerRecord r = new PlayerRecord();
		assertEquals(30, PowerRules.unlockAll(r, presets.powers().values()));
		assertEquals(0, r.cores());
		assertTrue(r.wheel.size() <= 8);
	}

	@Test void fusionValidation() {
		PlayerRecord r = new PlayerRecord();
		var chaos = presets.power("chaos_magic").orElseThrow();
		var lightning = presets.power("lightning_manipulation").orElseThrow();
		var flight = presets.power("superhuman_flight").orElseThrow();
		assertFalse(PowerRules.validateFusion(r, chaos, lightning, false).ok());
		PowerRules.unlockAll(r, presets.powers().values());
		assertTrue(PowerRules.validateFusion(r, chaos, lightning, false).ok());
		assertFalse(PowerRules.validateFusion(r, chaos, chaos, false).ok());
		assertFalse(PowerRules.validateFusion(r, chaos, flight, false).ok());
		var unibeam = presets.power("unibeam").orElseThrow();
		assertFalse(PowerRules.validateFusion(r, unibeam, lightning, false).ok());
		assertTrue(PowerRules.validateFusion(r, unibeam, lightning, true).ok());
		r.disabledPowers.add("chaos_magic");
		assertFalse(PowerRules.validateFusion(r, chaos, lightning, false).ok());
	}
}
