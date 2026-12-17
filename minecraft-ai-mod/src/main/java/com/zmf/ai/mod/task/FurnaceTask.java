package com.zmf.ai.mod.task;

import com.zmf.ai.itemdna.RecipeRecord;
import com.zmf.ai.mod.Agent;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.AbstractFurnaceMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;

import java.util.HashSet;
import java.util.Set;

/**
 * Smelts / cooks with a furnace: loads the input and fuel slots with clicks, waits beside the
 * furnace for the real smelting time and takes the output. Game time is never accelerated.
 */
public final class FurnaceTask extends Task {
    private final RecipeRecord recipe;
    private final int needed;
    private final String fuel;
    private final int fuelCount;
    private OpenStationTask open;
    private boolean loaded;
    private int taken;
    private int idle;

    public FurnaceTask(RecipeRecord recipe, int needed, String fuel, int fuelCount) {
        this.recipe = recipe; this.needed = needed; this.fuel = fuel; this.fuelCount = fuelCount;
    }

    @Override public String describe() { return "Smelt " + recipe.result.replace("minecraft:", "").replace('_', ' ') + " (" + taken + "/" + needed + ")"; }

    @Override
    protected Status run(Agent a) {
        if (!(a.player().containerMenu instanceof AbstractFurnaceMenu)) {
            String station = switch (recipe.kind) { case BLASTING -> "minecraft:blast_furnace"; case SMOKING -> "minecraft:smoker"; default -> "minecraft:furnace"; };
            Set<String> ok = new HashSet<>(Set.of(station));
            if (!station.equals("minecraft:furnace") && a.count(station) == 0) station = "minecraft:furnace";
            ok.add(station);
            if (open == null) open = new OpenStationTask(ok, station, m -> m instanceof AbstractFurnaceMenu);
            Status s = open.tick(a);
            if (s == Status.FAILURE) return fail(open.failure());
            if (s == Status.RUNNING) return s;
            open = null;
        }
        AbstractContainerMenu menu = a.player().containerMenu;
        a.input.clearMovement();
        Slot out = menu.getSlot(2);
        if (!out.getItem().isEmpty()) { taken += out.getItem().getCount(); a.click(menu, 2, 0, ContainerInput.QUICK_MOVE); idle = 0; }
        if (taken >= needed) { a.player().closeContainer(); return Status.SUCCESS; }
        if (!loaded) {
            int perCraft = Math.max(1, recipe.count);
            int inputs = (int) Math.ceil((needed - taken) / (double) perCraft);
            String err = load(a, menu, 0, s -> recipe.ingredients.get(0).contains(Agent.id(s)), inputs);
            if (err != null) return fail(err);
            if (menu.getSlot(1).getItem().isEmpty() && fuel != null) {
                err = load(a, menu, 1, s -> Agent.id(s).equals(fuel), Math.max(1, fuelCount));
                if (err != null) return fail(err);
            }
            loaded = true;
            return Status.RUNNING;
        }
        boolean inputLeft = !menu.getSlot(0).getItem().isEmpty();
        if (!inputLeft && out.getItem().isEmpty() && ++idle > 400) return taken > 0 ? Status.SUCCESS : fail("furnace stopped (out of fuel?)");
        if (menu.getSlot(1).getItem().isEmpty() && inputLeft && ++idle > 400) return fail("furnace ran out of fuel");
        if (ticks > 20 * 60 * 10) return fail("smelting took longer than 10 minutes");
        return Status.RUNNING;
    }

    /** Moves {@code amount} matching items into the target slot with pickup / right-click placement. */
    private String load(Agent a, AbstractContainerMenu menu, int target, java.util.function.Predicate<ItemStack> filter, int amount) {
        int remaining = amount - menu.getSlot(target).getItem().getCount();
        while (remaining > 0) {
            int src = -1;
            for (Slot sl : menu.slots) if (sl.container == a.player().getInventory() && !sl.getItem().isEmpty() && filter.test(sl.getItem())) { src = sl.index; break; }
            if (src < 0) return remaining == amount ? "missing items for the furnace" : null;
            int have = menu.getSlot(src).getItem().getCount();
            a.click(menu, src, 0, ContainerInput.PICKUP);
            if (have <= remaining) { a.click(menu, target, 0, ContainerInput.PICKUP); remaining -= have; }
            else { for (int i = 0; i < remaining; i++) a.click(menu, target, 1, ContainerInput.PICKUP); remaining = 0; }
            if (!menu.getCarried().isEmpty()) a.click(menu, src, 0, ContainerInput.PICKUP);
        }
        return null;
    }

    @Override public void stop(Agent a) {
        if (open != null) open.stop(a);
        if (a.player().containerMenu instanceof AbstractFurnaceMenu) a.player().closeContainer();
        super.stop(a);
    }
}
