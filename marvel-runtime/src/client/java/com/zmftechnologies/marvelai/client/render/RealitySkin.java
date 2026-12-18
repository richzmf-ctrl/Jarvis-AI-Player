package com.zmftechnologies.marvelai.client.render;

import com.zmftechnologies.marvelai.MarvelRuntime;
import com.zmftechnologies.marvelai.client.ClientState;
import com.zmftechnologies.marvelai.engines.data.HeroPreset;
import net.minecraft.client.Minecraft;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;

import java.util.*;

/**
 * ZMF RealitySKIN V1 — detects the armor tier actually worn (including mixed-material sets), maps it to
 * the selected hero's suit progression, and drives client-side suit visuals (emissive eye glow, arc
 * reactor / energy core glow, energy-coloured aura). Cosmetic only: never changes armor protection.
 *
 * Custom 3D suit meshes are not part of V0.1.1; suits are presented with these emissive effects over
 * the vanilla armor models (see COMPATIBILITY.md).
 */
public final class RealitySkin {
	private RealitySkin() {}

	private static final List<String> TIERS = List.of("leather", "copper", "chainmail", "iron", "golden", "diamond", "netherite");

	/** Dominant armor material by piece count (ties go to the higher tier). Null if no armor. */
	public static String dominantMaterial(LivingEntity e) {
		Map<String, Integer> count = new HashMap<>();
		for (EquipmentSlot slot : List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET)) {
			ItemStack s = e.getItemBySlot(slot);
			if (s.isEmpty()) continue;
			String id = s.getItem().toString();
			for (String t : TIERS) if (id.contains(t)) count.merge(t, 1, Integer::sum);
		}
		return count.entrySet().stream().max(Comparator.<Map.Entry<String, Integer>>comparingInt(Map.Entry::getValue)
				.thenComparingInt(en -> TIERS.indexOf(en.getKey()))).map(Map.Entry::getKey).orElse(null);
	}

	public static int tier(String material) { return material == null ? 0 : TIERS.indexOf(material) + 1; }

	public static String suitName(String heroId, LivingEntity e) {
		String mat = dominantMaterial(e);
		Optional<HeroPreset> h = MarvelRuntime.presets().hero(heroId);
		if (h.isEmpty()) return mat == null ? "" : "Tier " + tier(mat) + " armor";
		if (mat == null) return h.get().name() + " (civilian)";
		return h.get().suitFor(mat.equals("golden") ? "gold" : mat);
	}

	/** Emits the hero's emissive suit effects around the local player each client tick. */
	public static void tick(Minecraft mc) {
		if (mc.player == null || mc.level == null || mc.options.getCameraType().isFirstPerson() && mc.player.tickCount % 2 == 0) return;
		String hero = ClientState.str("hero");
		if (hero.isEmpty() || mc.player.isInvisible()) return;
		HeroPreset h = MarvelRuntime.presets().hero(hero).orElse(null);
		if (h == null) return;
		int tier = tier(dominantMaterial(mc.player));
		if (tier == 0 || mc.player.tickCount % 4 != 0) return;
		Vec3 look = mc.player.getLookAngle();
		Vec3 eyes = mc.player.getEyePosition().add(look.scale(0.32));
		Vec3 chest = mc.player.position().add(0, mc.player.getBbHeight() * 0.68, 0).add(look.multiply(0.35, 0, 0.35));
		int energy = h.energyColorRgb();
		switch (hero) {
			case "god_emperor_doom" -> particle(mc, eyes, 0x39FF6A, 0.45f);                     // green glowing eyes
			case "iron_man", "war_machine" -> particle(mc, chest, 0xBFF4FF, 0.6f);                // arc reactor
			case "thor" -> particle(mc, chest, 0x9AD7FF, 0.4f);
			case "hulk" -> particle(mc, eyes, 0x7CFF4F, 0.4f);
			default -> particle(mc, chest, energy, 0.35f);
		}
		if (tier >= 6 && mc.player.tickCount % 8 == 0) {                                         // diamond/netherite suits radiate an aura
			double a = mc.player.tickCount * 0.2;
			particle(mc, mc.player.position().add(Math.cos(a) * 0.6, 0.2 + (mc.player.tickCount % 20) / 12.0, Math.sin(a) * 0.6), energy, 0.7f);
		}
	}

	private static void particle(Minecraft mc, Vec3 at, int rgb, float size) {
		mc.level.addParticle(new DustParticleOptions(rgb, size), at.x, at.y, at.z, 0, 0, 0);
	}
}
