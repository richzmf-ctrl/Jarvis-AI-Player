package com.zmf.ai.itemdna;

import java.util.List;

/**
 * Vanilla "special" crafting recipes are implemented in code and expose no static result in
 * the recipe data. The few that matter for hero loadouts are described here so the planner
 * can reason about them. Added only if the live recipe data did not already provide one.
 */
public final class SpecialRecipes {
    private SpecialRecipes() {}

    public static void addMissing(ItemKnowledgeBase kb) {
        if (kb.item("minecraft:firework_rocket") != null && kb.recipesFor("minecraft:firework_rocket").isEmpty()) {
            // 1 paper + 1 gunpowder -> 3 flight-duration-1 rockets
            kb.addRecipe(new RecipeRecord("zmf:special/firework_rocket", RecipeKind.CRAFTING, "minecraft:firework_rocket", 3,
                    List.of(List.of("minecraft:paper"), List.of("minecraft:gunpowder")), 0, 0));
        }
    }
}
