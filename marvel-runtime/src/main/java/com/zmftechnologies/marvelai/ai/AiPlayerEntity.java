package com.zmftechnologies.marvelai.ai;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.engines.universe.AiCharacterState;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.*;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.ai.goal.OpenDoorGoal;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * ZMF LivingPlayer — an autonomous, player-like inhabitant of an AI SMP. It has a real 36-slot inventory,
 * armor and hand slots, health, hunger with natural regeneration, experience points and a persistent mind
 * stored in the universe save. No Minecraft account is used or impersonated.
 */
public class AiPlayerEntity extends PathfinderMob {
	private static final EntityDataAccessor<String> USERNAME = SynchedEntityData.defineId(AiPlayerEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<String> HERO = SynchedEntityData.defineId(AiPlayerEntity.class, EntityDataSerializers.STRING);
	private static final EntityDataAccessor<Boolean> SLIM = SynchedEntityData.defineId(AiPlayerEntity.class, EntityDataSerializers.BOOLEAN);

	public final SimpleContainer inventory = new SimpleContainer(36);
	private String characterId = "";
	public int food = 20;
	public float saturation = 5;
	public float exhaustion;
	public int xpPoints;
	private int foodTimer;
	private AiMind mind;

	public AiPlayerEntity(EntityType<? extends AiPlayerEntity> type, Level level) {
		super(type, level);
		setPersistenceRequired();
		setCanPickUpLoot(true);
		getNavigation().setCanOpenDoors(true);
	}

	public static AttributeSupplier.Builder createAttributes() {
		return Mob.createMobAttributes()
				.add(Attributes.MAX_HEALTH, 20)
				.add(Attributes.MOVEMENT_SPEED, 0.3)
				.add(Attributes.ATTACK_DAMAGE, 1)
				.add(Attributes.ATTACK_SPEED, 4)
				.add(Attributes.FOLLOW_RANGE, 48)
				.add(Attributes.BLOCK_BREAK_SPEED, 1)
				.add(Attributes.LUCK, 0);
	}

	@Override
	protected void defineSynchedData(SynchedEntityData.Builder b) {
		super.defineSynchedData(b);
		b.define(USERNAME, "AI_Player");
		b.define(HERO, "");
		b.define(SLIM, false);
	}

	@Override
	protected void registerGoals() {
		goalSelector.addGoal(0, new FloatGoal(this));
		goalSelector.addGoal(1, new OpenDoorGoal(this, true));
	}

	public void bind(AiCharacterState state) {
		characterId = state.profile.id;
		state.entityUuid = getUUID().toString();
		entityData.set(USERNAME, state.profile.username);
		entityData.set(SLIM, state.profile.slimModel);
		entityData.set(HERO, state.profile.heroId == null ? "" : state.profile.heroId);
		setCustomName(Component.literal(state.profile.username));
		setCustomNameVisible(true);
	}

	public String characterId() { return characterId; }
	public String username() { return entityData.get(USERNAME); }
	public String heroId() { return entityData.get(HERO); }
	public boolean slim() { return entityData.get(SLIM); }
	public void setHero(String hero) { entityData.set(HERO, hero == null ? "" : hero); }

	public AiCharacterState state() {
		var u = MarvelRuntime.universeOrNull();
		return u == null ? null : u.state().characters.get(characterId);
	}

	public AiMind mind() {
		if (mind == null) mind = new AiMind(this);
		return mind;
	}

	@Override public boolean removeWhenFarAway(double d) { return false; }
	@Override public boolean canBeLeashed() { return false; }

	// ------------------------------------------------------------------ tick

	@Override
	protected void customServerAiStep(ServerLevel level) {
		super.customServerAiStep(level);
		AiCharacterState s = state();
		if (s == null) return;
		tickHunger(level);
		mind().tick(level, s);
	}

	private void tickHunger(ServerLevel level) {
		if (getDeltaMovement().horizontalDistanceSqr() > 0.001) exhaustion += isSprinting() ? 0.012f : 0.004f;
		if (exhaustion >= 4) {
			exhaustion -= 4;
			if (saturation > 0) saturation = Math.max(0, saturation - 1);
			else if (level.getDifficulty() != Difficulty.PEACEFUL) food = Math.max(0, food - 1);
		}
		if (++foodTimer >= 80) {
			foodTimer = 0;
			if (food >= 18 && getHealth() < getMaxHealth()) { heal(1); exhaustion += 6; }
			else if (food <= 0 && getHealth() > (level.getDifficulty() == Difficulty.HARD ? 0 : 1)) hurtServer(level, damageSources().starve(), 1);
		}
	}

	/** Eats the most nourishing food in the inventory. Returns true if something was eaten. */
	public boolean eatBest() {
		int best = -1; int bestValue = -1;
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			FoodProperties f = inventory.getItem(i).get(DataComponents.FOOD);
			if (f == null) continue;
			String id = inventory.getItem(i).getItem().toString();
			if (id.contains("rotten") || id.contains("spider_eye") || id.contains("poisonous")) continue;
			int v = f.nutrition() * 10 + (int) (f.saturation() * 10);
			if (v > bestValue) { bestValue = v; best = i; }
		}
		if (best < 0) return false;
		ItemStack stack = inventory.getItem(best);
		FoodProperties f = stack.get(DataComponents.FOOD);
		setItemInHand(InteractionHand.OFF_HAND, stack.copyWithCount(1));
		swingForAttack(InteractionHand.OFF_HAND);
		food = Math.min(20, food + f.nutrition());
		saturation = Math.min(food, saturation + f.saturation());
		stack.shrink(1);
		inventory.setChanged();
		playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT.value(), 0.6f, 1f);
		setItemInHand(InteractionHand.OFF_HAND, ItemStack.EMPTY);
		return true;
	}

	// ------------------------------------------------------------------ items

	@Override
	public boolean wantsToPickUp(ServerLevel level, ItemStack stack) { return inventory.canAddItem(stack); }

	@Override
	protected void pickUpItem(ServerLevel level, ItemEntity entity) {
		ItemStack stack = entity.getItem();
		int before = stack.getCount();
		ItemStack remainder = inventory.addItem(stack.copy());
		int taken = before - remainder.getCount();
		if (taken <= 0) return;
		onItemPickup(entity);
		take(entity, taken);
		stack.shrink(taken);
		if (stack.isEmpty()) entity.discard();
		mind().onPickup(stack.getItem(), taken);
	}

	/** Adds items to the inventory, dropping any overflow at the AI's feet (never deletes items). */
	public void give(ItemStack stack) {
		ItemStack rest = inventory.addItem(stack);
		if (!rest.isEmpty()) spawnAtLocation((ServerLevel) level(), rest);
	}

	public void awardXp(int points) { xpPoints += Math.max(0, points); }

	// ------------------------------------------------------------------ death

	@Override
	public void die(DamageSource source) {
		AiCharacterState s = state();
		if (s != null && MarvelRuntime.powerService().tryPreventDeath(this, s.powers)) return;
		super.die(source);
		if (s != null && level() instanceof ServerLevel sl) {
			s.alive = false;
			s.deaths++;
			String cause = source.getEntity() != null ? source.getEntity().getName().getString() : source.getMsgId();
			s.remember("Died to " + cause + " at " + blockPosition().toShortString());
			s.stat("deaths", 1);
			MarvelRuntime.universe().record("death", s.profile.username, s.profile.username + " died (" + cause + ")");
			MarvelRuntime.smp().onDeath(this, s, cause);
		}
	}

	@Override
	protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean killedByPlayer) {
		super.dropCustomDeathLoot(level, source, killedByPlayer);
		for (int i = 0; i < inventory.getContainerSize(); i++) {
			ItemStack s = inventory.removeItemNoUpdate(i);
			if (!s.isEmpty()) spawnAtLocation(level, s);
		}
		if (xpPoints > 0) ExperienceOrb.award(level, position(), Math.min(100, xpPoints));
	}

	// ------------------------------------------------------------------ persistence

	@Override
	protected void addAdditionalSaveData(ValueOutput out) {
		super.addAdditionalSaveData(out);
		out.putString("ZmfCharacter", characterId);
		out.putInt("ZmfFood", food);
		out.putFloat("ZmfSaturation", saturation);
		out.putInt("ZmfXp", xpPoints);
		inventory.storeAsItemList(out.list("ZmfInventory", ItemStack.CODEC));
	}

	@Override
	protected void readAdditionalSaveData(ValueInput in) {
		super.readAdditionalSaveData(in);
		characterId = in.getStringOr("ZmfCharacter", "");
		food = in.getIntOr("ZmfFood", 20);
		saturation = in.getFloatOr("ZmfSaturation", 5);
		xpPoints = in.getIntOr("ZmfXp", 0);
		inventory.fromItemList(in.listOrEmpty("ZmfInventory", ItemStack.CODEC));
		AiCharacterState s = state();
		if (s != null) bind(s);
	}
}
