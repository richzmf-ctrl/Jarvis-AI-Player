package com.zmftechnologies.marvelai.engines;

import com.zmftechnologies.marvelai.engines.universe.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.*;

import static org.junit.jupiter.api.Assertions.*;

class UniverseStoreTest {
	@TempDir Path dir;

	static UniverseState sample() {
		UniverseState u = new UniverseState();
		u.name = "Avengers SMP";
		PlayerRecord p = u.player("user-uuid", "Zachary");
		p.coreUnits = com.zmftechnologies.marvelai.engines.economy.CoreLedger.toUnits(12.5); p.unlockedPowers.add("chaos_magic"); p.heroId = "god_emperor_doom";
		AiCharacterState c = new AiCharacterState();
		c.profile.name = "Alex"; c.profile.username = "Alex_AI";
		c.relationshipWith("other").interact(40, "built a farm together");
		c.remember("Found iron at 10 12 -40");
		c.strategies.success("MINE_ORE", 400);
		u.characters.put(c.profile.id, c);
		u.record(100, "power", "Zachary", "Unlocked Chaos Magic");
		return u;
	}

	@Test void roundTripPreservesEverything() throws Exception {
		UniverseStore store = new UniverseStore(dir, 3);
		UniverseState u = sample();
		store.save(u);
		var r = store.load().orElseThrow();
		assertFalse(r.recoveredFromBackup());
		UniverseState back = r.state();
		assertEquals(u.universeId, back.universeId);
		assertEquals(12.5, back.players.get("user-uuid").cores(), 1e-9);
		assertTrue(back.players.get("user-uuid").hasPower("chaos_magic"));
		AiCharacterState c = back.characters.values().iterator().next();
		assertEquals(Relationship.Type.FRIEND, c.relationshipWith("other").type);
		assertEquals("built a farm together", c.relationshipWith("other").lastInteraction);
		assertEquals(1, c.memories.size());
		assertTrue(c.strategies.successRate("MINE_ORE") > 0.5);
		assertEquals(1, back.history.size());
	}

	@Test void corruptedSaveRecoversFromBackupAndQuarantines() throws Exception {
		UniverseStore store = new UniverseStore(dir, 3);
		UniverseState u = sample();
		store.save(u);
		u.name = "Second save";
		store.save(u);
		String damaged = Files.readString(store.file()).replace("Second save", "Tampered!!!");
		Files.writeString(store.file(), damaged);
		var r = store.load().orElseThrow();
		assertTrue(r.recoveredFromBackup());
		assertEquals("Avengers SMP", r.state().name);
		try (var s = Files.list(dir)) { assertTrue(s.anyMatch(p -> p.getFileName().toString().startsWith("universe.json.corrupt-"))); }
	}

	@Test void migratesV010Saves() throws Exception {
		Files.writeString(dir.resolve(UniverseStore.FILE),
				"{\"universeId\":\"abc\",\"name\":\"Old\",\"players\":{\"u\":{\"name\":\"Zach\",\"cores\":7.25,\"powers\":[\"super_strength\"]}}}");
		var r = new UniverseStore(dir, 2).load().orElseThrow();
		assertTrue(r.migrated());
		assertEquals(7.25, r.state().players.get("u").cores(), 1e-9);
		assertTrue(r.state().players.get("u").hasPower("super_strength"));
	}

	@Test void refusesSavesFromNewerVersions() throws Exception {
		Files.writeString(dir.resolve(UniverseStore.FILE), "{\"format\":\"zmf-universe\",\"schema\":99,\"sha256\":\"x\",\"payload\":{}}");
		assertThrows(Exception.class, () -> new UniverseStore(dir, 2).load());
		assertTrue(Files.exists(dir.resolve(UniverseStore.FILE)), "never deletes the original");
	}

	@Test void historyIsBounded() {
		UniverseState u = new UniverseState();
		for (int i = 0; i < UniverseState.MAX_HISTORY + 50; i++) u.record(i, "t", "a", "e" + i);
		assertEquals(UniverseState.MAX_HISTORY, u.history.size());
		assertEquals("e50", u.history.get(0).text());
	}
}
