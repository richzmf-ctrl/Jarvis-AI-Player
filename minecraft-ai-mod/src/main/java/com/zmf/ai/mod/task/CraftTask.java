package com.zmf.ai.mod.task;

import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.livingplayer.plan.ObtainPlanner;
import com.zmf.ai.mod.Agent;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.inventory.InventoryMenu;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.item.crafting.display.RecipeDisplayId;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Crafts a recipe in the 2x2 inventory grid or at a crafting table. In singleplayer the exact
 * recipe layout is known and ingredients are placed with ordinary clicks; on servers the
 * recipe-book "place recipe" request is used. The result is shift-clicked into the inventory.
 */
public final class CraftTask extends Task {
    private final RecipeRecord recipe;
    private final int times;
    private int crafted;
    private OpenStationTask open;
    private int phase; // 0 = place, 1 = wait result
    private int wait;
    private final String result;
    private int resultBefore = -1;

    public CraftTask(RecipeRecord recipe, int times) { this.recipe = recipe; this.times = times; this.result = recipe.result; }

    @Override public String describe() { return "Craft " + result.replace("minecraft:", "").replace('_', ' ') + " (" + crafted + "/" + times + ")"; }

    @Override
    protected Status run(Agent a) {
        if (crafted >= times) { closeIfStation(a); return Status.SUCCESS; }
        boolean table = recipe.needsCraftingTable();
        AbstractContainerMenu menu;
        if (table) {
            if (!(a.player().containerMenu instanceof CraftingMenu)) {
                if (open == null) open = new OpenStationTask(Set.of(ObtainPlanner.CRAFTING_TABLE), ObtainPlanner.CRAFTING_TABLE, m -> m instanceof CraftingMenu);
                Status s = open.tick(a);
                if (s == Status.FAILURE) return fail(open.failure());
                if (s == Status.RUNNING) return s;
            }
            menu = a.player().containerMenu;
        } else {
            if (a.player().containerMenu != a.player().inventoryMenu) a.player().closeContainer();
            menu = a.player().inventoryMenu;
        }
        a.input.clearMovement();
        int gridW = menu instanceof CraftingMenu ? 3 : 2;
        if (phase == 0) {
            if (resultBefore < 0) resultBefore = a.count(result);
            Recipe<?> live = a.rt.knowledge().liveRecipes.get(recipe.id);
            RecipeDisplayId display = a.rt.knowledge().displayIds.get(recipe.id);
            if (live != null) {
                String err = placeManually(a, menu, live, gridW);
                if (err != null) { clearGrid(a, menu, gridW); return fail(err); }
            } else if (display != null) {
                a.mc.gameMode.handlePlaceRecipe(menu.containerId, display, false);
            } else return fail("recipe " + recipe.id + " is not available to this client");
            phase = 1; wait = 0;
            return Status.RUNNING;
        }
        // phase 1: wait for the server to compute the result, then shift-click it out
        Slot out = menu.getSlot(0);
        if (!out.getItem().isEmpty()) {
            a.click(menu, 0, 0, ContainerInput.QUICK_MOVE);
            crafted++; phase = 0; resultBefore = -1;
            return Status.RUNNING;
        }
        if (++wait > 40) { clearGrid(a, menu, gridW); return fail("the crafting grid produced no result (missing ingredients?)"); }
        return Status.RUNNING;
    }

    private String placeManually(Agent a, AbstractContainerMenu menu, Recipe<?> live, int gridW) {
        List<Optional<Ingredient>> cells = new ArrayList<>();
        int w;
        if (live instanceof ShapedRecipe s) {
            cells.addAll(s.getIngredients()); w = s.getWidth();
            if (w > gridW || s.getHeight() > gridW) return "recipe needs a larger grid";
        } else if (live instanceof ShapelessRecipe s) {
            for (Ingredient i : s.placementInfo().ingredients()) cells.add(Optional.of(i));
            w = gridW;
            if (cells.size() > gridW * gridW) return "recipe needs a larger grid";
        } else return "unsupported recipe type " + live.getClass().getSimpleName();
        for (int i = 0; i < cells.size(); i++) {
            if (cells.get(i).isEmpty()) continue;
            Ingredient ing = cells.get(i).get();
            int gridSlot = 1 + (i / w) * gridW + (i % w);
            int src = -1;
            for (Slot sl : menu.slots) {
                if (sl.container != a.player().getInventory() || sl.getContainerSlot() >= 36) continue;
                ItemStack st = sl.getItem();
                if (!st.isEmpty() && ing.test(st)) { src = sl.index; break; }
            }
            if (src < 0) return "missing ingredient for " + result;
            a.click(menu, src, 0, ContainerInput.PICKUP);      // pick up the stack
            a.click(menu, gridSlot, 1, ContainerInput.PICKUP); // drop one into the grid
            a.click(menu, src, 0, ContainerInput.PICKUP);      // put the rest back
        }
        return null;
    }

    private void clearGrid(Agent a, AbstractContainerMenu menu, int gridW) {
        for (int i = 1; i <= gridW * gridW; i++) if (!menu.getSlot(i).getItem().isEmpty()) a.click(menu, i, 0, ContainerInput.QUICK_MOVE);
    }

    private void closeIfStation(Agent a) {
        if (a.player().containerMenu != a.player().inventoryMenu) a.player().closeContainer();
    }

    @Override public void stop(Agent a) {
        if (open != null) open.stop(a);
        AbstractContainerMenu menu = a.player().containerMenu;
        if (menu instanceof CraftingMenu) clearGrid(a, menu, 3);
        else if (menu instanceof InventoryMenu) clearGrid(a, menu, 2);
        closeIfStation(a);
        super.stop(a);
    }
}
