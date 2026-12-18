package com.zmf.ai.mod;

import com.google.gson.JsonObject;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.itemdna.ItemRecord;
import com.zmf.ai.livingplayer.ControlMode;
import com.zmf.ai.livingplayer.PerformanceSettings;
import com.zmf.ai.mod.ui.Hud;
import com.zmf.ai.powerdna.HeroLoadout;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.message.v1.ClientSendMessageEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

import java.util.Locale;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommands.literal;

/**
 * Minecraft: Marvel AI - ZMF LivingPlayer AI client entrypoint.
 * Keys: J = emergency stop, K = AI command prompt, N = cycle control mode, H = toggle HUD.
 * Chat: "/zmf <request>" or a message starting with "@ai " is sent to PromptDNA, never to the server.
 */
public final class LivingPlayerMod implements ClientModInitializer {
    public static final String MOD_ID = "zmf_livingplayer";
    private static ZmfRuntime runtime;
    private static Brain brain;
    private static Agent agent;
    private KeyMapping stopKey, promptKey, modeKey, hudKey;
    private int tick;
    private com.zmf.ai.mod.dev.AutoTest autotest;
    private com.zmf.ai.marvel.dev.MarvelAutoTest marvelTest;

    public static ZmfRuntime runtime() { return runtime; }
    public static Brain brain() { return brain; }

    @Override
    public void onInitializeClient() {
        KeyMapping.Category cat = KeyMapping.Category.register(Identifier.fromNamespaceAndPath(MOD_ID, "main"));
        stopKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_livingplayer.stop", InputConstants.KEY_J, cat));
        promptKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_livingplayer.prompt", InputConstants.KEY_K, cat));
        modeKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_livingplayer.mode", InputConstants.KEY_N, cat));
        hudKey = KeyMappingHelper.registerKeyMapping(new KeyMapping("key.zmf_livingplayer.hud", InputConstants.KEY_H, cat));

        ClientLifecycleEvents.CLIENT_STARTED.register(mc -> {
            runtime = new ZmfRuntime(mc);
            agent = new Agent(mc, new Input(mc), runtime);
            brain = new Brain(runtime, agent);
            if (Boolean.getBoolean("zmf.autotest")) {
                if ("v011".equals(System.getProperty("zmf.autotest.suite")) || "v012".equals(System.getProperty("zmf.autotest.suite"))) marvelTest = new com.zmf.ai.marvel.dev.MarvelAutoTest(mc);
                else autotest = new com.zmf.ai.mod.dev.AutoTest(mc);
            }
        });
        ClientLifecycleEvents.CLIENT_STOPPING.register(mc -> { if (brain != null) { brain.cancelTasks(); agent.input.releaseAll(); } if (runtime != null) runtime.saveMemory(); });
        ClientPlayConnectionEvents.JOIN.register((handler, sender, mc) -> mc.execute(() -> {
            if (runtime == null) return;
            brain.cancelTasks();
            agent.invalidateView();
            runtime.onJoin();
        }));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, mc) -> mc.execute(() -> {
            if (runtime == null) return;
            brain.cancelTasks();
            agent.input.releaseAll();
            runtime.onLeave();
        }));
        ClientTickEvents.END_CLIENT_TICK.register(this::onTick);
        ClientSendMessageEvents.ALLOW_CHAT.register(msg -> {
            String m = msg.trim();
            if (runtime == null || !(m.toLowerCase(Locale.ROOT).startsWith("@ai ") || m.toLowerCase(Locale.ROOT).startsWith("@jarvis "))) return true;
            handlePrompt(m.substring(m.indexOf(' ') + 1));
            return false; // AI prompts are handled locally and never sent to the server
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath(MOD_ID, "hud"), new Hud());
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registry) -> dispatcher.register(literal("zmf")
                .executes(c -> reply(c, help()))
                .then(literal("help").executes(c -> reply(c, help())))
                .then(literal("stop").executes(c -> { brain.emergencyStop("command"); return reply(c, "Stopped. You have full control."); }))
                .then(literal("resume").executes(c -> reply(c, runtime.resume())))
                .then(literal("cancel").executes(c -> { brain.cancelTasks(); runtime.cancelMission(); return reply(c, "Mission cancelled."); }))
                .then(literal("status").executes(c -> reply(c, runtime.statusLine() + "\n" + brain.status())))
                .then(literal("mode").then(argument("mode", StringArgumentType.word()).suggests((c, b) -> {
                    for (ControlMode m : ControlMode.values()) b.suggest(m.name().toLowerCase()); return b.buildFuture(); })
                        .executes(c -> { runtime.setMode(ControlMode.parse(StringArgumentType.getString(c, "mode"))); return reply(c, "Mode: " + runtime.mode().name().toLowerCase()); })))
                .then(literal("perf").then(argument("mode", StringArgumentType.word()).suggests((c, b) -> {
                    for (PerformanceSettings.Mode m : PerformanceSettings.Mode.values()) b.suggest(m.name().toLowerCase()); return b.buildFuture(); })
                        .executes(c -> {
                            try { runtime.setPerformance(PerformanceSettings.Mode.valueOf(StringArgumentType.getString(c, "mode").toUpperCase(Locale.ROOT))); }
                            catch (IllegalArgumentException e) { return reply(c, "Modes: efficiency, balanced, advanced, adaptive"); }
                            return reply(c, "Performance: " + runtime.config.performanceMode.toLowerCase()); })))
                .then(literal("heroes").executes(c -> {
                    StringBuilder sb = new StringBuilder("Hero presets:");
                    for (HeroPreset p : runtime.heroes().all()) sb.append("\n  ").append(p.id).append(" - ").append(p.name).append(" (").append(p.source).append(")");
                    return reply(c, sb.toString()); }))
                .then(literal("hero").then(argument("id", StringArgumentType.greedyString()).executes(c -> {
                    runtime.setActiveHero(StringArgumentType.getString(c, "id")); return reply(c, runtime.statusLine()); })))
                .then(literal("loadout").executes(c -> reply(c, loadoutReport(runtime.activeHero())))
                        .then(argument("hero", StringArgumentType.greedyString()).executes(c -> reply(c, loadoutReport(StringArgumentType.getString(c, "hero"))))))
                .then(literal("analyze").then(argument("item", StringArgumentType.greedyString()).executes(c -> reply(c, analyze(StringArgumentType.getString(c, "item"))))))
                .then(literal("mods").executes(c -> {
                    StringBuilder sb = new StringBuilder("Installed mods seen by ModDNA:");
                    runtime.knowledge().modsByNamespace.values().stream().filter(m -> !m.builtin).forEach(m -> sb.append("\n  ").append(m.name).append(' ').append(m.version).append(" - ").append(m.itemCount).append(" items"));
                    return reply(c, sb.toString()); }))
                .then(literal("memory").executes(c -> {
                    var m = runtime.memory();
                    if (m == null) return reply(c, "No world loaded.");
                    return reply(c, "World " + m.worldName + ": stage " + m.heroStage + ", base " + (m.base == null ? "none" : m.base.x() + "," + m.base.y() + "," + m.base.z())
                            + ", " + m.structures.size() + " structures, " + m.completedMissions.size() + " missions completed, " + m.resources.size() + " resource types remembered"); }))
                .then(literal("permit").executes(c -> {
                    String ip = runtime.serverAddress();
                    if (ip == null) return reply(c, "Singleplayer worlds are always allowed.");
                    runtime.config.permittedServers.add(ip); runtime.saveConfig();
                    return reply(c, "Automation enabled for " + ip + ". Only do this on servers you own or whose rules allow automated play; /zmf forbid to undo."); }))
                .then(literal("forbid").executes(c -> {
                    String ip = runtime.serverAddress();
                    if (ip != null) { runtime.config.permittedServers.remove(ip); runtime.saveConfig(); brain.emergencyStop("server permission revoked"); }
                    return reply(c, "Automation disabled for this server."); }))
                .then(argument("request", StringArgumentType.greedyString()).executes(c -> { handlePrompt(StringArgumentType.getString(c, "request")); return 1; }))));
    }

    private void onTick(Minecraft mc) {
        if (runtime == null) return;
        tick++;
        if (autotest != null) autotest.tick();
        if (marvelTest != null) marvelTest.tick();
        while (stopKey.consumeClick()) brain.emergencyStop("J key");
        while (promptKey.consumeClick()) mc.setScreenAndShow(new ChatScreen("@ai ", false));
        while (hudKey.consumeClick()) { runtime.config.showHud = !runtime.config.showHud; runtime.saveConfig(); }
        while (modeKey.consumeClick()) {
            ControlMode[] all = ControlMode.values();
            ControlMode next = all[(runtime.mode().ordinal() + 1) % all.length];
            runtime.setMode(next);
            mc.gui.hud.setOverlayMessage(Component.literal("ZMF AI mode: " + next.name().toLowerCase()), false);
        }
        int statusEvery = runtime.effectiveSettings().batterySaver ? 60 : 20;
        if (tick % statusEvery == 0) {
            for (JsonObject cmd : runtime.pollCommands()) handleBridgeCommand(cmd);
            runtime.writeStatus(brain);
        }
        if (tick % 100 == 0) { runtime.governorTick(); runtime.periodicSave(); }
        if (mc.player != null && runtime.kb() != null) {
            if (tick % 200 == 0) runtime.invalidateLoadouts();
            if (runtime.memory() != null && runtime.mode().aiControlsInput) runtime.memory().totalAiTicks++;
            brain.tick();
        }
    }

    private void handlePrompt(String text) {
        String r = runtime.submitPrompt(text);
        if (r.equals("STOP")) { brain.emergencyStop("prompt"); r = "Stopped. You have full control."; }
        for (String line : r.split("\n")) runtime.chat(line);
    }

    private void handleBridgeCommand(JsonObject c) {
        String cmd = c.has("cmd") ? c.get("cmd").getAsString() : "";
        switch (cmd) {
            case "prompt" -> { if (c.has("text")) handlePrompt(c.get("text").getAsString()); }
            case "mode" -> { if (c.has("mode")) runtime.setMode(ControlMode.parse(c.get("mode").getAsString())); }
            case "hero" -> { if (c.has("hero")) runtime.setActiveHero(c.get("hero").getAsString()); }
            case "perf" -> { try { runtime.setPerformance(PerformanceSettings.Mode.valueOf(c.get("mode").getAsString().toUpperCase(Locale.ROOT))); } catch (Exception ignored) {} }
            case "stop" -> brain.emergencyStop("dashboard");
            case "resume" -> runtime.chat(runtime.resume());
            case "weights" -> {
                var w = runtime.config.weights;
                if (c.has("abilitySimilarity")) w.abilitySimilarity = c.get("abilitySimilarity").getAsDouble();
                if (c.has("effectiveness")) w.effectiveness = c.get("effectiveness").getAsDouble();
                if (c.has("obtainability")) w.obtainability = c.get("obtainability").getAsDouble();
                if (c.has("compatibility")) w.compatibility = c.get("compatibility").getAsDouble();
                if (c.has("resourceEfficiency")) w.resourceEfficiency = c.get("resourceEfficiency").getAsDouble();
                if (c.has("visualSimilarity")) w.visualSimilarity = c.get("visualSimilarity").getAsDouble();
                runtime.saveConfig();
                runtime.invalidateLoadouts();
                runtime.feed().log("powerdna", "Scoring weights updated from the dashboard");
            }
            case "device" -> {
                if (c.has("battery")) runtime.launcherBattery = c.get("battery").getAsDouble();
                if (c.has("charging")) runtime.launcherCharging = c.get("charging").getAsBoolean();
                if (c.has("thermal")) runtime.launcherThermal = c.get("thermal").getAsInt();
            }
            default -> runtime.feed().log("bridge", "Ignored unknown dashboard command: " + cmd);
        }
    }

    private static int reply(CommandContext<FabricClientCommandSource> c, String text) {
        for (String line : text.split("\n")) c.getSource().sendFeedback(Component.literal(line));
        return 1;
    }

    private static String help() {
        return """
                ZMF LivingPlayer AI - commands:
                /zmf <request>  e.g. "become Iron Man", "build Stark Tower", "get me diamond armor"
                /zmf mode manual|assistant|shared|autonomous|cinematic
                /zmf stop (or J key) - emergency stop, /zmf resume, /zmf cancel, /zmf status
                /zmf heroes, /zmf hero <id>, /zmf loadout [hero], /zmf analyze <item>
                /zmf perf efficiency|balanced|advanced|adaptive, /zmf mods, /zmf memory
                /zmf permit | forbid (servers you own or may automate only)
                K opens the AI prompt, N cycles mode, H toggles the HUD.""";
    }

    private static String loadoutReport(String heroId) {
        HeroPreset h = heroId == null ? null : runtime.heroes().get(heroId);
        if (h == null && heroId != null) h = runtime.heroes().find(heroId);
        if (h == null) return "Choose a hero first: /zmf hero <id>";
        HeroLoadout l = runtime.loadout(h);
        if (l == null) return "Join a world first.";
        StringBuilder sb = new StringBuilder("PowerDNA loadout for " + h.name + ":");
        l.slots.forEach((slot, cs) -> sb.append("\n  ").append(slot).append(": ").append(cs.item).append(String.format(" (%.0f%%)%s", cs.total * 100, cs.inInventory ? " [owned]" : cs.feasible ? "" : " [not obtainable]")));
        for (var cov : l.coverage) sb.append("\n  ability ").append(cov.abilityName()).append(": ").append(cov.status());
        for (String u : l.unavailable) sb.append("\n  UNAVAILABLE: ").append(u);
        return sb.toString();
    }

    private static String analyze(String phrase) {
        if (runtime.kb() == null) return "Join a world first.";
        String id = runtime.kb().resolveItem(phrase);
        ItemRecord r = id == null ? null : runtime.kb().item(id);
        if (r == null) return "Unknown item: " + phrase;
        StringBuilder sb = new StringBuilder(r.displayName + " (" + r.id + ", " + r.modName + ")\n");
        sb.append("Category: ").append(r.category).append(", slot: ").append(r.equipSlot).append('\n');
        sb.append(String.format("Combat %.1f, defense %.1f, mobility %.1f, durability %d%n", r.combat, r.defense, r.mobility, r.maxDurability));
        if (!r.function.isEmpty()) sb.append("Function: ").append(r.function).append('\n');
        sb.append("Acquisition: ").append(r.acquisition).append('\n');
        r.abilities.forEach((k, v) -> sb.append("  ").append(k).append(v ? " (verified)" : " (UNVERIFIED)").append('\n'));
        for (String n : r.notes) sb.append("  note: ").append(n).append('\n');
        return sb.toString().trim();
    }

    /** Access for the HUD. */
    public static Agent agent() { return agent; }
}
