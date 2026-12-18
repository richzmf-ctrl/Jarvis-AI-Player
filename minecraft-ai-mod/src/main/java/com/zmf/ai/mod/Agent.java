package com.zmf.ai.mod;

import com.zmf.ai.actiondna.PathSettings;
import com.zmf.ai.actiondna.Pos;
import com.zmf.ai.livingplayer.PlayerSnapshot;
import com.zmf.ai.mod.world.ClientWorldView;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Per-world execution context shared by all tasks: the player, the input controller and helpers. */
public final class Agent {
    public final Minecraft mc;
    public final Input input;
    public final ZmfRuntime rt;
    private ClientWorldView view;
    private ClientLevel viewLevel;

    public Agent(Minecraft mc, Input input, ZmfRuntime rt) { this.mc = mc; this.input = input; this.rt = rt; }

    public LocalPlayer player() { return mc.player; }
    public ClientLevel level() { return mc.level; }

    public ClientWorldView view() {
        if (viewLevel != mc.level || view == null) { view = new ClientWorldView(mc.level); viewLevel = mc.level; }
        return view;
    }
    /** Block state cache must be dropped when the world changes under us. */
    public void invalidateView() { view = null; }

    public static String id(ItemStack s) { return BuiltInRegistries.ITEM.getKey(s.getItem()).toString(); }
    public static String id(BlockState s) { return BuiltInRegistries.BLOCK.getKey(s.getBlock()).toString(); }
    public static String id(Entity e) { return net.minecraft.world.entity.EntityType.getKey(e.getType()).toString(); }

    public Pos feet() { BlockPos b = player().blockPosition(); return new Pos(b.getX(), b.getY(), b.getZ()); }
    public static BlockPos bp(Pos p) { return new BlockPos(p.x(), p.y(), p.z()); }
    public static Vec3 center(BlockPos p) { return Vec3.atCenterOf(p); }

    // ---------------------------------------------------------------- inventory

    public Map<String, Integer> inventory() {
        Map<String, Integer> m = new HashMap<>();
        Inventory inv = player().getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (!s.isEmpty()) m.merge(id(s), s.getCount(), Integer::sum);
        }
        return m;
    }

    public int count(String itemId) { return inventory().getOrDefault(itemId, 0); }

    /** Main-inventory index (0..35) of the best stack matching the filter, or -1. */
    public int findInventory(Predicate<ItemStack> filter) {
        Inventory inv = player().getInventory();
        for (int i = 0; i < 36; i++) if (!inv.getItem(i).isEmpty() && filter.test(inv.getItem(i))) return i;
        return -1;
    }

    /** Menu slot index of the player-inventory slot with the given container index, in the open menu. */
    public int menuSlotFor(AbstractContainerMenu menu, int invIndex) {
        for (Slot s : menu.slots) if (s.container == player().getInventory() && s.getContainerSlot() == invIndex) return s.index;
        return -1;
    }

    public void click(AbstractContainerMenu menu, int slot, int button, ContainerInput type) {
        mc.gameMode.handleContainerInput(menu.containerId, slot, button, type, player());
    }

    /** Puts a matching item in the selected hotbar slot. Returns false if none is carried. */
    public boolean holdItem(Predicate<ItemStack> filter) {
        Inventory inv = player().getInventory();
        if (!inv.getSelectedItem().isEmpty() && filter.test(inv.getSelectedItem())) return true;
        for (int i = 0; i < 9; i++) if (!inv.getItem(i).isEmpty() && filter.test(inv.getItem(i))) { inv.setSelectedSlot(i); return true; }
        int src = findInventory(filter);
        if (src < 0) return false;
        int hotbar = inv.getSelectedSlot();
        // Prefer an empty hotbar slot so the user's layout is disturbed as little as possible.
        for (int i = 0; i < 9; i++) if (inv.getItem(i).isEmpty()) { hotbar = i; break; }
        AbstractContainerMenu menu = player().inventoryMenu;
        click(menu, menuSlotFor(menu, src), hotbar, ContainerInput.SWAP);
        inv.setSelectedSlot(hotbar);
        return true;
    }

    public boolean holdItem(String itemId) { return holdItem(s -> id(s).equals(itemId)); }

    /** Holds the inventory tool that breaks the block fastest (or an empty hand / non-tool). */
    public void holdBestToolFor(BlockState state) {
        Inventory inv = player().getInventory();
        int best = -1; float bestSpeed = 1.0f;
        boolean needsCorrect = state.requiresCorrectToolForDrops();
        for (int i = 0; i < 36; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            float sp = s.getDestroySpeed(state);
            if (needsCorrect && !s.isCorrectToolForDrops(state)) continue;
            if (sp > bestSpeed) { bestSpeed = sp; best = i; }
        }
        if (best >= 0) { final int b = best; ItemStack want = inv.getItem(b); holdItem(s -> s == want); }
    }

    public boolean canHarvest(BlockState state) {
        if (!state.requiresCorrectToolForDrops()) return true;
        Inventory inv = player().getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).isCorrectToolForDrops(state)) return true;
        return false;
    }

    public int freeSlots() {
        int n = 0; Inventory inv = player().getInventory();
        for (int i = 0; i < 36; i++) if (inv.getItem(i).isEmpty()) n++;
        return n;
    }

    /** Count of cheap blocks the pathfinder may place to pillar or bridge. */
    public int scaffoldCount() {
        int n = 0;
        for (var e : inventory().entrySet()) if (isScaffold(e.getKey())) n += e.getValue();
        return n;
    }
    public static boolean isScaffold(String id) {
        return id.equals("minecraft:dirt") || id.equals("minecraft:cobblestone") || id.equals("minecraft:cobbled_deepslate")
                || id.equals("minecraft:netherrack") || id.equals("minecraft:andesite") || id.equals("minecraft:diorite")
                || id.equals("minecraft:granite") || id.equals("minecraft:tuff");
    }

    public PathSettings pathSettings() {
        PathSettings s = PathSettings.forComplexity(rt.effectiveSettings().pathComplexity);
        s.scaffoldBlocks = scaffoldCount();
        s.allowPillaring = s.scaffoldBlocks > 0;
        return s;
    }

    // ---------------------------------------------------------------- world scanning

    /** Nearest loaded block within radius matching the predicate (expanding shells, bounded work). */
    public BlockPos findBlock(Predicate<BlockState> match, int radius, int maxDy, Predicate<BlockPos> extra) {
        BlockPos origin = player().blockPosition();
        ClientLevel lvl = level();
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        BlockPos best = null; double bestD = Double.MAX_VALUE;
        for (int r = 0; r <= radius; r += 1) {
            if (best != null && r * r > bestD) break;
            for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != r) continue;
                int x = origin.getX() + dx, z = origin.getZ() + dz;
                if (!lvl.hasChunk(x >> 4, z >> 4)) continue;
                for (int dy = -maxDy; dy <= maxDy; dy++) {
                    int y = origin.getY() + dy;
                    if (y < lvl.getMinY() || y > lvl.getMaxY()) continue;
                    m.set(x, y, z);
                    BlockState st = lvl.getBlockState(m);
                    if (!st.isAir() && match.test(st)) {
                        double d = origin.distSqr(m);
                        if (d < bestD && (extra == null || extra.test(m.immutable()))) { bestD = d; best = m.immutable(); }
                    }
                }
            }
        }
        return best;
    }

    public BlockPos findBlockId(java.util.Set<String> ids, int radius) {
        return findBlock(st -> ids.contains(id(st)), radius, 12, null);
    }

    /** True if the block touches air or a liquid (i.e. it is visible without x-ray knowledge). */
    public boolean exposed(BlockPos p) {
        for (var d : net.minecraft.core.Direction.values()) {
            BlockState n = level().getBlockState(p.relative(d));
            if (n.isAir() || !n.getFluidState().isEmpty()) return true;
        }
        return false;
    }

    public <T extends Entity> List<T> entities(Class<T> type, double radius, Predicate<T> filter) {
        List<T> out = new ArrayList<>();
        Vec3 pos = player().position();
        for (Entity e : level().entitiesForRendering()) {
            if (e == player() || !type.isInstance(e) || !e.isAlive()) continue;
            if (e.position().distanceTo(pos) > radius) continue;
            T t = type.cast(e);
            if (filter == null || filter.test(t)) out.add(t);
        }
        out.sort((x, y) -> Double.compare(x.position().distanceTo(pos), y.position().distanceTo(pos)));
        return out;
    }

    /** Hostiles we failed to reach are ignored for a while, unless they actually hurt us. */
    private final java.util.Map<java.util.UUID, Long> ignoredUntil = new java.util.HashMap<>();

    public void ignoreHostile(LivingEntity e, int ticks) { ignoredUntil.put(e.getUUID(), level().getGameTime() + ticks); }

    public List<LivingEntity> hostiles(double radius) {
        long now = level().getGameTime();
        if (player().hurtTime > 0) ignoredUntil.clear();
        ignoredUntil.values().removeIf(t -> t < now);
        return entities(LivingEntity.class, radius, e -> e instanceof Enemy && !ignoredUntil.containsKey(e.getUUID()));
    }

    // ---------------------------------------------------------------- perception

    public PlayerSnapshot snapshot() {
        LocalPlayer p = player();
        PlayerSnapshot s = new PlayerSnapshot();
        s.x = p.getX(); s.y = p.getY(); s.z = p.getZ();
        s.dimension = level().dimension().identifier().toString();
        s.health = p.getHealth(); s.maxHealth = p.getMaxHealth();
        s.food = p.getFoodData().getFoodLevel(); s.saturation = p.getFoodData().getSaturationLevel();
        s.air = p.getAirSupply();
        s.night = level().isDarkOutside();
        s.raining = level().isRaining(); s.thundering = level().isThundering();
        s.lightLevel = level().getMaxLocalRawBrightness(p.blockPosition());
        List<LivingEntity> h = hostiles(24);
        s.hostilesNear = h.size();
        if (!h.isEmpty()) { s.nearestHostile = h.get(0).distanceTo(p); s.nearestHostileType = id(h.get(0)); }
        s.freeSlots = freeSlots();
        s.armorPoints = p.getArmorValue();
        s.inventory = inventory();
        Inventory inv = p.getInventory();
        double dmg = 1; int foodItems = 0; double lowest = 1.0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (st.isEmpty()) continue;
            var rec = rt.kb() == null ? null : rt.kb().item(id(st));
            if (rec != null) dmg = Math.max(dmg, rec.attr("attack_damage"));
            if (st.has(net.minecraft.core.component.DataComponents.FOOD)) foodItems += st.getCount();
            if (st.isDamageableItem() && st.getMaxDamage() > 0) lowest = Math.min(lowest, 1.0 - (double) st.getDamageValue() / st.getMaxDamage());
        }
        for (EquipmentSlot es : new EquipmentSlot[]{EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET}) {
            ItemStack st = p.getItemBySlot(es);
            if (st.isDamageableItem() && st.getMaxDamage() > 0) lowest = Math.min(lowest, 1.0 - (double) st.getDamageValue() / st.getMaxDamage());
        }
        s.weaponDamage = dmg; s.foodItems = foodItems; s.lowestDurabilityFraction = lowest;
        s.onFire = p.isOnFire(); s.inLava = p.isInLava(); s.inWater = p.isInWater();
        s.inShelter = !level().canSeeSky(p.blockPosition().above());
        s.gameTime = level().getGameTime();
        var mem = rt.memory();
        s.bedKnown = mem != null && mem.resources.containsKey("bed");
        return s;
    }
}
