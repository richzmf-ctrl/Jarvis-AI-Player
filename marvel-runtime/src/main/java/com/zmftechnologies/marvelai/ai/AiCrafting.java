package com.zmftechnologies.marvelai.ai;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.util.*;
import java.util.function.Predicate;

/**
 * ZMF ItemDNA crafting for AI players: vanilla-equivalent recipes executed against the AI's real
 * inventory (ingredients are consumed, results are added). 3x3 recipes require a crafting table in the
 * world next to the AI; the mind handles placing one.
 */
public final class AiCrafting {
	public record Ing(Predicate<ItemStack> match, int count, String label) {}
	public record Recipe(String id, List<Ing> inputs, Item output, int outCount, boolean needsTable) {}

	static Ing item(Item i, int n) { return new Ing(s -> s.is(i), n, BuiltInRegistries.ITEM.getKey(i).getPath()); }
	static Ing tag(TagKey<Item> t, int n) { return new Ing(s -> s.is(t), n, t.location().getPath()); }

	private static final List<Recipe> RECIPES = new ArrayList<>();
	private static void r(String id, Item out, int n, boolean table, Ing... in) { RECIPES.add(new Recipe(id, List.of(in), out, n, table)); }

	static {
		r("sticks", Items.STICK, 4, false, tag(ItemTags.PLANKS, 2));
		r("crafting_table", Items.CRAFTING_TABLE, 1, false, tag(ItemTags.PLANKS, 4));
		r("wooden_pickaxe", Items.WOODEN_PICKAXE, 1, true, tag(ItemTags.PLANKS, 3), item(Items.STICK, 2));
		r("wooden_sword", Items.WOODEN_SWORD, 1, true, tag(ItemTags.PLANKS, 2), item(Items.STICK, 1));
		r("wooden_axe", Items.WOODEN_AXE, 1, true, tag(ItemTags.PLANKS, 3), item(Items.STICK, 2));
		r("stone_pickaxe", Items.STONE_PICKAXE, 1, true, tag(ItemTags.STONE_TOOL_MATERIALS, 3), item(Items.STICK, 2));
		r("stone_sword", Items.STONE_SWORD, 1, true, tag(ItemTags.STONE_TOOL_MATERIALS, 2), item(Items.STICK, 1));
		r("stone_axe", Items.STONE_AXE, 1, true, tag(ItemTags.STONE_TOOL_MATERIALS, 3), item(Items.STICK, 2));
		r("stone_shovel", Items.STONE_SHOVEL, 1, true, tag(ItemTags.STONE_TOOL_MATERIALS, 1), item(Items.STICK, 2));
		r("furnace", Items.FURNACE, 1, true, tag(ItemTags.STONE_CRAFTING_MATERIALS, 8));
		r("torch", Items.TORCH, 4, false, tag(ItemTags.COALS, 1), item(Items.STICK, 1));
		r("chest", Items.CHEST, 1, true, tag(ItemTags.PLANKS, 8));
		r("iron_pickaxe", Items.IRON_PICKAXE, 1, true, item(Items.IRON_INGOT, 3), item(Items.STICK, 2));
		r("iron_sword", Items.IRON_SWORD, 1, true, item(Items.IRON_INGOT, 2), item(Items.STICK, 1));
		r("shield", Items.SHIELD, 1, true, tag(ItemTags.PLANKS, 6), item(Items.IRON_INGOT, 1));
		r("iron_chestplate", Items.IRON_CHESTPLATE, 1, true, item(Items.IRON_INGOT, 8));
		r("iron_helmet", Items.IRON_HELMET, 1, true, item(Items.IRON_INGOT, 5));
		r("iron_leggings", Items.IRON_LEGGINGS, 1, true, item(Items.IRON_INGOT, 7));
		r("iron_boots", Items.IRON_BOOTS, 1, true, item(Items.IRON_INGOT, 4));
		r("bucket", Items.BUCKET, 1, true, item(Items.IRON_INGOT, 3));
		r("diamond_pickaxe", Items.DIAMOND_PICKAXE, 1, true, item(Items.DIAMOND, 3), item(Items.STICK, 2));
		r("diamond_sword", Items.DIAMOND_SWORD, 1, true, item(Items.DIAMOND, 2), item(Items.STICK, 1));
		r("diamond_chestplate", Items.DIAMOND_CHESTPLATE, 1, true, item(Items.DIAMOND, 8));
		r("diamond_helmet", Items.DIAMOND_HELMET, 1, true, item(Items.DIAMOND, 5));
		r("diamond_leggings", Items.DIAMOND_LEGGINGS, 1, true, item(Items.DIAMOND, 7));
		r("diamond_boots", Items.DIAMOND_BOOTS, 1, true, item(Items.DIAMOND, 4));
		r("bread", Items.BREAD, 1, true, item(Items.WHEAT, 3));
		r("glass_pane", Items.GLASS_PANE, 16, true, item(Items.GLASS, 6));
	}

	public static Optional<Recipe> get(String id) { return RECIPES.stream().filter(r -> r.id().equals(id)).findFirst(); }

	public static int count(SimpleContainer inv, Predicate<ItemStack> p) {
		int n = 0;
		for (int i = 0; i < inv.getContainerSize(); i++) if (p.test(inv.getItem(i))) n += inv.getItem(i).getCount();
		return n;
	}

	public static boolean has(SimpleContainer inv, Item item) { return count(inv, s -> s.is(item)) > 0; }

	public static boolean canCraft(SimpleContainer inv, Recipe r) {
		for (Ing i : r.inputs()) if (count(inv, i.match()) < i.count()) return false;
		return true;
	}

	/** Consumes ingredients and produces the result. Returns false (no change) if ingredients are missing. */
	public static boolean craft(AiPlayerEntity ai, Recipe r) {
		SimpleContainer inv = ai.inventory;
		if (!canCraft(inv, r)) return false;
		for (Ing ing : r.inputs()) {
			int need = ing.count();
			for (int i = 0; i < inv.getContainerSize() && need > 0; i++) {
				ItemStack s = inv.getItem(i);
				if (!ing.match().test(s)) continue;
				int take = Math.min(need, s.getCount());
				s.shrink(take);
				need -= take;
			}
		}
		inv.setChanged();
		ai.give(new ItemStack(r.output(), r.outCount()));
		return true;
	}

	/** Converts every log into the matching planks (vanilla 1 log -> 4 planks). Returns planks made. */
	public static int logsToPlanks(AiPlayerEntity ai, int maxLogs) {
		int made = 0;
		SimpleContainer inv = ai.inventory;
		for (int i = 0; i < inv.getContainerSize() && maxLogs > 0; i++) {
			ItemStack s = inv.getItem(i);
			if (!s.is(ItemTags.LOGS)) continue;
			Identifier id = BuiltInRegistries.ITEM.getKey(s.getItem());
			String wood = id.getPath().replace("stripped_", "").replace("_log", "").replace("_wood", "").replace("_stem", "").replace("_hyphae", "");
			Item planks = BuiltInRegistries.ITEM.getValue(Identifier.fromNamespaceAndPath(id.getNamespace(), wood + "_planks"));
			if (planks == Items.AIR) planks = Items.OAK_PLANKS;
			int n = Math.min(maxLogs, s.getCount());
			s.shrink(n);
			maxLogs -= n;
			made += n * 4;
			ai.give(new ItemStack(planks, n * 4));
		}
		inv.setChanged();
		return made;
	}

	/** Best upgrade the AI should craft next given its inventory, or empty. Ordered by priority. */
	public static List<String> wishlist(AiPlayerEntity ai) {
		SimpleContainer inv = ai.inventory;
		List<String> w = new ArrayList<>();
		int tier = AiInventory.toolTier(inv);
		if (tier < 1) w.add("wooden_pickaxe");
		if (tier < 2) w.add("stone_pickaxe");
		if (tier < 3) w.add("iron_pickaxe");
		if (tier < 4) w.add("diamond_pickaxe");
		if (AiInventory.weaponTier(inv) < 2) w.add("stone_sword");
		if (AiInventory.weaponTier(inv) < 3) w.add("iron_sword");
		if (AiInventory.weaponTier(inv) < 4) w.add("diamond_sword");
		if (!has(inv, Items.FURNACE)) w.add("furnace");
		for (String a : List.of("iron_chestplate", "iron_leggings", "iron_helmet", "iron_boots", "diamond_chestplate", "diamond_leggings", "diamond_helmet", "diamond_boots"))
			if (!AiInventory.hasArmorAtLeast(ai, a)) w.add(a);
		if (count(inv, s -> s.is(Items.TORCH)) < 8) w.add("torch");
		if (!has(inv, Items.STONE_AXE) && !has(inv, Items.IRON_AXE) && tier >= 1) w.add("stone_axe");
		if (count(inv, s -> s.is(Items.WHEAT)) >= 3) w.add("bread");
		return w;
	}
}
