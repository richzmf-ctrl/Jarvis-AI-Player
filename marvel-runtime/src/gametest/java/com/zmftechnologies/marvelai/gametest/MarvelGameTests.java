package com.zmftechnologies.marvelai.gametest;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.ai.AiPlayerEntity;
import com.zmftechnologies.marvelai.economy.CoreEconomyService;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.AiCharacterState;
import com.zmftechnologies.marvelai.engines.universe.PlayerRecord;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** In-game integration tests. They run on a real Minecraft server via {@code ./gradlew :marvel-runtime:runGametest}. */
public class MarvelGameTests {

	private static void check(GameTestHelper h, boolean ok, String msg) {
		if (!ok) throw h.assertionException(Component.literal(msg));
	}

	private static PlayerRecord freshRecord(ServerPlayer p) {
		PlayerRecord rec = MarvelRuntime.record(p);
		rec.coreUnits = 0;
		rec.lifetimeCoreUnits = 0;
		rec.unlockedPowers.clear();
		return rec;
	}

	@GameTest
	public void sacrificeRemovesRealItemsAndCreditsExactCores(GameTestHelper h) {
		MarvelRuntime.universe().state().mode = "survival";
		ServerPlayer p = h.makeMockServerPlayerInLevel();
		PlayerRecord rec = freshRecord(p);
		p.getInventory().clearContent();
		p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_INGOT, 16));
		p.getInventory().add(new ItemStack(Items.DIRT, 64));
		var result = MarvelRuntime.economy().sacrifice(p, rec, null, -1);
		check(h, Math.abs(result.cores() - 2.0) < 1e-9, "16 iron should give 2 cores, got " + result.cores());
		check(h, Math.abs(rec.cores() - 2.0) < 1e-9, "ledger should hold 2 cores, has " + rec.cores());
		check(h, p.getInventory().countItem(Items.IRON_INGOT) == 0, "iron must be removed from the inventory");
		check(h, p.getInventory().countItem(Items.DIRT) == 64, "dirt must be untouched when sacrificing the held item");
		var all = MarvelRuntime.economy().sacrifice(p, rec, "all", -1);
		check(h, Math.abs(all.cores() - 0.25) < 1e-9, "64 dirt should give 0.25 cores, got " + all.cores());
		check(h, p.getInventory().countItem(Items.DIRT) == 0, "dirt must be removed");
		check(h, Math.abs(rec.cores() - 2.25) < 1e-9, "ledger should hold 2.25 cores, has " + rec.cores());
		h.succeed();
	}

	@GameTest
	public void sacrificeIgnoresNonSacrificableItems(GameTestHelper h) {
		ServerPlayer p = h.makeMockServerPlayerInLevel();
		PlayerRecord rec = freshRecord(p);
		p.getInventory().clearContent();
		p.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.STICK, 10));
		var r = MarvelRuntime.economy().sacrifice(p, rec, null, -1);
		check(h, r.cores() == 0 && p.getInventory().countItem(Items.STICK) == 10, "sticks are not sacrificable and must stay");
		check(h, rec.coreUnits == 0, "no cores may be credited");
		h.succeed();
	}

	@GameTest
	public void xpReactorDeductsActualXpPoints(GameTestHelper h) {
		MarvelRuntime.universe().state().mode = "survival";
		ServerPlayer p = h.makeMockServerPlayerInLevel();
		PlayerRecord rec = freshRecord(p);
		p.setExperienceLevels(0);
		p.setExperiencePoints(0);
		p.giveExperiencePoints(250);
		check(h, CoreEconomyService.heldXp(p) == 250, "setup: expected 250 XP, had " + CoreEconomyService.heldXp(p));
		double cores = MarvelRuntime.economy().convertXp(p, rec, 0, 100, true);
		check(h, Math.abs(cores - 10.0) < 1e-9, "200 XP should give 10 cores, got " + cores);
		check(h, CoreEconomyService.heldXp(p) == 50, "remaining XP must be 50, is " + CoreEconomyService.heldXp(p));
		double none = MarvelRuntime.economy().convertXp(p, rec, 0, 100, true);
		check(h, none == 0 && CoreEconomyService.heldXp(p) == 50, "50 XP is below one conversion unit and must stay");
		h.succeed();
	}

	@GameTest
	public void xpReactorHonoursReserve(GameTestHelper h) {
		ServerPlayer p = h.makeMockServerPlayerInLevel();
		PlayerRecord rec = freshRecord(p);
		p.setExperienceLevels(0);
		p.setExperiencePoints(0);
		p.giveExperiencePoints(500);
		MarvelRuntime.economy().convertXp(p, rec, 300, 100, true);
		check(h, CoreEconomyService.heldXp(p) == 300, "reserve of 300 XP must be kept, has " + CoreEconomyService.heldXp(p));
		check(h, Math.abs(rec.cores() - 10.0) < 1e-9, "200 convertible XP -> 10 cores, got " + rec.cores());
		h.succeed();
	}

	@GameTest
	public void unlockingAPowerSpendsCores(GameTestHelper h) {
		ServerPlayer p = h.makeMockServerPlayerInLevel();
		PlayerRecord rec = freshRecord(p);
		var def = MarvelRuntime.presets().powers().get("super_strength");
		check(h, def != null, "preset enhanced_strength missing");
		var denied = PowerRules.unlock(rec, def, 1.0);
		check(h, !rec.hasPower(def.id()), "unlock without cores must fail: " + denied);
		var l = rec.ledger(); l.credit(def.cost() + 1); rec.store(l);
		PowerRules.unlock(rec, def, 1.0);
		check(h, rec.hasPower(def.id()), "power should be unlocked");
		check(h, Math.abs(rec.cores() - 1.0) < 1e-9, "exactly the cost must be spent, left " + rec.cores());
		h.succeed();
	}

	@GameTest(maxTicks = 1200, skyAccess = true)
	public void aiPlayerGathersWoodIntoItsOwnInventory(GameTestHelper h) {
		for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.GRASS_BLOCK);
		for (int y = 1; y <= 4; y++) h.setBlock(new BlockPos(6, y, 6), Blocks.OAK_LOG);
		ServerPlayer observer = h.makeMockServerPlayerInLevel(); // an observer keeps the AI inside the simulation radius
		var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(0.5, 1, 0.5));
		observer.snapTo(at.x, at.y, at.z, 0, 0);
		AiCharacterState s = MarvelRuntime.smp().generate(h.getLevel().getServer(), "hawkeye");
		s.alive = true;                                         // we spawn it ourselves below
		AiPlayerEntity ai = h.spawn(MarvelRuntime.AI_PLAYER, new BlockPos(2, 1, 2));
		ai.bind(s);
		MarvelRuntime.smp().track(ai);
		h.succeedWhen(() -> {
			if (h.getTick() % 100 == 0) MarvelRuntime.LOG.info("[gametest] t={} objective={} pos={} nav={} inv={}", h.getTick(), ai.mind().objective(), ai.blockPosition(), ai.getNavigation().isDone(), ai.inventory);
			int logs = 0;
			for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
				ItemStack st = ai.inventory.getItem(i);
				if (st.is(Items.OAK_LOG) || st.is(Items.OAK_PLANKS) || st.is(Items.CRAFTING_TABLE) || st.is(Items.STICK)) logs++;
			}
			if (logs == 0) throw h.assertionException(Component.literal("AI has not collected wood yet"));
		});
	}

	@GameTest(maxTicks = 2400, skyAccess = true)
	public void aiPlayerCraftsItsOwnPickaxeFromLogs(GameTestHelper h) {
		for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.GRASS_BLOCK);
		ServerPlayer observer = h.makeMockServerPlayerInLevel();
		var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(0.5, 1, 0.5));
		observer.snapTo(at.x, at.y, at.z, 0, 0);
		AiCharacterState s = MarvelRuntime.smp().generate(h.getLevel().getServer(), "iron_man");
		s.alive = true;
		AiPlayerEntity ai = h.spawn(MarvelRuntime.AI_PLAYER, new BlockPos(4, 1, 4));
		ai.bind(s);
		MarvelRuntime.smp().track(ai);
		ai.inventory.addItem(new ItemStack(Items.OAK_LOG, 8));
		h.succeedWhen(() -> {
			if (h.getTick() % 200 == 0) MarvelRuntime.LOG.info("[gametest] craft t={} objective={} inv={}", h.getTick(), ai.mind().objective(), ai.inventory);
			boolean pick = false;
			for (int i = 0; i < ai.inventory.getContainerSize(); i++) pick |= ai.inventory.getItem(i).is(net.minecraft.tags.ItemTags.PICKAXES);
			pick |= ai.getMainHandItem().is(net.minecraft.tags.ItemTags.PICKAXES);
			if (!pick) throw h.assertionException(Component.literal("AI has not crafted a pickaxe yet"));
			int logs = 0;
			for (int i = 0; i < ai.inventory.getContainerSize(); i++) if (ai.inventory.getItem(i).is(Items.OAK_LOG)) logs += ai.inventory.getItem(i).getCount();
			if (logs >= 8) throw h.assertionException(Component.literal("ingredients were not consumed"));
			boolean table = false;
			for (BlockPos p : BlockPos.betweenClosed(h.absolutePos(new BlockPos(-1, 0, -1)), h.absolutePos(new BlockPos(9, 3, 9))))
				table |= h.getLevel().getBlockState(p).is(Blocks.CRAFTING_TABLE);
			if (!table) throw h.assertionException(Component.literal("pickaxe needs a placed crafting table"));
		});
	}

	private static AiPlayerEntity spawnAi(GameTestHelper h, String hero, BlockPos at) {
		AiCharacterState s = MarvelRuntime.smp().generate(h.getLevel().getServer(), hero);
		s.alive = true;
		AiPlayerEntity ai = h.spawn(MarvelRuntime.AI_PLAYER, at);
		ai.bind(s);
		MarvelRuntime.smp().track(ai);
		return ai;
	}

	private static void floorAndObserver(GameTestHelper h) {
		for (int x = 0; x < 9; x++) for (int z = 0; z < 9; z++) h.setBlock(new BlockPos(x, 0, z), Blocks.GRASS_BLOCK);
		ServerPlayer observer = h.makeMockServerPlayerInLevel();
		var at = h.absoluteVec(new net.minecraft.world.phys.Vec3(0.5, 1, 0.5));
		observer.snapTo(at.x, at.y, at.z, 0, 0);
	}

	@GameTest(maxTicks = 400, skyAccess = true)
	public void fiveAiPlayersCoexistWithIndependentInventories(GameTestHelper h) {
		floorAndObserver(h);
		String[] heroes = {"iron_man", "thor", "hulk", "black_widow", "captain_america"};
		AiPlayerEntity[] ais = new AiPlayerEntity[5];
		for (int i = 0; i < 5; i++) ais[i] = spawnAi(h, heroes[i], new BlockPos(1 + i, 1, 4));
		ais[0].inventory.addItem(new ItemStack(Items.DIAMOND, 3));
		h.runAfterDelay(200, () -> {
			for (int i = 0; i < 5; i++) {
				check(h, ais[i].isAlive(), "AI " + i + " should still be alive");
				int d = 0;
				for (int k = 0; k < ais[i].inventory.getContainerSize(); k++) if (ais[i].inventory.getItem(k).is(Items.DIAMOND)) d += ais[i].inventory.getItem(k).getCount();
				check(h, d == (i == 0 ? 3 : 0), "inventories must be independent (AI " + i + " has " + d + " diamonds)");
			}
			java.util.Set<String> ids = new java.util.HashSet<>();
			for (AiPlayerEntity a : ais) ids.add(a.characterId());
			check(h, ids.size() == 5, "five distinct characters expected");
			h.succeed();
		});
	}

	@GameTest(maxTicks = 600, skyAccess = true)
	public void hungryAiPlayerEatsItsOwnFood(GameTestHelper h) {
		floorAndObserver(h);
		AiPlayerEntity ai = spawnAi(h, "hawkeye", new BlockPos(4, 1, 4));
		ai.food = 4;
		ai.inventory.addItem(new ItemStack(Items.COOKED_BEEF, 2));
		h.succeedWhen(() -> {
			int beef = 0;
			for (int k = 0; k < ai.inventory.getContainerSize(); k++) if (ai.inventory.getItem(k).is(Items.COOKED_BEEF)) beef += ai.inventory.getItem(k).getCount();
			if (ai.food <= 4 || beef >= 2) throw h.assertionException(Component.literal("AI has not eaten yet (food " + ai.food + ")"));
		});
	}

	@GameTest(maxTicks = 1200, skyAccess = true)
	public void aiPlayerFightsHostileMob(GameTestHelper h) {
		floorAndObserver(h);
		for (int x = -1; x <= 9; x++) for (int y = 1; y <= 3; y++) { h.setBlock(new BlockPos(x, y, -1), Blocks.GLASS); h.setBlock(new BlockPos(x, y, 9), Blocks.GLASS); h.setBlock(new BlockPos(-1, y, x), Blocks.GLASS); h.setBlock(new BlockPos(9, y, x), Blocks.GLASS); }
		AiPlayerEntity ai = spawnAi(h, "captain_america", new BlockPos(2, 1, 2));
		ai.inventory.addItem(new ItemStack(Items.IRON_SWORD));
		var zombie = h.spawn(net.minecraft.world.entity.EntityTypes.HUSK, new BlockPos(6, 1, 6));   // husks do not burn in daylight
		h.succeedWhen(() -> {
			if (zombie.isAlive()) throw h.assertionException(Component.literal("husk still alive (" + zombie.getHealth() + " hp), AI objective " + ai.mind().objective()));
			if (zombie.getLastHurtByMob() != ai) throw h.assertionException(Component.literal("husk was not killed by the AI"));
		});
	}
}
