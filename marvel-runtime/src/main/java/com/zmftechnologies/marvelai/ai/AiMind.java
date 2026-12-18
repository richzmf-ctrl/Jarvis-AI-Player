package com.zmftechnologies.marvelai.ai;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.architecture.Blueprint;
import com.zmftechnologies.marvelai.engines.architecture.BlueprintLibrary;
import com.zmftechnologies.marvelai.engines.brain.*;
import com.zmftechnologies.marvelai.engines.data.PowerDef;
import com.zmftechnologies.marvelai.engines.dialogue.DialogueEngine;
import com.zmftechnologies.marvelai.engines.economy.CoreLedger;
import com.zmftechnologies.marvelai.engines.power.PowerRules;
import com.zmftechnologies.marvelai.engines.universe.AiCharacterState;
import com.zmftechnologies.marvelai.engines.universe.Relationship;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.*;
import java.util.function.Predicate;

/**
 * ZMF LivingHumanDNA V1 executor. Chooses objectives with {@link UtilityBrain} (behaviour selection),
 * expands them into concrete world actions (task planning), executes them with real block, item and
 * combat interactions, and learns from outcomes via {@link StrategyMemory}. Every result is real:
 * blocks are mined with dig progress and correct-tool rules, crafted items consume ingredients, built
 * structures consume blocks, food is eaten from the inventory.
 */
public final class AiMind {
	private final AiPlayerEntity ai;
	private final TaskWatchdog watchdog = new TaskWatchdog(160, 2400);
	private final DialogueEngine dialogue;
	private Objective objective = Objective.IDLE;
	private long objectiveStart, nextThink, nextChat, lastSocial, attackReadyAt;
	private BlockPos targetBlock;
	private int digTicks, digNeeded;
	private LivingEntity targetEntity;
	private Vec3 exploreTarget;
	private Direction stairDir;
	private BlockPos furnacePos;
	private long furnaceReadyAt = Long.MAX_VALUE;
	// Building project
	private Blueprint project;
	private BlockPos projectOrigin;
	private int projectIndex;
	// Orders from the user (validated intents)
	public String order = "";
	public String orderArg = "";
	public UUID orderFrom;

	AiMind(AiPlayerEntity ai) {
		this.ai = ai;
		this.dialogue = new DialogueEngine(ai.getUUID().getLeastSignificantBits());
	}

	public Objective objective() { return objective; }

	// =================================================================== main loop

	void tick(ServerLevel level, AiCharacterState s) {
		long now = level.getGameTime();
		var rules = MarvelRuntime.universe().state().rules;
		if (!MarvelRuntime.smp().withinSimulation(ai)) return;     // PerformanceDNA: distant AI idles
		if (now >= nextThink) {
			nextThink = now + Math.max(5, rules.aiThinkIntervalTicks) * 4L;
			think(level, s, now);
			if (now % 100 == 0) AiInventory.equipArmor(ai);
			convertXp(s);
		}
		boolean keepGoing = act(level, s, now);
		if (!keepGoing) finish(s, now, true);
		else if (watchdog.elapsed(now) > 6000) finish(s, now, false);   // 5-minute hard timeout per objective
	}

	private void think(ServerLevel level, AiCharacterState s, long now) {
		Snapshot snap = snapshot(level, s, now);
		UtilityBrain brain = new UtilityBrain(Personality.of(s.profile), s.strategies);
		Map<Objective, Double> scores = brain.score(snap);
		Objective best = brain.choose(snap);
		double cur = scores.getOrDefault(objective, 0.0);
		boolean instinct = best == Objective.DEFEND || best == Objective.RETREAT_HEAL || best == Objective.PROTECT_ALLY || best == Objective.SURVIVE_EAT;
		if (objective == Objective.IDLE || (best != objective && (instinct || scores.get(best) > cur * 1.35 + 5))) switchTo(best, s, now);
		s.currentObjective = objective.name();
	}

	private void switchTo(Objective o, AiCharacterState s, long now) {
		if (o == objective) return;
		objective = o;
		objectiveStart = now;
		watchdog.start(now);
		targetBlock = null; targetEntity = null; exploreTarget = null; digTicks = 0;
		ai.getNavigation().stop();
		if (o != Objective.IDLE && o != Objective.SURVIVE_EAT && ai.getRandom().nextFloat() < 0.35f) say(dialogue.announce(o, s), now);
	}

	private void finish(AiCharacterState s, long now, boolean success) {
		long took = now - objectiveStart;
		if (objective != Objective.IDLE) {
			if (success) s.strategies.success(objective.name(), took); else s.strategies.failure(objective.name(), took);
		}
		if (targetBlock != null && !success) watchdog.fail(targetBlock.asLong(), now);
		objective = Objective.IDLE;
		targetBlock = null; targetEntity = null; digTicks = 0;
		nextThink = now;     // re-plan immediately
		MarvelRuntime.universe().markDirty();
	}

	private Snapshot snapshot(ServerLevel level, AiCharacterState s, long now) {
		SimpleContainer inv = ai.inventory;
		LivingEntity hostile = nearestHostile(level, 16);
		boolean allyDanger = allyInDanger(level) != null;
		int edible = AiInventory.count(inv, st -> st.has(net.minecraft.core.component.DataComponents.FOOD));
		int logs = AiInventory.count(inv, st -> st.is(ItemTags.LOGS));
		int planks = AiInventory.count(inv, st -> st.is(ItemTags.PLANKS));
		int cobble = AiInventory.count(inv, st -> st.is(ItemTags.STONE_TOOL_MATERIALS));
		int rawIron = AiInventory.count(inv, st -> st.is(Items.RAW_IRON)) + (now >= furnaceReadyAt ? 1 : 0);
		int iron = AiInventory.count(inv, st -> st.is(Items.IRON_INGOT));
		int coal = AiInventory.count(inv, st -> st.is(ItemTags.COALS));
		int fuel = coal + logs + planks / 2;
		int building = buildingBlocks();
		int friends = (int) level.getEntities(ai, ai.getBoundingBox().inflate(32), e -> e instanceof AiPlayerEntity || e instanceof ServerPlayer).size();
		double cheapest = PowerRules.cheapestLocked(s.powers, MarvelRuntime.presets().powers().values()).map(PowerDef::cost).orElse(0.0);
		boolean hasShelter = s.home != null;
		boolean hasHq = s.lifetimeStats.getOrDefault("hq_built", 0) > 0;
		int animals = level.getEntitiesOfClass(Animal.class, ai.getBoundingBox().inflate(24)).size();
		return new Snapshot(ai.food, ai.getHealth() / ai.getMaxHealth(), edible, hostile != null,
				hostile == null ? 99 : hostile.distanceTo(ai), allyDanger, logs, planks,
				AiInventory.count(inv, st -> st.is(Items.STICK)), AiInventory.toolTier(inv), AiInventory.weaponTier(inv) > 0,
				cobble, rawIron, iron, coal, fuel, AiCrafting.has(inv, Items.FURNACE) || furnacePos != null,
				hasShelter, hasHq, !level.isBrightOutside(), friends, (int) (now - lastSocial),
				MarvelRuntime.universe().state().rules.aiPowers ? s.powers.cores() : 0, cheapest, !order.isEmpty(), animals, building);
	}

	// =================================================================== execution

	/** Executes one tick of the current objective. Returns false when it is complete. */
	private boolean act(ServerLevel level, AiCharacterState s, long now) {
		return switch (objective) {
			case IDLE -> false;
			case SURVIVE_EAT -> { ai.eatBest(); yield false; }
			case RETREAT_HEAL -> retreat(level);
			case DEFEND -> fight(level, s, now, nearestHostile(level, 20));
			case PROTECT_ALLY -> fight(level, s, now, allyInDanger(level));
			case HUNT_FOOD -> hunt(level, s, now);
			case GATHER_WOOD -> mineNearest(level, now, st -> st.is(BlockTags.LOGS), 32, 12, "wood");
			case CRAFT_GEAR -> craft(level, s, now);
			case MINE_STONE -> mineNearest(level, now, st -> st.is(BlockTags.BASE_STONE_OVERWORLD) || st.is(Blocks.COBBLESTONE), 12, 6, "stone")
					|| (AiInventory.count(ai.inventory, x -> x.is(ItemTags.STONE_TOOL_MATERIALS)) < 32 && staircase(level, now, -999));
			case MINE_ORE -> mineOre(level, s, now);
			case SMELT -> smelt(level, s, now);
			case BUILD_SHELTER -> build(level, s, now, "shelter");
			case BUILD_HEADQUARTERS -> build(level, s, now, hqFor(s));
			case SOCIALIZE -> socialize(level, s, now);
			case EXPLORE -> explore(level, s, now);
			case PURSUE_POWER -> { pursuePower(s); yield false; }
			case FOLLOW_ORDER -> followOrder(level, s, now);
		};
	}

	// ---------------------------------------------------------------- mining

	private boolean mineNearest(ServerLevel level, long now, Predicate<BlockState> what, int h, int v, String label) {
		if (targetBlock == null || !what.test(level.getBlockState(targetBlock))) {
			targetBlock = findBlock(level, what, h, v, now);
			digTicks = 0;
			if (targetBlock == null) return false;
		}
		return mine(level, now, targetBlock, label);
	}

	/** Moves next to a block and digs it with real dig progress; returns false when finished or impossible. */
	private boolean mine(ServerLevel level, long now, BlockPos pos, String label) {
		BlockState state = level.getBlockState(pos);
		if (state.isAir()) { targetBlock = null; return true; }
		double dist = ai.getEyePosition().distanceTo(Vec3.atCenterOf(pos));
		if (dist > 4.5) {
			if (ai.getNavigation().isDone() || now % 20 == 0) ai.getNavigation().moveTo(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, 1.0);
			if (watchdog.stalled(now, dist)) { watchdog.fail(pos.asLong(), now); targetBlock = null; watchdog.start(now); }
			return true;
		}
		ai.getNavigation().stop();
		ai.getLookControl().setLookAt(Vec3.atCenterOf(pos));
		if (digTicks == 0) {
			AiInventory.holdBestFor(ai, state);
			float hardness = state.getDestroySpeed(level, pos);
			if (hardness < 0) { watchdog.fail(pos.asLong(), now); targetBlock = null; return true; }
			ItemStack tool = ai.getMainHandItem();
			boolean harvest = !state.requiresCorrectToolForDrops() || tool.isCorrectToolForDrops(state);
			float speed = Math.max(1, tool.getDestroySpeed(state)) * (float) ai.getAttributeValue(net.minecraft.world.entity.ai.attributes.Attributes.BLOCK_BREAK_SPEED);
			digNeeded = Math.max(2, (int) Math.ceil(hardness * (harvest ? 30 : 100) / speed));
			if (!harvest && state.requiresCorrectToolForDrops()) {          // pointless to dig without the right tool
				watchdog.fail(pos.asLong(), now); targetBlock = null; return false;
			}
		}
		digTicks++;
		if (digTicks % 4 == 0) ai.swingForAttack(InteractionHand.MAIN_HAND);
		level.destroyBlockProgress(ai.getId(), pos, Math.min(9, digTicks * 10 / digNeeded));
		if (digTicks < digNeeded) return true;
		// Break: drops go straight into the AI's inventory, exactly like a player picking them up.
		BlockEntity be = level.getBlockEntity(pos);
		ItemStack tool = ai.getMainHandItem();
		for (ItemStack drop : Block.getDrops(state, level, pos, be, ai, tool)) ai.give(drop);
		state.spawnAfterBreak(level, pos, tool, true, ai);
		level.destroyBlock(pos, false, ai);
		level.destroyBlockProgress(ai.getId(), pos, -1);
		if (!tool.isEmpty() && tool.isDamageableItem()) tool.hurtAndBreak(1, ai, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
		AiCharacterState s = ai.state();
		if (s != null) {
			s.stat("blocks_mined", 1);
			String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
			if (id.contains("ore") && !s.discoveries.containsKey(id)) {
				s.discoveries.put(id, new int[]{pos.getX(), pos.getY(), pos.getZ()});
				s.remember("Found " + id.replace('_', ' ') + " at " + pos.toShortString());
				if (id.contains("diamond")) MarvelRuntime.universe().record("discovery", s.profile.username, s.profile.username + " found diamonds!");
			}
		}
		digTicks = 0;
		targetBlock = null;
		// Keep chopping a tree upward while logs are within reach.
		if (state.is(BlockTags.LOGS) && level.getBlockState(pos.above()).is(BlockTags.LOGS) && pos.above().getY() - ai.getBlockY() <= 4) targetBlock = pos.above();
		return AiInventory.count(ai.inventory, st -> true) < 36 * 64;
	}

	private BlockPos findBlock(ServerLevel level, Predicate<BlockState> what, int h, int v, long now) {
		BlockPos origin = ai.blockPosition();
		BlockPos best = null;
		double bestD = Double.MAX_VALUE;
		BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
		for (int dy = -v; dy <= v; dy++) for (int dx = -h; dx <= h; dx++) for (int dz = -h; dz <= h; dz++) {
			double d = dx * dx + dz * dz + dy * dy * 2.0;
			if (d >= bestD) continue;
			m.set(origin.getX() + dx, origin.getY() + dy, origin.getZ() + dz);
			if (!level.isLoaded(m)) continue;
			if (!what.test(level.getBlockState(m))) continue;
			if (!exposed(level, m) || watchdog.blacklisted(m.asLong(), now)) continue;
			best = m.immutable(); bestD = d;
		}
		return best;
	}

	private static boolean exposed(ServerLevel level, BlockPos p) {
		for (Direction d : Direction.values()) {
			BlockState n = level.getBlockState(p.relative(d));
			if (n.isAir() || n.canBeReplaced()) return true;
		}
		return false;
	}

	private boolean mineOre(ServerLevel level, AiCharacterState s, long now) {
		int tier = AiInventory.toolTier(ai.inventory);
		Predicate<BlockState> ore = st -> st.is(net.minecraft.tags.BlockItemTags.COAL_ORES.block()) || st.is(BlockTags.COPPER_ORES)
				|| (tier >= 2 && st.is(BlockTags.IRON_ORES)) || (tier >= 3 && (st.is(BlockTags.GOLD_ORES) || st.is(net.minecraft.tags.BlockItemTags.DIAMOND_ORES.block()) || st.is(net.minecraft.tags.BlockItemTags.REDSTONE_ORES.block())));
		// StrategyDNA: compare scanning for exposed ore vs. digging a staircase toward ore-rich depths.
		var methods = List.of(new StrategyMemory.Method("ore_scan", 10, 2, true),
				new StrategyMemory.Method("ore_staircase", 10, 4, tier >= 1));
		String method = s.strategies.best(methods).map(StrategyMemory.Method::key).orElse("ore_scan");
		if (targetBlock != null || method.equals("ore_scan")) {
			if (mineNearest(level, now, ore, 20, 10, "ore")) return true;
			s.strategies.failure("ore_scan", 1);
		}
		BlockPos seen = findBlock(level, ore, 6, 6, now);
		if (seen != null) { targetBlock = seen; return true; }
		boolean digging = staircase(level, now, 16);
		if (!digging) s.strategies.failure("ore_staircase", now - objectiveStart);
		else if (ai.getBlockY() <= 16) s.strategies.success("ore_staircase", now - objectiveStart);
		return digging && AiInventory.count(ai.inventory, x -> x.is(Items.RAW_IRON) || x.is(ItemTags.COALS)) < 24;
	}

	/** Digs a walkable 1x2 staircase downward toward targetY, avoiding lava. */
	private boolean staircase(ServerLevel level, long now, int targetY) {
		if (AiInventory.toolTier(ai.inventory) < 1) return false;
		if (targetBlock != null) return mine(level, now, targetBlock, "stairs");
		if (stairDir == null) stairDir = Direction.Plane.HORIZONTAL.getRandomDirection(ai.getRandom());
		BlockPos feet = ai.blockPosition();
		boolean down = feet.getY() > targetY;
		BlockPos front = feet.relative(stairDir);
		BlockPos[] dig = down ? new BlockPos[]{front.above(), front, front.below()} : new BlockPos[]{front.above(), front};
		for (BlockPos p : dig) {
			for (Direction d : Direction.values()) if (level.getFluidState(p.relative(d)).is(net.minecraft.tags.FluidTags.LAVA)) {
				stairDir = stairDir.getClockWise();
				return true;
			}
			BlockState st = level.getBlockState(p);
			if (!st.isAir() && !st.canBeReplaced() && st.getDestroySpeed(level, p) >= 0) { targetBlock = p; return true; }
		}
		BlockPos stepTo = down ? front.below() : front;
		ai.getMoveControl().setWantedPosition(stepTo.getX() + 0.5, stepTo.getY(), stepTo.getZ() + 0.5, 1.0);
		return feet.getY() > -58;
	}

	// ---------------------------------------------------------------- crafting & smelting

	private boolean craft(ServerLevel level, AiCharacterState s, long now) {
		int logs = AiInventory.count(ai.inventory, st -> st.is(ItemTags.LOGS));
		if (AiInventory.count(ai.inventory, st -> st.is(ItemTags.PLANKS)) < 12 && logs > 0) AiCrafting.logsToPlanks(ai, Math.min(logs, 4));
		if (AiInventory.count(ai.inventory, st -> st.is(Items.STICK)) < 4) AiCrafting.get("sticks").ifPresent(r -> AiCrafting.craft(ai, r));
		for (String want : AiCrafting.wishlist(ai)) {
			var r = AiCrafting.get(want).orElse(null);
			if (r == null || !AiCrafting.canCraft(ai.inventory, r)) continue;
			if (r.needsTable() && !ensureTable(level)) return true;     // walking to / placing a table
			if (AiCrafting.craft(ai, r)) {
				ai.swingForAttack(InteractionHand.MAIN_HAND);
				s.stat("items_crafted", 1);
				s.remember("Crafted " + want.replace('_', ' '));
				if (want.contains("diamond") || want.equals("iron_pickaxe")) MarvelRuntime.universe().record("crafting", s.profile.username, s.profile.username + " crafted a " + want.replace('_', ' '));
				if (want.equals("furnace") && furnacePos == null) placeNear(level, Items.FURNACE);
				return true;      // one craft per tick, continue next tick
			}
		}
		AiInventory.equipArmor(ai);
		return false;
	}

	private BlockPos findNearbyBlock(ServerLevel level, Block b, int r) {
		for (BlockPos p : BlockPos.betweenClosed(ai.blockPosition().offset(-r, -2, -r), ai.blockPosition().offset(r, 2, r)))
			if (level.getBlockState(p).is(b)) return p.immutable();
		return null;
	}

	private boolean ensureTable(ServerLevel level) {
		if (findNearbyBlock(level, Blocks.CRAFTING_TABLE, 5) != null) return true;
		if (!AiCrafting.has(ai.inventory, Items.CRAFTING_TABLE)) AiCrafting.get("crafting_table").ifPresent(r -> AiCrafting.craft(ai, r));
		return placeNear(level, Items.CRAFTING_TABLE) != null;
	}

	/** Places a block item from the inventory on solid ground next to the AI. */
	private BlockPos placeNear(ServerLevel level, Item item) {
		if (!(item instanceof BlockItem bi) || !AiCrafting.has(ai.inventory, item)) return null;
		for (Direction d : Direction.Plane.HORIZONTAL) {
			BlockPos p = ai.blockPosition().relative(d);
			if ((level.getBlockState(p).isAir() || level.getBlockState(p).canBeReplaced()) && level.getBlockState(p.below()).isSolidRender()) {
				level.setBlockAndUpdate(p, bi.getBlock().defaultBlockState());
				consume(item, 1);
				ai.swingForAttack(InteractionHand.MAIN_HAND);
				if (item == Items.FURNACE) furnacePos = p;
				return p;
			}
		}
		return null;
	}

	private boolean smelt(ServerLevel level, AiCharacterState s, long now) {
		if (furnacePos == null || !(level.getBlockEntity(furnacePos) instanceof AbstractFurnaceBlockEntity)) {
			furnacePos = findNearbyBlock(level, Blocks.FURNACE, 16);
			if (furnacePos == null && placeNear(level, Items.FURNACE) == null) return false;
		}
		double dist = ai.position().distanceTo(Vec3.atCenterOf(furnacePos));
		if (dist > 3.5) {
			if (ai.getNavigation().isDone() || now % 20 == 0) ai.getNavigation().moveTo(furnacePos.getX() + 0.5, furnacePos.getY(), furnacePos.getZ() + 0.5, 1.0);
			return !watchdog.stalled(now, dist);
		}
		if (!(level.getBlockEntity(furnacePos) instanceof AbstractFurnaceBlockEntity furnace)) return false;
		ai.getLookControl().setLookAt(Vec3.atCenterOf(furnacePos));
		ItemStack out = furnace.getItem(2);                 // collect smelted output
		if (!out.isEmpty()) {
			ai.give(out.copy());
			s.stat("items_smelted", out.getCount());
			furnace.setItem(2, ItemStack.EMPTY);
			furnaceReadyAt = Long.MAX_VALUE;
		}
		int raw = AiInventory.count(ai.inventory, st -> st.is(Items.RAW_IRON) || st.is(Items.RAW_GOLD) || st.is(Items.RAW_COPPER) || st.is(Items.SAND)
				|| st.is(Items.BEEF) || st.is(Items.PORKCHOP) || st.is(Items.CHICKEN) || st.is(Items.MUTTON));
		if (raw > 0 && furnace.getItem(0).isEmpty()) {
			for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
				ItemStack st = ai.inventory.getItem(i);
				if (st.is(Items.RAW_IRON) || st.is(Items.RAW_GOLD) || st.is(Items.RAW_COPPER) || st.is(Items.SAND) || st.is(Items.BEEF) || st.is(Items.PORKCHOP) || st.is(Items.CHICKEN) || st.is(Items.MUTTON)) {
					int n = Math.min(st.getCount(), 16);
					furnace.setItem(0, st.split(n));
					furnaceReadyAt = now + 200L * n;
					break;
				}
			}
		}
		if (furnace.getItem(1).isEmpty()) {
			for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
				ItemStack st = ai.inventory.getItem(i);
				if (st.is(ItemTags.COALS) || st.is(ItemTags.PLANKS) || st.is(ItemTags.LOGS)) { furnace.setItem(1, st.split(Math.min(st.getCount(), 8))); break; }
			}
		}
		furnace.setChanged();
		ai.inventory.setChanged();
		ai.swingForAttack(InteractionHand.MAIN_HAND);
		return false;
	}

	// ---------------------------------------------------------------- combat & food

	private boolean fight(ServerLevel level, AiCharacterState s, long now, LivingEntity target) {
		if (target == null || !target.isAlive()) return false;
		targetEntity = target;
		double dist = ai.distanceTo(target);
		if (target instanceof Creeper c && c.getSwellDir() > 0 && dist < 5) {      // instinct: back off from a fusing creeper
			Vec3 away = ai.position().add(ai.position().subtract(target.position()).normalize().scale(6));
			ai.getNavigation().moveTo(away.x, away.y, away.z, 1.4);
			return true;
		}
		ai.getLookControl().setLookAt(target, 30, 30);
		if (tryPowerAttack(level, s, target, dist)) return true;
		if (ai.getMainHandItem().isEmpty() || !ai.getMainHandItem().is(ItemTags.SWORDS)) AiInventory.holdBestFor(ai, null);
		if (dist > 2.6) {
			if (ai.getNavigation().isDone() || now % 10 == 0) ai.getNavigation().moveTo(target, 1.25);
			return dist < 32 && !watchdog.stalled(now, dist);
		}
		if (now >= attackReadyAt) {
			ai.swingForAttack(InteractionHand.MAIN_HAND);
			ai.doHurtTarget(level, target);
			attackReadyAt = now + 12;
			ItemStack w = ai.getMainHandItem();
			if (w.isDamageableItem()) w.hurtAndBreak(1, ai, net.minecraft.world.entity.EquipmentSlot.MAINHAND);
			if (!target.isAlive()) {
				s.stat("kills", 1);
				ai.awardXp(5);
				s.remember("Defeated a " + target.getType().getDescription().getString());
				if (objective == Objective.PROTECT_ALLY && orderFrom != null) shareExperience(level, s, "fought off a " + target.getType().getDescription().getString());
			}
		}
		return target.isAlive();
	}

	private boolean tryPowerAttack(ServerLevel level, AiCharacterState s, LivingEntity target, double dist) {
		if (!MarvelRuntime.universe().state().rules.aiPowers) return false;
		for (String id : List.of("chaos_magic", "repulsor_blast", "lightning_manipulation", "life_force_absorption", "ice_manipulation", "fire_manipulation", "energy_pulse")) {
			if (!s.powers.powerEnabled(id)) continue;
			PowerDef d = MarvelRuntime.presets().power(id).orElse(null);
			if (d == null || dist > d.range() || MarvelRuntime.powerService().cooldownRemaining(ai, id) > 0 || s.powers.energy < d.energyCost()) continue;
			if (!ai.hasLineOfSight(target)) continue;
			ai.lookAt(net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES, target.getEyePosition());
			var r = MarvelRuntime.powerService().activate(ai, s.powers, id, 1);
			if (r.outcome() == com.zmftechnologies.marvelai.power.PowerService.Outcome.OK) return true;
		}
		return false;
	}

	private boolean hunt(ServerLevel level, AiCharacterState s, long now) {
		if (targetEntity == null || !targetEntity.isAlive()) {
			targetEntity = level.getEntitiesOfClass(Animal.class, ai.getBoundingBox().inflate(24), a -> !a.isBaby() && !(a instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame()))
					.stream().min(Comparator.comparingDouble(ai::distanceToSqr)).orElse(null);
			if (targetEntity == null) {
				// No animals: fall back to apples from leaves or explore for food.
				return mineNearest(level, now, st -> st.is(BlockTags.LEAVES), 10, 6, "leaves") || explore(level, s, now);
			}
		}
		boolean alive = fight(level, s, now, targetEntity);
		if (!alive) { s.stat("animals_hunted", 1); targetEntity = null; }
		return AiInventory.count(ai.inventory, st -> st.has(net.minecraft.core.component.DataComponents.FOOD)) < 6;
	}

	private boolean retreat(ServerLevel level) {
		LivingEntity h = nearestHostile(level, 16);
		ai.eatBest();
		if (h == null) return false;
		Vec3 away = ai.position().add(ai.position().subtract(h.position()).normalize().scale(10));
		ai.getNavigation().moveTo(away.x, away.y, away.z, 1.4);
		return ai.getHealth() < ai.getMaxHealth() * 0.6;
	}

	private LivingEntity nearestHostile(ServerLevel level, double r) {
		return level.getEntitiesOfClass(LivingEntity.class, ai.getBoundingBox().inflate(r), e -> e instanceof Enemy && e.isAlive() && ai.hasLineOfSight(e))
				.stream().min(Comparator.comparingDouble(ai::distanceToSqr)).orElse(null);
	}

	/** A hostile attacking the user or another AI ally nearby. */
	private LivingEntity allyInDanger(ServerLevel level) {
		for (LivingEntity ally : level.getEntitiesOfClass(LivingEntity.class, ai.getBoundingBox().inflate(20), e -> (e instanceof ServerPlayer || e instanceof AiPlayerEntity) && e != ai)) {
			LivingEntity attacker = ally.getLastHurtByMob();
			if (attacker instanceof Enemy && attacker.isAlive() && ally.tickCount - ally.getLastHurtByMobTimestamp() < 200) return attacker;
		}
		return null;
	}

	// ---------------------------------------------------------------- building

	private String hqFor(AiCharacterState s) {
		return MarvelRuntime.presets().hero(s.profile.heroId).map(h -> h.headquarters()).orElse("hawkeye_farmhouse");
	}

	private int buildingBlocks() {
		return AiInventory.count(ai.inventory, st -> st.getItem() instanceof BlockItem bi && isBuildingBlock(bi.getBlock().defaultBlockState()));
	}

	private static boolean isBuildingBlock(BlockState s) {
		return s.is(BlockTags.PLANKS) || s.is(Blocks.COBBLESTONE) || s.is(Blocks.STONE) || s.is(Blocks.COBBLED_DEEPSLATE) || s.is(BlockTags.STONE_BRICKS)
				|| s.is(Blocks.BRICKS) || s.is(BlockTags.LOGS) || s.is(Blocks.SANDSTONE) || s.is(Blocks.GLASS) || s.is(Blocks.DEEPSLATE_BRICKS);
	}

	private boolean build(ServerLevel level, AiCharacterState s, long now, String blueprintId) {
		if (project == null || !project.id.equals(blueprintId)) {
			project = BlueprintLibrary.get(blueprintId).orElse(null);
			if (project == null) return false;
			projectIndex = 0;
			projectOrigin = resumeOrigin(s, blueprintId);
			if (projectOrigin == null) projectOrigin = chooseSite(level, project);
			if (projectOrigin == null) return false;
			s.unfinishedProject = blueprintId + "@" + projectOrigin.getX() + "," + projectOrigin.getY() + "," + projectOrigin.getZ();
			say(blueprintId.equals("shelter") ? "Building a house here." : "Breaking ground on my " + project.name + "!", now);
		}
		var placements = project.placements();
		boolean creative = MarvelRuntime.universe().state().rules.creativeInstantBuild && !orderArg.isEmpty();
		for (int budget = creative ? 64 : 1; budget > 0 && projectIndex < placements.size(); ) {
			Blueprint.Placement p = placements.get(projectIndex);
			BlockPos at = projectOrigin.offset(p.dx(), p.dy(), p.dz());
			BlockState existing = level.getBlockState(at);
			if (p.role() == Blueprint.Role.DOOR_GAP) {
				if (!existing.isAir() && !existing.canBeReplaced()) { targetBlock = at; return mine(level, now, at, "clear"); }
				projectIndex++; continue;
			}
			if (p.role() == Blueprint.Role.FARMLAND || p.role() == Blueprint.Role.WATER) { projectIndex++; continue; }
			if (!existing.isAir() && !existing.canBeReplaced() && !existing.is(BlockTags.LEAVES)) { projectIndex++; continue; } // already solid
			double dist = ai.getEyePosition().distanceTo(Vec3.atCenterOf(at));
			if (!creative && dist > 4.5) {
				if (ai.getNavigation().isDone() || now % 20 == 0) ai.getNavigation().moveTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, 1.0);
				if (watchdog.stalled(now, dist)) { projectIndex++; watchdog.start(now); }      // unreachable spot: skip it
				return true;
			}
			BlockState place = material(p.role(), creative);
			if (place == null) {
				s.remember("Ran out of materials while building " + project.name);
				say(dialogue.requestResource("building blocks", "anyone"), now);
				return false;     // project stays unfinished and resumes later
			}
			if (ai.blockPosition().equals(at) || ai.blockPosition().above().equals(at)) {      // never build inside yourself
				ai.getMoveControl().setWantedPosition(at.getX() + 2.5, at.getY(), at.getZ() + 0.5, 1.0);
				return true;
			}
			level.setBlockAndUpdate(at, place);
			ai.swingForAttack(InteractionHand.MAIN_HAND);
			projectIndex++;
			budget--;
			s.stat("blocks_placed", 1);
		}
		if (projectIndex >= placements.size()) {
			BlockPos o = projectOrigin;
			if (project.id.equals("shelter")) s.home = new int[]{o.getX() + 2, o.getY() + 1, o.getZ() + 2};
			else s.stat("hq_built", 1);
			s.unfinishedProject = "";
			s.remember("Finished building " + project.name + " at " + o.toShortString());
			MarvelRuntime.universe().record("construction", s.profile.username, s.profile.username + " completed " + project.name + " at " + o.toShortString());
			say("Done! My " + project.name + " is finished.", now);
			if (order.equals("BUILD")) clearOrder();
			project = null;
			return false;
		}
		return true;
	}

	private BlockPos resumeOrigin(AiCharacterState s, String id) {
		if (s.unfinishedProject == null || !s.unfinishedProject.startsWith(id + "@")) return null;
		String[] c = s.unfinishedProject.substring(id.length() + 1).split(",");
		return new BlockPos(Integer.parseInt(c[0]), Integer.parseInt(c[1]), Integer.parseInt(c[2]));
	}

	/** Finds reasonably flat, dry ground for a footprint near the AI (or near the ordering player). */
	private BlockPos chooseSite(ServerLevel level, Blueprint b) {
		BlockPos center = ai.blockPosition();
		if (orderFrom != null && level.getPlayerByUUID(orderFrom) instanceof ServerPlayer p) center = p.blockPosition();
		BlockPos best = null; int bestScore = Integer.MAX_VALUE;
		for (int attempt = 0; attempt < 24; attempt++) {
			int ox = center.getX() + ai.getRandom().nextInt(41) - 20 + 6, oz = center.getZ() + ai.getRandom().nextInt(41) - 20 + 6;
			int y0 = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ox, oz);
			int minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE; boolean water = false;
			for (int dx = 0; dx < b.width; dx += Math.max(1, b.width / 4)) for (int dz = 0; dz < b.depth; dz += Math.max(1, b.depth / 4)) {
				int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, ox + dx, oz + dz);
				minY = Math.min(minY, y); maxY = Math.max(maxY, y);
				if (!level.getFluidState(new BlockPos(ox + dx, y - 1, oz + dz)).isEmpty()) water = true;
			}
			int score = (maxY - minY) * 10 + (water ? 1000 : 0);
			if (score < bestScore) { bestScore = score; best = new BlockPos(ox, y0, oz); }
		}
		return bestScore < 60 ? best : null;
	}

	private BlockState material(Blueprint.Role role, boolean creative) {
		String preferred = project.palette.get(role);
		Block pref = BuiltInRegistries.BLOCK.getValue(Identifier.parse(preferred));
		if (creative) return pref.defaultBlockState();
		if (consume(pref.asItem(), 1)) return pref.defaultBlockState();
		if (role == Blueprint.Role.LIGHT) return consume(Items.TORCH, 1) ? Blocks.TORCH.defaultBlockState() : Blocks.AIR.defaultBlockState();
		if (role == Blueprint.Role.GLASS && consume(Items.GLASS, 1)) return Blocks.GLASS.defaultBlockState();
		// Substitute any building block the AI owns (ArchitectureDNA material substitution).
		for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
			ItemStack st = ai.inventory.getItem(i);
			if (st.getItem() instanceof BlockItem bi && isBuildingBlock(bi.getBlock().defaultBlockState())) {
				st.shrink(1);
				ai.inventory.setChanged();
				return bi.getBlock().defaultBlockState();
			}
		}
		return null;
	}

	private boolean consume(Item item, int n) {
		if (item == Items.AIR || AiInventory.count(ai.inventory, st -> st.is(item)) < n) return false;
		for (int i = 0; i < ai.inventory.getContainerSize() && n > 0; i++) {
			ItemStack st = ai.inventory.getItem(i);
			if (!st.is(item)) continue;
			int t = Math.min(n, st.getCount());
			st.shrink(t); n -= t;
		}
		ai.inventory.setChanged();
		return true;
	}

	// ---------------------------------------------------------------- social & exploration

	private boolean socialize(ServerLevel level, AiCharacterState s, long now) {
		if (targetEntity == null || !targetEntity.isAlive()) {
			targetEntity = level.getEntitiesOfClass(LivingEntity.class, ai.getBoundingBox().inflate(32), e -> (e instanceof AiPlayerEntity || e instanceof ServerPlayer) && e != ai)
					.stream().max(Comparator.comparingDouble(e -> s.relationshipWith(idOf(e)).affinity - ai.distanceTo(e))).orElse(null);
			if (targetEntity == null) return false;
		}
		double dist = ai.distanceTo(targetEntity);
		if (dist > 3) {
			if (ai.getNavigation().isDone() || now % 20 == 0) ai.getNavigation().moveTo(targetEntity, 1.0);
			return !watchdog.stalled(now, dist);
		}
		ai.getLookControl().setLookAt(targetEntity, 30, 30);
		String otherId = idOf(targetEntity);
		Relationship r = s.relationshipWith(otherId);
		say(dialogue.greet(s, targetEntity.getName().getString(), r), now);
		double delta = 3 + 6 * s.profile.trait("friendliness") - 3 * s.profile.trait("competitiveness") * (r.type == Relationship.Type.RIVAL ? 1 : 0);
		String what = objectiveMemory();
		r.interact(delta, what);
		if (targetEntity instanceof AiPlayerEntity other && other.state() != null) {
			other.state().relationshipWith(s.profile.id).interact(delta, what);
			// Cooperation: share food with a hungry friend.
			if (other.food < 10 && r.affinity > 20) {
				for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
					ItemStack st = ai.inventory.getItem(i);
					if (st.has(net.minecraft.core.component.DataComponents.FOOD) && st.getCount() > 2) {
						other.give(st.split(2)); ai.inventory.setChanged();
						say("Here " + other.username() + ", take some " + st.getHoverName().getString() + ".", now + 1);
						break;
					}
				}
			}
		}
		s.remember("Talked with " + targetEntity.getName().getString());
		lastSocial = now;
		return false;
	}

	private String objectiveMemory() {
		return switch (objective) {
			case SOCIALIZE -> "hung out by spawn";
			default -> "worked on " + objective.name().toLowerCase(Locale.ROOT).replace('_', ' ');
		};
	}

	private void shareExperience(ServerLevel level, AiCharacterState s, String what) {
		if (orderFrom == null) return;
		s.relationshipWith(orderFrom.toString()).interact(5, what);
	}

	static String idOf(Entity e) {
		if (e instanceof AiPlayerEntity a) return a.characterId();
		return e.getUUID().toString();
	}

	private boolean explore(ServerLevel level, AiCharacterState s, long now) {
		if (exploreTarget == null) {
			double a = ai.getRandom().nextDouble() * Math.PI * 2;
			double r = 32 + ai.getRandom().nextInt(48);
			Vec3 home = s.home != null ? new Vec3(s.home[0], s.home[1], s.home[2]) : ai.position();
			exploreTarget = home.add(Math.cos(a) * r, 0, Math.sin(a) * r);
		}
		double dist = ai.position().distanceTo(exploreTarget);
		if (dist < 4) {
			String biome = level.getBiome(ai.blockPosition()).unwrapKey().map(k -> k.identifier().getPath()).orElse("unknown");
			if (!s.discoveries.containsKey("biome:" + biome)) {
				s.discoveries.put("biome:" + biome, new int[]{ai.getBlockX(), ai.getBlockY(), ai.getBlockZ()});
				s.remember("Discovered a " + biome.replace('_', ' ') + " biome");
			}
			exploreTarget = null;
			return false;
		}
		if (ai.getNavigation().isDone() || now % 40 == 0) ai.getNavigation().moveTo(exploreTarget.x, level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, (int) exploreTarget.x, (int) exploreTarget.z), exploreTarget.z, 1.0);
		if (watchdog.stalled(now, dist)) { exploreTarget = null; return false; }
		return true;
	}

	// ---------------------------------------------------------------- powers & progression

	private void convertXp(AiCharacterState s) {
		if (ai.xpPoints >= 100) {
			var econ = MarvelRuntime.economy().economy();
			var plan = econ.planXp(ai.xpPoints, 0, 100, com.zmftechnologies.marvelai.engines.economy.Economy.Mode.parse(MarvelRuntime.universe().state().mode));
			ai.xpPoints -= (int) plan.pointsUsed();
			CoreLedger l = s.powers.ledger(); l.credit(plan.cores()); s.powers.store(l);
		}
	}

	private void pursuePower(AiCharacterState s) {
		var hero = MarvelRuntime.presets().hero(s.profile.heroId).orElse(null);
		List<PowerDef> candidates = new ArrayList<>();
		if (hero != null) for (String id : hero.recommendedPowers()) MarvelRuntime.presets().power(id).ifPresent(candidates::add);
		candidates.addAll(MarvelRuntime.presets().powers().values());
		for (PowerDef d : candidates) {
			if (PowerRules.unlock(s.powers, d, 1) == PowerRules.UnlockResult.UNLOCKED) {
				s.remember("Unlocked " + d.name());
				MarvelRuntime.universe().record("power", s.profile.username, s.profile.username + " unlocked " + d.name());
				say("I just unlocked " + d.name() + "!", ai.level().getGameTime());
				return;
			}
		}
	}

	// ---------------------------------------------------------------- orders

	public void setOrder(String type, String arg, UUID from) {
		order = type; orderArg = arg == null ? "" : arg; orderFrom = from;
		project = null;
		switchTo(Objective.FOLLOW_ORDER, ai.state(), ai.level().getGameTime());
	}

	public void clearOrder() { order = ""; orderArg = ""; }

	private boolean followOrder(ServerLevel level, AiCharacterState s, long now) {
		ServerPlayer boss = orderFrom == null ? null : level.getServer().getPlayerList().getPlayer(orderFrom);
		switch (order) {
			case "FOLLOW_ME", "PROTECT" -> {
				if (boss == null) { clearOrder(); return false; }
				LivingEntity threat = allyInDanger(level);
				if (threat == null) threat = nearestHostile(level, 12);
				if (threat != null) { fight(level, s, now, threat); return true; }
				double d = ai.distanceTo(boss);
				if (d > 4) { if (ai.getNavigation().isDone() || now % 10 == 0) ai.getNavigation().moveTo(boss, d > 12 ? 1.4 : 1.0); }
				else ai.getNavigation().stop();
				if (d > 64) ai.teleportTo(boss.getX(), boss.getY(), boss.getZ());
				return true;
			}
			case "BUILD" -> { return build(level, s, now, orderArg.isEmpty() ? "shelter" : orderArg) || !order.isEmpty() && project != null; }
			case "HELP_VILLAGE" -> { return build(level, s, now, "shelter"); }
			case "GATHER" -> {
				Predicate<BlockState> p = switch (orderArg) {
					case "wood" -> st -> st.is(BlockTags.LOGS);
					case "stone" -> st -> st.is(BlockTags.BASE_STONE_OVERWORLD);
					case "coal" -> st -> st.is(net.minecraft.tags.BlockItemTags.COAL_ORES.block());
					case "iron" -> st -> st.is(BlockTags.IRON_ORES);
					case "gold" -> st -> st.is(BlockTags.GOLD_ORES);
					case "diamond" -> st -> st.is(net.minecraft.tags.BlockItemTags.DIAMOND_ORES.block());
					default -> st -> false;
				};
				if (orderArg.equals("food")) return hunt(level, s, now);
				return mineNearest(level, now, p, 24, 12, orderArg) || staircase(level, now, orderArg.equals("diamond") ? -54 : 16);
			}
			case "GATHER_CORES" -> {
				// Mine valuables, then hand the cores' worth over through the user's Sacrifice Chamber.
				if (boss != null && AiInventory.count(ai.inventory, st -> MarvelRuntime.economy().economy().isSacrificable(BuiltInRegistries.ITEM.getKey(st.getItem()).toString())) >= 16) {
					if (ai.distanceTo(boss) > 3) { ai.getNavigation().moveTo(boss, 1.2); return true; }
					for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
						ItemStack st = ai.inventory.getItem(i);
						if (MarvelRuntime.economy().economy().isSacrificable(BuiltInRegistries.ITEM.getKey(st.getItem()).toString())) {
							ItemStack give = st.split(st.getCount());
							if (!boss.getInventory().add(give)) boss.spawnAtLocation(level, give);
						}
					}
					say("Here are some resources for your Sacrifice Chamber, " + boss.getName().getString() + "!", now);
					return true;
				}
				return mineOre(level, s, now) || mineNearest(level, now, st -> st.is(BlockTags.LOGS), 24, 8, "wood");
			}
			default -> { clearOrder(); return false; }
		}
	}

	// ---------------------------------------------------------------- chat

	public void onPickup(Item item, int count) {
		AiCharacterState s = ai.state();
		if (s != null) s.stat("items_collected", count);
	}

	public void say(String text, long now) {
		if (text == null || text.isBlank() || now < nextChat) return;
		nextChat = now + 200;
		MarvelRuntime.smp().chat(ai, text);
	}
}
