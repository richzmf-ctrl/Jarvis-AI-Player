package com.zmf.ai.mod.task;

import com.google.gson.JsonArray;
import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.client.ClientState;
import com.zmf.ai.mod.Agent;

import java.util.List;
import java.util.Map;

/**
 * Autonomous Ascension (LivingPlayer AI V4): the AI earns Power Cores the legitimate way (spare XP
 * and the Sacrifice Chamber, using items it gathered) and unlocks the cheapest available power.
 * Every step is a normal request that the server validates; nothing is granted for free.
 */
public final class AscendTask extends Task {
    private final int powers;
    private int unlockedHere, wait;
    private String target = "", step = "planning";
    private Task gather;
    private int gatherRounds;
    private static final List<String> KEEP = List.of("pickaxe", "_axe", "sword", "shovel", "hoe", "helmet", "chestplate", "leggings", "boots", "torch",
            "crafting_table", "furnace", "shield", "bow", "arrow", "bed", "bucket");

    public AscendTask(int powers) { this.powers = Math.max(1, powers); }

    @Override
    protected Status run(Agent a) {
        if (!ClientState.available()) return fail("the Marvel runtime is not active on this server");
        var p = ClientState.profile();
        if (p == null) return Status.RUNNING;
        if (gather != null) {
            Status s = gather.tick(a);
            if (s == Status.RUNNING) return s;
            gather.stop(a); gather = null;
            if (s == Status.FAILURE && ++gatherRounds > 3) return fail("could not gather sacrificial material");
        }
        if (wait > 0) { wait--; return Status.RUNNING; }
        if (target.isEmpty() || ClientState.unlocked(target)) {
            if (!target.isEmpty()) { unlockedHere++; a.rt.feed().log("ascend", "Unlocked " + MarvelData.get().power(target).name()); }
            if (unlockedHere >= powers) return Status.SUCCESS;
            target = cheapestLocked();
            if (target == null) return Status.SUCCESS;
        }
        var d = MarvelData.get().power(target);
        double cores = ClientState.num(p, "cores");
        if (cores + 1e-9 >= d.cost()) { step = "unlocking " + d.name(); ClientState.op("unlock", "id", target); wait = 40; return Status.RUNNING; }
        int spare = (int) ClientState.num(ClientState.sync, "xpPoints") - (int) ClientState.num(p, "xpReserve");
        if (spare >= 100) { step = "converting XP"; ClientState.op("xp", "amount", spare - spare % 100, "nonce", ClientState.nonce()); wait = 40; return Status.RUNNING; }
        String best = null; double bestValue = 0; int bestCount = 0;
        for (Map.Entry<String, com.google.gson.JsonElement> e : ClientState.obj("quote").entrySet()) {
            String id = e.getKey();
            if (KEEP.stream().anyMatch(id::contains)) continue;
            JsonArray q = e.getValue().getAsJsonArray();
            int count = (int) q.get(0).getAsDouble();
            double v = q.get(1).getAsDouble() * count;
            if (v > bestValue) { bestValue = v; best = id; bestCount = count; }
        }
        if (best != null && bestValue >= 0.05) {
            step = "sacrificing " + bestCount + "x " + best.replace("minecraft:", "");
            ClientState.op("sacrifice", "item", best, "count", bestCount, "nonce", ClientState.nonce());
            wait = 80;
            return Status.RUNNING;
        }
        step = "gathering material to sacrifice";
        gather = new ObtainTask(gatherRounds % 2 == 0 ? "minecraft:cobblestone" : "minecraft:oak_log", 32);
        return Status.RUNNING;
    }

    private static String cheapestLocked() {
        String best = null; double bc = Double.MAX_VALUE;
        for (var d : MarvelData.get().powers.values()) {
            if (ClientState.unlocked(d.id()) || ClientState.status(d.id()).equals("unavailable")) continue;
            if (d.cost() < bc) { bc = d.cost(); best = d.id(); }
        }
        return best;
    }

    @Override
    public String describe() { return "Autonomous Ascension: " + (gather != null ? gather.describe() : step) + (target.isEmpty() ? "" : " (goal: " + MarvelData.get().power(target).name() + ")"); }

    @Override
    public void stop(Agent a) { if (gather != null) gather.stop(a); super.stop(a); }
}
