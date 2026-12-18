package com.zmf.ai.marvel.power;

import com.mojang.math.Transformation;
import com.zmf.ai.marvel.MarvelData;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * SacrificeDNA V1 and ExperienceDNA V1: turning real items and real experience points into
 * Power Cores. Both run on the server thread in a single tick, validate first, then remove the
 * items / experience and credit the cores together, so a transaction either fully happens or
 * not at all. Duplicate requests (same nonce) are ignored.
 */
public final class Progression {
    public static final String FX_TAG = "zmf_fx";
    /** Per-session tag: leftover cinematic displays from an earlier session (crash, quit mid-cinematic) are removed on load. */
    public static final String SESSION_TAG = "zmf_fx_" + Long.toHexString(System.nanoTime());
    private static final int[] INV_SLOTS;
    static {
        List<Integer> s = new ArrayList<>();
        for (int i = 0; i < 36; i++) s.add(i);
        s.add(Inventory.SLOT_OFFHAND);
        INV_SLOTS = s.stream().mapToInt(Integer::intValue).toArray();
    }

    private final MarvelData data = MarvelData.get();

    public interface Scheduler { void later(ServerLevel l, int ticks, Runnable r); }
    private final Scheduler scheduler;

    public Progression(Scheduler scheduler) { this.scheduler = scheduler; }

    // ------------------------------------------------------------------ SacrificeDNA

    /** Power Cores for ONE item before the progression-mode multiplier. */
    public double valueOf(ItemStack stack) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
        Double v = data.sacrificeValues.get(id);
        if (v != null) return v;
        if (stack.is(ItemTags.LOGS)) return data.sacrificeValues.getOrDefault("#minecraft:logs", 0.5 / 32);
        // Unlisted (including modded) items: rarity and acquisition signals from the live registry.
        Rarity r = stack.getRarity();
        double base = switch (r) {
            case UNCOMMON -> data.sacrificeFallback.getOrDefault("uncommon", 0.25);
            case RARE -> data.sacrificeFallback.getOrDefault("rare", 2.0);
            case EPIC -> data.sacrificeFallback.getOrDefault("epic", 10.0);
            default -> data.sacrificeFallback.getOrDefault("common", 0.003);
        };
        if (r == Rarity.COMMON) {
            int max = stack.getMaxStackSize();
            if (max == 1) base *= 10;          // tools, armor, unique items took more work
            else if (max == 16) base *= 3;
            if (stack.isDamageableItem()) base *= 2;
            if (stack.has(DataComponents.ENCHANTMENTS) && !stack.getEnchantments().isEmpty()) base *= 4;
        }
        return base;
    }

    public static int countIn(ServerPlayer p, Item item) {
        int n = 0;
        for (int slot : INV_SLOTS) { ItemStack s = p.getInventory().getItem(slot); if (s.is(item)) n += s.getCount(); }
        return n;
    }

    /** Values of every distinct item the player carries (for the Sacrifice Chamber list). */
    public Map<String, double[]> quote(ServerPlayer p, PowerProfile prof) {
        Map<String, double[]> out = new LinkedHashMap<>();
        for (int slot : INV_SLOTS) {
            ItemStack s = p.getInventory().getItem(slot);
            if (s.isEmpty()) continue;
            String id = BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
            out.computeIfAbsent(id, k -> new double[]{0, valueOf(s) * prof.multiplier()})[0] += s.getCount();
        }
        return out;
    }

    public record Result(String error, double cores, int removed) {}

    public Result sacrifice(ServerPlayer p, PowerProfile prof, String itemId, int count, String nonce, boolean skipCinematic) {
        if (!prof.acceptNonce(nonce)) return new Result("Duplicate request ignored", 0, 0);
        Item item = BuiltInRegistries.ITEM.getOptional(Identifier.tryParse(itemId)).orElse(Items.AIR);
        if (item == Items.AIR) return new Result("Unknown item " + itemId, 0, 0);
        if (count <= 0) return new Result("Choose how many to sacrifice", 0, 0);
        int have = countIn(p, item);
        if (have < count) return new Result("You only have " + have, 0, 0);
        ItemStack sample = new ItemStack(item);
        for (int slot : INV_SLOTS) { ItemStack s = p.getInventory().getItem(slot); if (s.is(item)) { sample = s.copyWithCount(1); break; } }
        double cores = valueOf(sample) * count * prof.multiplier();
        // Remove exactly `count` items, then credit. Both happen in this server tick.
        int left = count;
        for (int slot : INV_SLOTS) {
            if (left == 0) break;
            ItemStack s = p.getInventory().getItem(slot);
            if (!s.is(item)) continue;
            int take = Math.min(left, s.getCount());
            p.getInventory().removeItem(slot, take);
            left -= take;
        }
        if (left != 0) return new Result("Inventory changed during the sacrifice", 0, count - left); // cannot happen on one thread
        p.getInventory().setChanged();
        prof.earn(p.level().getGameTime(), "sacrifice " + count + "x " + itemId, cores);
        cinematic(p, sample, count, cores, skipCinematic || prof.skipCinematics);
        return new Result(null, cores, count);
    }

    private void cinematic(ServerPlayer p, ItemStack shown, int count, double cores, boolean skip) {
        ServerLevel l = p.level();
        Vec3 look = p.getLookAngle();
        Vec3 altar = p.position().add(look.x * 2.2, 1.2, look.z * 2.2);
        String msg = String.format("+%s Power Cores (%dx %s)", fmt(cores), count, shown.getHoverName().getString());
        if (skip) {
            Fx.burst(l, ParticleTypes.END_ROD, altar, 12, 0.3, 0.05);
            Fx.sound(l, altar, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§a" + msg), true);
            return;
        }
        Display.ItemDisplay d = net.minecraft.world.entity.EntityTypes.ITEM_DISPLAY.create(l, EntitySpawnReason.TRIGGERED);
        if (d != null) {
            d.setItemStack(shown.copyWithCount(1));
            d.setItemTransform(ItemDisplayContext.GROUND);
            d.setBillboardConstraints(Display.BillboardConstraints.VERTICAL);
            d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(1.6f, 1.6f, 1.6f), new Quaternionf()));
            d.setGlowColorOverride(0xFFD84A);
            d.setPosRotInterpolationDuration(2);
            d.addTag(FX_TAG);
            d.addTag(SESSION_TAG);
            d.snapTo(altar.x, altar.y, altar.z);
            l.addFreshEntity(d);
        }
        // 1-2. Items float above the altar, wrapped in luminous energy.
        Fx.ring(l, Fx.dust(0xFFD84A, 1.2f), altar.add(0, -0.9, 0), 1.0, 24);
        Fx.sound(l, altar, SoundEvents.AMETHYST_BLOCK_RESONATE, 1.0f, 0.8f);
        for (int i = 0; i < 30; i += 2) {
            int k = i;
            scheduler.later(l, i, () -> {
                if (d != null && d.isAlive()) d.snapTo(altar.x, altar.y + k * 0.03, altar.z);
                Fx.spiral(l, Fx.dust(0xFFE9A0, 0.9f), altar.add(0, -0.6, 0), 0.7, 1.6, 1, 10, k * 0.5);
            });
        }
        // 3. Dissolve into particles.
        scheduler.later(l, 30, () -> {
            if (d != null) d.discard();
            Vec3 c = altar.add(0, 0.9, 0);
            Fx.burst(l, Fx.dust(0xFFD84A, 1.5f), c, 40, 0.5, 0.05);
            Fx.burst(l, ParticleTypes.ENCHANT, c, 40, 0.6, 0.5);
            Fx.sound(l, c, SoundEvents.AMETHYST_BLOCK_CHIME, 1.0f, 1.4f);
        });
        // 4. Particles combine into a glowing Power Core.
        for (int i = 32; i < 46; i += 2) {
            int k = i;
            scheduler.later(l, i, () -> {
                Vec3 c = altar.add(0, 0.9, 0);
                double r = 1.4 * (46 - k) / 14.0;
                Fx.ring(l, Fx.dust(0x3BFF7A, 1.0f), c, r, 16);
            });
        }
        // 5-7. Core forms, spatial sound, amount shown; cores were credited in the same tick as the removal.
        scheduler.later(l, 46, () -> {
            Vec3 c = altar.add(0, 0.9, 0);
            Fx.burst(l, Fx.dust(0x3BFF7A, 2.5f), c, 30, 0.15, 0);
            Fx.burst(l, ParticleTypes.END_ROD, c, 30, 0.1, 0.25);
            Fx.sound(l, c, SoundEvents.BEACON_ACTIVATE, 1.0f, 1.3f);
            Fx.sound(l, c, SoundEvents.PLAYER_LEVELUP, 0.6f, 1.5f);
            p.sendSystemMessage(net.minecraft.network.chat.Component.literal("§a" + msg), true);
        });
    }

    public static String fmt(double v) { return v >= 10 || v == Math.rint(v) ? String.format("%.1f", v) : String.format("%.3f", v); }

    // ------------------------------------------------------------------ ExperienceDNA

    /** Total experience points the player currently holds (levels + progress), as Minecraft computes them. */
    public static int points(ServerPlayer p) {
        int lvl = p.experienceLevel;
        long base;
        if (lvl <= 16) base = (long) lvl * lvl + 6L * lvl;
        else if (lvl <= 31) base = (long) (2.5 * lvl * lvl - 40.5 * lvl + 360);
        else base = (long) (4.5 * lvl * lvl - 162.5 * lvl + 2220);
        return (int) Math.min(Integer.MAX_VALUE, base + Math.round(p.experienceProgress * p.getXpNeededForNextLevel()));
    }

    /** Default rate: 100 XP points = 5 Power Cores, times the progression-mode multiplier. */
    public static double coresForXp(int points, PowerProfile prof) { return points / 100.0 * 5.0 * prof.multiplier(); }

    public record XpResult(String error, int points, double cores) {}

    /** amount = -1 converts everything above the reserve. */
    public XpResult convertXp(ServerPlayer p, PowerProfile prof, int amount, String nonce, String source) {
        if (!prof.acceptNonce(nonce)) return new XpResult("Duplicate request ignored", 0, 0);
        int have = points(p);
        int usable = Math.max(0, have - Math.max(0, prof.xpReserve));
        int n = amount < 0 ? usable : Math.min(amount, usable);
        if (n <= 0) return new XpResult(have <= prof.xpReserve ? "Not enough XP above your reserve of " + prof.xpReserve : "Choose an amount", 0, 0);
        p.giveExperiencePoints(-n);
        int after = points(p);
        int removed = have - after;
        if (removed <= 0) return new XpResult("Experience could not be deducted", 0, 0);
        double cores = coresForXp(removed, prof);
        prof.earn(p.level().getGameTime(), source + " " + removed + " XP", cores);
        ServerLevel l = p.level();
        Vec3 c = p.position().add(0, 1, 0);
        Fx.spiral(l, Fx.dust(0x7CFF4F, 1.0f), p.position(), 0.8, 2.2, 2, 30, 0);
        Fx.burst(l, ParticleTypes.END_ROD, c, 10, 0.3, 0.05);
        Fx.sound(l, c, SoundEvents.EXPERIENCE_ORB_PICKUP, 0.8f, 0.7f);
        return new XpResult(null, removed, cores);
    }
}
