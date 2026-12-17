package com.zmf.ai.mod.task;

import com.zmf.ai.mod.Agent;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.ItemStack;

/** Eats the most suitable food by holding the use button until the food bar rises. */
public final class EatTask extends Task {
    private int startFood = -1;
    private String food;

    @Override public String describe() { return "Eat " + (food == null ? "food" : food.replace("minecraft:", "")); }

    @Override
    protected Status run(Agent a) {
        int lvl = a.player().getFoodData().getFoodLevel();
        if (startFood < 0) {
            startFood = lvl;
            ItemStack best = null; int bestScore = Integer.MIN_VALUE;
            var inv = a.player().getInventory();
            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.getItem(i);
                var f = s.get(DataComponents.FOOD);
                if (f == null) continue;
                String id = Agent.id(s);
                if (id.contains("rotten") || id.contains("spider_eye") || id.contains("pufferfish") || id.contains("poisonous") || id.contains("suspicious")) continue;
                if (id.contains("golden_apple") && a.player().getHealth() > 8) continue; // save for emergencies
                int score = f.nutrition() * 10 + (int) (f.saturation() * 5) - Math.max(0, f.nutrition() - (20 - lvl)) * 6;
                if (score > bestScore) { bestScore = score; best = s; }
            }
            if (best == null) return fail("no safe food in inventory");
            food = Agent.id(best);
            final ItemStack pick = best;
            if (!a.holdItem(s -> s == pick)) return fail("could not hold food");
        }
        if (a.player().getFoodData().getFoodLevel() > startFood) { a.input.use(false); return Status.SUCCESS; }
        if (ticks > 80) return fail("eating did not finish (full or interrupted)");
        a.input.clearMovement();
        a.input.use(true);
        return Status.RUNNING;
    }

    @Override public void stop(Agent a) { a.input.use(false); super.stop(a); }
}
