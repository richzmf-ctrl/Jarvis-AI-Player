package com.zmftechnologies.marvelai.ai;

import net.minecraft.core.component.DataComponents;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.*;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.level.block.state.BlockState;

import java.util.function.Predicate;

/** Inventory analysis and equipment management for AI players (ZMF ItemDNA V2). */
public final class AiInventory {
	private AiInventory() {}

	static int tierOf(ItemStack s) {
		String p = s.getItem().toString();
		if (p.contains("netherite")) return 5;
		if (p.contains("diamond")) return 4;
		if (p.contains("iron")) return 3;
		if (p.contains("stone") || p.contains("copper")) return 2;
		if (p.contains("wooden") || p.contains("golden")) return 1;
		return 0;
	}

	public static int toolTier(SimpleContainer inv) { return best(inv, s -> s.is(ItemTags.PICKAXES)); }
	public static int weaponTier(SimpleContainer inv) { return best(inv, s -> s.is(ItemTags.SWORDS)); }

	static int best(SimpleContainer inv, Predicate<ItemStack> p) {
		int t = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) if (p.test(inv.getItem(i))) t = Math.max(t, tierOf(inv.getItem(i)));
		return t;
	}

	public static boolean hasArmorAtLeast(AiPlayerEntity ai, String recipeId) {
		String material = recipeId.substring(0, recipeId.indexOf('_'));
		String piece = recipeId.substring(recipeId.indexOf('_') + 1);
		int wanted = material.equals("diamond") ? 4 : 3;
		for (EquipmentSlot slot : EquipmentSlot.values()) {
			ItemStack worn = ai.getItemBySlot(slot);
			if (worn.getItem().toString().endsWith(piece) && tierOf(worn) >= wanted) return true;
		}
		for (int i = 0; i < ai.inventory.getContainerSize(); i++) {
			ItemStack s = ai.inventory.getItem(i);
			if (s.getItem().toString().endsWith(piece) && tierOf(s) >= wanted) return true;
		}
		return false;
	}

	/** Moves the best tool for {@code state} (or best weapon if null) into the main hand. */
	public static void holdBestFor(AiPlayerEntity ai, BlockState state) {
		SimpleContainer inv = ai.inventory;
		int bestSlot = -1;
		float bestScore = state == null ? 0 : 1.0f;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			if (s.isEmpty()) continue;
			float score = state == null ? (s.is(ItemTags.SWORDS) ? 10 + tierOf(s) : s.is(ItemTags.AXES) ? 5 + tierOf(s) : 0)
					: s.getDestroySpeed(state) + (s.isCorrectToolForDrops(state) ? 100 : 0);
			if (score > bestScore) { bestScore = score; bestSlot = i; }
		}
		ItemStack inHand = ai.getMainHandItem();
		if (bestSlot < 0) {
			if (!inHand.isEmpty() && state != null) { ai.give(inHand.copy()); ai.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY); }
			return;
		}
		ItemStack chosen = inv.removeItemNoUpdate(bestSlot);
		if (!inHand.isEmpty()) inv.setItem(bestSlot, inHand.copy());
		ai.setItemSlot(EquipmentSlot.MAINHAND, chosen);
	}

	/** Equips the best armor pieces carried in the inventory (keeps the old pieces). */
	public static void equipArmor(AiPlayerEntity ai) {
		SimpleContainer inv = ai.inventory;
		for (int i = 0; i < inv.getContainerSize(); i++) {
			ItemStack s = inv.getItem(i);
			Equippable eq = s.get(DataComponents.EQUIPPABLE);
			if (eq == null || !eq.slot().isArmor()) continue;
			ItemStack worn = ai.getItemBySlot(eq.slot());
			if (worn.isEmpty() || protection(s) > protection(worn)) {
				inv.setItem(i, worn.copy());
				ai.setItemSlot(eq.slot(), s.copy());
				ai.setDropChance(eq.slot(), 1.0f);
			}
		}
	}

	static double protection(ItemStack s) { return tierOf(s) + (s.getItem().toString().contains("leather") ? 0.5 : 0); }

	public static int count(SimpleContainer inv, Predicate<ItemStack> p) { return AiCrafting.count(inv, p); }
}
