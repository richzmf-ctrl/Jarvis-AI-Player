package com.zmf.ai.marvel.smp;

import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * A player-like AI character living on the integrated server. It is a real entity with its own
 * inventory, hunger, health and experience. It obeys normal world rules: it mines blocks with the
 * tools it carries, crafts only from what it holds and eats only real food. Its personality,
 * memories and relationships live in {@link CharacterProfile}. The entity stores only the
 * character id plus the physical state (inventory, hunger, XP).
 */
public class AiPlayerEntity extends PathfinderMob {
    public static final EntityDataAccessor<String> CHARACTER = SynchedEntityData.defineId(AiPlayerEntity.class, EntityDataSerializers.STRING);
    public static final EntityDataAccessor<String> SKIN = SynchedEntityData.defineId(AiPlayerEntity.class, EntityDataSerializers.STRING);
    public static final EntityDataAccessor<String> ACTIVITY = SynchedEntityData.defineId(AiPlayerEntity.class, EntityDataSerializers.STRING);

    public final SimpleContainer inventory = new SimpleContainer(36);
    public int food = 20;
    public float saturation = 5f;
    private int foodTimer, exhaustion;
    public int xp;
    /** Set by the brain while working so hunger drains a little faster, like a player sprinting/mining. */
    public boolean working;
    private AiBrain brain;

    public AiPlayerEntity(EntityType<? extends AiPlayerEntity> type, Level level) {
        super(type, level);
        setPersistenceRequired();
        setCanPickUpLoot(false); // pickups go to the real inventory, handled below
        for (EquipmentSlot s : EquipmentSlot.values()) setDropChance(s, 1.0f);
    }

    public static AttributeSupplier.Builder attributes() {
        return PathfinderMob.createMobAttributes()
                .add(Attributes.MAX_HEALTH, 20.0)
                .add(Attributes.MOVEMENT_SPEED, 0.32)
                .add(Attributes.ATTACK_DAMAGE, 1.0)
                .add(Attributes.FOLLOW_RANGE, 48.0)
                .add(Attributes.STEP_HEIGHT, 0.6);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder b) {
        super.defineSynchedData(b);
        b.define(CHARACTER, "");
        b.define(SKIN, "steve");
        b.define(ACTIVITY, "");
    }

    public String characterId() { return entityData.get(CHARACTER); }
    public String skin() { return entityData.get(SKIN); }
    public String activity() { return entityData.get(ACTIVITY); }
    public void setActivity(String a) { if (!a.equals(activity())) entityData.set(ACTIVITY, a); }

    public void bind(CharacterProfile c) {
        entityData.set(CHARACTER, c.id);
        entityData.set(SKIN, c.skin == null ? "steve" : c.skin);
        setCustomName(Component.literal(c.displayName()));
        setCustomNameVisible(true);
    }

    public AiBrain brain() { return brain; }

    @Override
    public boolean removeWhenFarAway(double d) { return false; }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (brain == null) {
            CharacterProfile c = SmpManager.get().character(characterId());
            if (c == null) return; // unbound (e.g. its character file was deleted) - stays idle, never invents a personality
            brain = new AiBrain(this, c);
        }
        brain.tick(level);
        if (tickCount % 20 == 0) keepAreaLoaded(level);
        pickUpNearby(level);
        hunger(level);
    }

    /**
     * Like a real SMP player, an AI player keeps the chunks around it loaded and simulated while it lives
     * (a short ticket, refreshed every second, that expires by itself when the character dies or is dismissed).
     */
    private void keepAreaLoaded(ServerLevel level) {
        level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.ENDER_PEARL, chunkPosition(), 2);
        CharacterProfile c = SmpManager.get().character(characterId());
        if (c != null) {
            c.lastPos = new int[]{blockPosition().getX(), blockPosition().getY(), blockPosition().getZ()};
            c.lastDim = level.dimension().identifier().toString();
        }
    }

    private void pickUpNearby(ServerLevel level) {
        if (tickCount % 5 != 0) return;
        for (ItemEntity ie : level.getEntitiesOfClass(ItemEntity.class, getBoundingBox().inflate(1.5, 0.5, 1.5))) {
            if (!ie.isAlive() || ie.hasPickUpDelay()) continue;
            ItemStack st = ie.getItem();
            int before = st.getCount();
            ItemStack rest = inventory.addItem(st.copy());
            if (rest.getCount() == before) continue;
            take(ie, before - rest.getCount());
            if (rest.isEmpty()) ie.discard(); else ie.setItem(rest);
        }
    }

    /** Simplified player food model: work drains food, full food heals, empty food hurts. */
    private void hunger(ServerLevel level) {
        exhaustion += working ? 2 : 1;
        if (exhaustion >= 900) {
            exhaustion = 0;
            if (saturation > 0) saturation = Math.max(0, saturation - 1); else food = Math.max(0, food - 1);
        }
        if (++foodTimer >= 80) {
            foodTimer = 0;
            if (food >= 18 && getHealth() < getMaxHealth()) { heal(1); exhaustion += 120; }
            else if (food == 0 && getHealth() > 1) hurtServer(level, damageSources().starve(), 1);
        }
    }

    /** Eats one real food item from the inventory. Returns the item name or null if there is none. */
    public String eatBest() {
        int best = -1, bestN = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.getItem(i);
            FoodProperties f = s.get(DataComponents.FOOD);
            if (f == null) continue;
            String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(s.getItem()).getPath();
            int n = f.nutrition() - (id.equals("chicken") || id.equals("rotten_flesh") || id.equals("spider_eye") || id.equals("pufferfish") ? 4 : 0);
            if (n > bestN) { bestN = n; best = i; }
        }
        if (best < 0) return null;
        ItemStack s = inventory.getItem(best);
        FoodProperties f = s.get(DataComponents.FOOD);
        String name = s.getHoverName().getString();
        food = Math.min(20, food + f.nutrition());
        saturation = Math.min(food, saturation + f.saturation());
        inventory.removeItem(best, 1);
        playSound(net.minecraft.sounds.SoundEvents.GENERIC_EAT.value(), 0.6f, 1.0f);
        return name;
    }

    public int count(java.util.function.Predicate<ItemStack> p) {
        int n = 0;
        for (int i = 0; i < inventory.getContainerSize(); i++) { ItemStack s = inventory.getItem(i); if (!s.isEmpty() && p.test(s)) n += s.getCount(); }
        return n;
    }

    /** Removes up to n matching items; returns how many were removed. */
    public int remove(java.util.function.Predicate<ItemStack> p, int n) {
        int left = n;
        for (int i = 0; i < inventory.getContainerSize() && left > 0; i++) {
            ItemStack s = inventory.getItem(i);
            if (s.isEmpty() || !p.test(s)) continue;
            int k = Math.min(left, s.getCount());
            inventory.removeItem(i, k);
            left -= k;
        }
        return n - left;
    }

    @Override
    public void die(DamageSource src) {
        if (level() instanceof ServerLevel sl && brain != null) brain.onDeath(sl, src);
        super.die(src);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource src, boolean recent) {
        super.dropCustomDeathLoot(level, src, recent);
        for (int i = 0; i < inventory.getContainerSize(); i++) {
            ItemStack s = inventory.removeItemNoUpdate(i);
            if (!s.isEmpty()) spawnAtLocation(level, s);
        }
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource src, float amount) {
        boolean r = super.hurtServer(level, src, amount);
        if (r && brain != null) brain.onHurt(level, src);
        return r;
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput out) {
        super.addAdditionalSaveData(out);
        out.putString("zmf_character", characterId());
        out.putString("zmf_skin", skin());
        out.putInt("zmf_food", food);
        out.putFloat("zmf_saturation", saturation);
        out.putInt("zmf_xp", xp);
        inventory.storeAsItemList(out.list("zmf_inventory", ItemStack.CODEC));
    }

    @Override
    protected void readAdditionalSaveData(ValueInput in) {
        super.readAdditionalSaveData(in);
        entityData.set(CHARACTER, in.getStringOr("zmf_character", ""));
        entityData.set(SKIN, in.getStringOr("zmf_skin", "steve"));
        food = in.getIntOr("zmf_food", 20);
        saturation = in.read("zmf_saturation", com.mojang.serialization.Codec.FLOAT).orElse(5f);
        xp = in.getIntOr("zmf_xp", 0);
        inventory.fromItemList(in.listOrEmpty("zmf_inventory", ItemStack.CODEC));
    }
}
