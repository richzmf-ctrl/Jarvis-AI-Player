package com.zmf.ai.itemdna;

import java.util.ArrayList;
import java.util.List;

/**
 * A recipe read from the live recipe manager (or the client recipe book).
 * Each ingredient is a list of interchangeable concrete item ids (tags already expanded).
 */
public final class RecipeRecord {
    public String id;
    public RecipeKind kind = RecipeKind.CRAFTING;
    public String result;
    public int count = 1;
    public List<List<String>> ingredients = new ArrayList<>();
    public int gridWidth;
    public int gridHeight;
    /** Smelting time in ticks, where relevant. */
    public int cookTime;

    public RecipeRecord() {}

    public RecipeRecord(String id, RecipeKind kind, String result, int count, List<List<String>> ingredients, int w, int h) {
        this.id = id; this.kind = kind; this.result = result; this.count = count;
        this.ingredients = ingredients; this.gridWidth = w; this.gridHeight = h;
    }

    /** True when the 2x2 inventory grid is too small and a crafting table is required. */
    public boolean needsCraftingTable() {
        if (kind != RecipeKind.CRAFTING) return false;
        if (gridWidth > 2 || gridHeight > 2) return true;
        return (gridWidth == 0 || gridHeight == 0) && ingredients.size() > 4;
    }

    public boolean isFurnaceRecipe() { return kind == RecipeKind.SMELTING || kind == RecipeKind.BLASTING || kind == RecipeKind.SMOKING; }

    @Override public String toString() { return kind + ":" + id + " -> " + count + "x " + result; }
}
