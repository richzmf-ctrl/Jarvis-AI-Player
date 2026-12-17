package com.zmf.ai.mod.task;

import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.livingplayer.plan.ObtainPlanner;
import com.zmf.ai.mod.Agent;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.inventory.SmithingMenu;

import java.util.Set;

/** Smithing-table upgrade (e.g. diamond to netherite): template, base and addition, one at a time. */
public final class SmithTask extends Task {
    private final RecipeRecord recipe;
    private final int times;
    private int done;
    private OpenStationTask open;
    private int wait;

    public SmithTask(RecipeRecord recipe, int times) { this.recipe = recipe; this.times = times; }

    @Override public String describe() { return "Smith " + recipe.result.replace("minecraft:", "").replace('_', ' '); }

    @Override
    protected Status run(Agent a) {
        if (done >= times) { a.player().closeContainer(); return Status.SUCCESS; }
        if (!(a.player().containerMenu instanceof SmithingMenu)) {
            if (open == null) open = new OpenStationTask(Set.of(ObtainPlanner.SMITHING_TABLE), ObtainPlanner.SMITHING_TABLE, m -> m instanceof SmithingMenu);
            Status s = open.tick(a);
            if (s != Status.SUCCESS) return s == Status.FAILURE ? fail(open.failure()) : s;
        }
        AbstractContainerMenu menu = a.player().containerMenu;
        if (!menu.getSlot(3).getItem().isEmpty()) { a.click(menu, 3, 0, ContainerInput.QUICK_MOVE); done++; wait = 0; return Status.RUNNING; }
        for (int slot = 0; slot < 3; slot++) {
            if (!menu.getSlot(slot).getItem().isEmpty() || recipe.ingredients.get(slot).isEmpty()) continue;
            final var ids = recipe.ingredients.get(slot);
            int src = -1;
            for (Slot sl : menu.slots) if (sl.container == a.player().getInventory() && !sl.getItem().isEmpty() && ids.contains(Agent.id(sl.getItem()))) { src = sl.index; break; }
            if (src < 0) return fail("missing smithing ingredient for slot " + slot);
            a.click(menu, src, 0, ContainerInput.PICKUP);
            a.click(menu, slot, 1, ContainerInput.PICKUP);
            a.click(menu, src, 0, ContainerInput.PICKUP);
        }
        if (++wait > 60) return fail("smithing produced no result");
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { if (open != null) open.stop(a); if (a.player().containerMenu instanceof SmithingMenu) a.player().closeContainer(); super.stop(a); }
}
