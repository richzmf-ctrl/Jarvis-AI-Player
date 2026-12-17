package com.zmf.ai.mod.world;

import com.zmf.ai.itemdna.EnchantmentRecord;
import com.zmf.ai.itemdna.EquipSlot;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.itemdna.RecipeKind;
import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.itemdna.SpecialRecipes;
import com.zmf.ai.moddna.ModInfo;
import com.zmf.ai.moddna.ModSet;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import net.minecraft.client.Minecraft;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.AbstractCookingRecipe;
import net.minecraft.world.item.crafting.BlastingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.SmithingTransformRecipe;
import net.minecraft.world.item.crafting.SmokingRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplay;
import net.minecraft.world.item.crafting.display.RecipeDisplayEntry;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;
import net.minecraft.world.item.crafting.display.SlotDisplayContext;
import net.minecraft.world.level.Level;

import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * ItemDNA live adapter: builds the knowledge base from the game's own item registry (every
 * installed mod's items included) and from the recipes the game actually has loaded. Nothing
 * here is a hardcoded item list; the bundled gather rules only describe how vanilla raw
 * materials are obtained in the world.
 */
public final class KnowledgeBuilder {
    /** Live recipe objects, so the crafting executor can lay out shaped patterns exactly. */
    public final Map<String, Recipe<?>> liveRecipes = new HashMap<>();
    /** Recipe-book display ids (used on servers, where only the recipe book is visible). */
    public final Map<String, RecipeDisplayId> displayIds = new HashMap<>();
    public final Map<String, ModInfo> modsByNamespace = new HashMap<>();
    public String recipeSource = "none";

    public ItemKnowledgeBase build(Minecraft mc) {
        ItemKnowledgeBase kb = new ItemKnowledgeBase();
        collectMods();
        for (Item item : BuiltInRegistries.ITEM) {
            Identifier key = BuiltInRegistries.ITEM.getKey(item);
            if (key == null || key.getPath().equals("air")) continue;
            kb.addItem(describe(item, key));
        }
        Level level = mc.level;
        if (mc.getSingleplayerServer() != null) {
            for (RecipeHolder<?> h : mc.getSingleplayerServer().getRecipeManager().getRecipes()) {
                RecipeRecord r = convert(h.id().identifier().toString(), h.value(), level);
                if (r != null) { kb.addRecipe(r); liveRecipes.put(r.id, h.value()); }
            }
            recipeSource = "integrated server recipe manager";
        } else if (mc.player != null) {
            int n = 0;
            for (var col : mc.player.getRecipeBook().getCollections()) {
                for (RecipeDisplayEntry e : col.getRecipes()) {
                    RecipeRecord r = convertDisplay(e, level);
                    if (r != null) { kb.addRecipe(r); displayIds.put(r.id, e.id()); n++; }
                }
            }
            recipeSource = "server recipe book (" + n + " unlocked recipes)";
        }
        try (InputStream in = KnowledgeBuilder.class.getClassLoader().getResourceAsStream("zmf/gather_rules.json")) {
            if (in != null) kb.loadGatherRules(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception ignored) {}
        if (level != null) {
            level.registryAccess().lookup(Registries.ENCHANTMENT).ifPresent(reg -> reg.listElements().forEach(ref ->
                    kb.addEnchantment(new EnchantmentRecord(ref.key().identifier().toString(), ref.value().getMaxLevel()))));
        }
        SpecialRecipes.addMissing(kb);
        new com.zmf.ai.moddna.ModAdapterRegistry().apply(modsByNamespace, kb.items());
        kb.analyzeAll();
        kb.setSourceFingerprint(ModSet.fingerprint(modsByNamespace.values()));
        return kb;
    }

    private void collectMods() {
        modsByNamespace.clear();
        for (ModContainer c : FabricLoader.getInstance().getAllMods()) {
            var m = c.getMetadata();
            ModInfo info = new ModInfo(m.getId(), m.getName(), m.getVersion().getFriendlyString(), m.getDescription());
            m.getAuthors().forEach(a -> info.authors.add(a.getName()));
            info.namespaces.add(m.getId());
            info.builtin = m.getId().equals("minecraft") || m.getId().equals("java") || m.getId().startsWith("fabric");
            modsByNamespace.put(m.getId(), info);
        }
    }

    private ItemRecord describe(Item item, Identifier key) {
        ItemRecord r = new ItemRecord(key.toString());
        ItemStack stack = item.getDefaultInstance();
        r.displayName = stack.getHoverName().getString();
        ModInfo mod = modsByNamespace.get(key.getNamespace());
        r.modName = mod != null ? mod.name : key.getNamespace();
        if (mod != null) mod.itemCount++;
        r.maxStack = stack.getMaxStackSize();
        r.maxDurability = stack.getMaxDamage();
        r.isBlockItem = item instanceof net.minecraft.world.item.BlockItem;
        r.enchantable = stack.has(DataComponents.ENCHANTABLE);
        var food = stack.get(DataComponents.FOOD);
        if (food != null) { r.nutrition = food.nutrition(); r.saturation = food.saturation(); }
        var eq = stack.get(DataComponents.EQUIPPABLE);
        if (eq != null) r.equipSlot = switch (eq.slot()) {
            case HEAD -> EquipSlot.HEAD; case CHEST -> EquipSlot.CHEST; case LEGS -> EquipSlot.LEGS; case FEET -> EquipSlot.FEET;
            case OFFHAND -> EquipSlot.OFFHAND; default -> EquipSlot.NONE;
        };
        var mods = stack.get(DataComponents.ATTRIBUTE_MODIFIERS);
        if (mods != null) {
            for (var e : mods.modifiers()) {
                String attr = e.attribute().unwrapKey().map(k -> k.identifier().getPath()).orElse("unknown");
                double amount = e.modifier().amount();
                // Attack damage/speed modifiers are relative to the player's base values.
                if (attr.equals("attack_damage")) amount += 1.0;
                r.attributes.merge(attr, amount, Double::sum);
            }
            if (r.equipSlot == EquipSlot.NONE && r.attributes.containsKey("attack_damage")) r.equipSlot = EquipSlot.MAINHAND;
        }
        String path = key.getPath();
        if (path.equals("bow") || path.equals("crossbow")) r.attributes.put("zmf:ranged", 1.0);
        var lore = stack.get(DataComponents.LORE);
        if (lore != null) lore.lines().forEach(c -> r.description.add(c.getString()));
        BuiltInRegistries.ITEM.wrapAsHolder(item).tags().forEach(t -> r.tags.add(t.location().toString()));
        return r;
    }

    static List<String> ids(Ingredient ing) {
        List<String> out = new ArrayList<>();
        ing.items().forEach(h -> h.unwrapKey().ifPresent(k -> out.add(k.identifier().toString())));
        return out;
    }

    private static String resultOf(Recipe<?> recipe, Level level, int[] countOut) {
        if (level == null) return null;
        List<RecipeDisplay> d = recipe.display();
        if (d.isEmpty()) return null;
        ItemStack s = d.get(0).result().resolveForFirstStack(SlotDisplayContext.fromLevel(level));
        if (s.isEmpty()) return null;
        countOut[0] = s.getCount();
        return BuiltInRegistries.ITEM.getKey(s.getItem()).toString();
    }

    static RecipeRecord convert(String id, Recipe<?> recipe, Level level) {
        int[] count = {1};
        String result = resultOf(recipe, level, count);
        if (result == null) return null;
        List<List<String>> ing = new ArrayList<>();
        if (recipe instanceof ShapedRecipe s) {
            for (Optional<Ingredient> o : s.getIngredients()) o.ifPresent(i -> ing.add(ids(i)));
            return new RecipeRecord(id, RecipeKind.CRAFTING, result, count[0], ing, s.getWidth(), s.getHeight());
        }
        if (recipe instanceof ShapelessRecipe s) {
            for (Ingredient i : s.placementInfo().ingredients()) ing.add(ids(i));
            return new RecipeRecord(id, RecipeKind.CRAFTING, result, count[0], ing, 0, 0);
        }
        if (recipe instanceof AbstractCookingRecipe c) {
            ing.add(ids(c.input()));
            RecipeKind k = c instanceof BlastingRecipe ? RecipeKind.BLASTING : c instanceof SmokingRecipe ? RecipeKind.SMOKING
                    : c instanceof net.minecraft.world.item.crafting.SmeltingRecipe ? RecipeKind.SMELTING : RecipeKind.OTHER;
            if (k == RecipeKind.OTHER) return null; // campfire cooking is not automated
            RecipeRecord r = new RecipeRecord(id, k, result, count[0], ing, 1, 1);
            r.cookTime = c.cookingTime();
            return r;
        }
        if (recipe instanceof SmithingTransformRecipe s) {
            ing.add(s.templateIngredient().map(KnowledgeBuilder::ids).orElse(List.of()));
            ing.add(ids(s.baseIngredient()));
            ing.add(s.additionIngredient().map(KnowledgeBuilder::ids).orElse(List.of()));
            return new RecipeRecord(id, RecipeKind.SMITHING, result, count[0], ing, 3, 1);
        }
        return null;
    }

    static RecipeRecord convertDisplay(RecipeDisplayEntry e, Level level) {
        if (level == null || e.craftingRequirements().isEmpty()) return null;
        ItemStack s = e.display().result().resolveForFirstStack(SlotDisplayContext.fromLevel(level));
        if (s.isEmpty()) return null;
        List<List<String>> ing = new ArrayList<>();
        for (Ingredient i : e.craftingRequirements().get()) ing.add(ids(i));
        ItemStack station = e.display().craftingStation().resolveForFirstStack(SlotDisplayContext.fromLevel(level));
        String st = station.isEmpty() ? "" : BuiltInRegistries.ITEM.getKey(station.getItem()).getPath();
        RecipeKind kind = st.equals("furnace") ? RecipeKind.SMELTING : st.equals("blast_furnace") ? RecipeKind.BLASTING
                : st.equals("smoker") ? RecipeKind.SMOKING : st.equals("smithing_table") ? RecipeKind.SMITHING : RecipeKind.CRAFTING;
        // Display entries don't expose the grid shape; use a 3x3 footprint when > 4 ingredients.
        int w = ing.size() > 4 ? 3 : 0;
        RecipeRecord r = new RecipeRecord("book:" + e.id().index(), kind, BuiltInRegistries.ITEM.getKey(s.getItem()).toString(), s.getCount(), ing, w, w);
        if (r.isFurnaceRecipe()) r.cookTime = 200;
        return r;
    }
}
