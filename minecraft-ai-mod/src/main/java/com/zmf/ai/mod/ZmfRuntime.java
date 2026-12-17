package com.zmf.ai.mod;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zmf.ai.architecturedna.BlueprintRegistry;
import com.zmf.ai.herodna.HeroPreset;
import com.zmf.ai.herodna.HeroRegistry;
import com.zmf.ai.itemdna.ItemKnowledgeBase;
import com.zmf.ai.livingplayer.ActivityFeed;
import com.zmf.ai.livingplayer.AdaptiveGovernor;
import com.zmf.ai.livingplayer.ControlMode;
import com.zmf.ai.livingplayer.Mission;
import com.zmf.ai.livingplayer.PerformanceSettings;
import com.zmf.ai.memorydna.MemoryStore;
import com.zmf.ai.memorydna.WorldMemory;
import com.zmf.ai.mod.world.KnowledgeBuilder;
import com.zmf.ai.powerdna.HeroLoadout;
import com.zmf.ai.powerdna.PowerMatcher;
import com.zmf.ai.powerdna.PowerWeights;
import com.zmf.ai.promptdna.Intent;
import com.zmf.ai.promptdna.IntentValidator;
import com.zmf.ai.promptdna.LocalLanguageModel;
import com.zmf.ai.promptdna.MissionFactory;
import com.zmf.ai.promptdna.PromptEngine;
import com.zmf.ai.promptdna.PromptParser;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Owns every ZMF engine instance for the running game and the per-world state. */
public final class ZmfRuntime {
    public static final String VERSION = "0.1.0";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Minecraft mc;
    private final Path root;
    private final ActivityFeed feed = new ActivityFeed(300);
    private final HeroRegistry heroes = new HeroRegistry();
    private final BlueprintRegistry blueprints = new BlueprintRegistry();
    private final KnowledgeBuilder knowledge = new KnowledgeBuilder();
    private final AdaptiveGovernor governor = new AdaptiveGovernor();
    private final Deque<Mission> queue = new ArrayDeque<>();
    private final Map<String, HeroLoadout> loadoutCache = new HashMap<>();
    private ItemKnowledgeBase kb;
    private MemoryStore store;
    private WorldMemory memory;
    private String worldId;
    private Mission active;
    private PromptEngine prompts;
    private final MissionFactory factory = new MissionFactory(System.nanoTime());
    public final Config config;
    private PerformanceSettings effective;
    private long lastSave;
    private int statusWrites;

    /** Persisted user configuration (zmf-ai/config.json). */
    public static final class Config {
        public String mode = "MANUAL";
        public String activeHero = "";
        public String performanceMode = "BALANCED";
        public PerformanceSettings performance = PerformanceSettings.preset(PerformanceSettings.Mode.BALANCED);
        public PowerWeights weights = new PowerWeights();
        public Set<String> permittedServers = new LinkedHashSet<>();
        public boolean showHud = true;
        public boolean useLocalModel = false;
    }

    public ZmfRuntime(Minecraft mc) {
        this.mc = mc;
        this.root = mc.gameDirectory.toPath().resolve("zmf-ai");
        try { Files.createDirectories(root.resolve("presets")); Files.createDirectories(root.resolve("blueprints")); Files.createDirectories(root.resolve("memory")); }
        catch (IOException ignored) {}
        this.config = loadConfig();
        int h = heroes.loadBundled(ZmfRuntime.class.getClassLoader(), "avengers");
        int hu = heroes.loadDirectory(root.resolve("presets"), "user");
        int b = blueprints.loadBundled(ZmfRuntime.class.getClassLoader());
        int bu = blueprints.loadDirectory(root.resolve("blueprints"));
        feed.log("system", "ZMF LivingPlayer AI " + VERSION + ": " + (h + hu) + " hero presets, " + (b + bu) + " blueprints loaded");
        for (String e : heroes.errors()) feed.log("presets", e);
        for (String e : blueprints.errors()) feed.log("blueprints", e);
        store = new MemoryStore(root.resolve("memory"));
        effective = config.performance.copy();
    }

    public Path root() { return root; }
    public ActivityFeed feed() { return feed; }
    public HeroRegistry heroes() { return heroes; }
    public BlueprintRegistry blueprints() { return blueprints; }
    public ItemKnowledgeBase kb() { return kb; }
    public KnowledgeBuilder knowledge() { return knowledge; }
    public WorldMemory memory() { return memory; }
    public Mission activeMission() { return active; }
    public List<Mission> queued() { return new ArrayList<>(queue); }
    public ControlMode mode() { return ControlMode.parse(config.mode); }
    public String activeHero() { return config.activeHero == null || config.activeHero.isEmpty() ? null : config.activeHero; }
    public PerformanceSettings effectiveSettings() { return effective; }

    public void setMode(ControlMode m) {
        config.mode = m.name();
        if (memory != null) memory.controlMode = m.name();
        saveConfig();
        feed.log("control", "Mode: " + m.name().toLowerCase());
    }

    public void setActiveHero(String id) {
        HeroPreset p = heroes.get(id);
        if (p == null) p = heroes.find(id);
        if (p == null) { feed.log("hero", "Unknown hero preset: " + id); return; }
        config.activeHero = p.id;
        if (memory != null) { memory.activeHero = p.id; if (!memory.activeHeroes.contains(p.id)) memory.activeHeroes.add(p.id); }
        saveConfig();
        feed.log("hero", "Active hero: " + p.name);
    }

    public void setPerformance(PerformanceSettings.Mode m) {
        config.performanceMode = m.name();
        config.performance = PerformanceSettings.preset(m);
        effective = config.performance.copy();
        saveConfig();
        feed.log("performance", "Performance mode: " + m.name().toLowerCase());
    }

    /** Adaptive mode: recompute effective settings from FPS and free memory every few seconds. */
    public void governorTick() {
        if (PerformanceSettings.Mode.valueOf(config.performanceMode) != PerformanceSettings.Mode.ADAPTIVE) { effective = config.performance; return; }
        Runtime r = Runtime.getRuntime();
        double free = (r.maxMemory() - (r.totalMemory() - r.freeMemory())) / (double) r.maxMemory();
        // Battery and thermal state are only visible to the iOS launcher; it reports them in commands.jsonl.
        effective = governor.effective(config.performance, new AdaptiveGovernor.Conditions(mc.getFps(), free, launcherBattery, launcherCharging, launcherThermal));
    }
    double launcherBattery = 1.0; boolean launcherCharging = true; int launcherThermal = 0;

    // ---------------------------------------------------------------- world lifecycle

    public void onJoin() {
        long t0 = System.currentTimeMillis();
        knowledge.liveRecipes.clear(); knowledge.displayIds.clear();
        kb = knowledge.build(mc);
        loadoutCache.clear();
        prompts = new PromptEngine(new PromptParser(heroes, blueprints, kb), new IntentValidator(heroes, blueprints, kb), localModel());
        long mods = knowledge.modsByNamespace.values().stream().filter(m -> !m.builtin).count();
        feed.log("itemdna", "Analysed " + kb.size() + " items and " + kb.recipeCount() + " recipes from the live registry (" + knowledge.recipeSource
                + ", " + mods + " non-library mods) in " + (System.currentTimeMillis() - t0) + " ms");
        worldId = computeWorldId();
        memory = store.load(worldId);
        if (memory.worldName == null) memory.worldName = worldId;
        String fp = kb.sourceFingerprint();
        if (!fp.equals(memory.modFingerprint)) {
            if (!memory.modFingerprint.isEmpty()) feed.log("moddna", "Mod set changed since last visit - equipment database rebuilt");
            memory.modFingerprint = fp;
            memory.installedMods.clear();
            knowledge.modsByNamespace.values().forEach(m -> memory.installedMods.add(m.id + "@" + m.version));
        }
        if (memory.activeHero != null && activeHero() == null) config.activeHero = memory.activeHero;
        if (memory.activeMission != null && memory.activeMission.status != Mission.Status.COMPLETED) {
            Mission m = memory.activeMission;
            m.status = Mission.Status.PAUSED;
            active = m;
            String msg = "Unfinished mission found: \"" + m.title + "\" (" + Math.round(m.progress() * 100) + "%). Type /zmf resume to continue or /zmf cancel to discard.";
            feed.log("memory", msg);
            chat(msg);
        }
        if (!automationAllowed()) chat("ZMF AI: autonomous control is disabled on this server. Use '/zmf permit' only if you own it or its rules allow automation.");
        saveMemory();
    }

    public void onLeave() {
        saveMemory();
        memory = null; active = null; queue.clear(); kb = null; worldId = null;
    }

    private String computeWorldId() {
        if (mc.getSingleplayerServer() != null) return "sp-" + mc.getSingleplayerServer().getWorldData().getLevelName();
        var sd = mc.getCurrentServer();
        return "mp-" + (sd == null ? "unknown" : sd.ip);
    }

    public boolean isSingleplayer() { return mc.getSingleplayerServer() != null; }

    /** Autonomy is allowed in singleplayer, or on a server the user has explicitly confirmed. */
    public boolean automationAllowed() {
        if (isSingleplayer()) return true;
        var sd = mc.getCurrentServer();
        return sd != null && config.permittedServers.contains(sd.ip.toLowerCase());
    }

    public String serverAddress() { var sd = mc.getCurrentServer(); return sd == null ? null : sd.ip.toLowerCase(); }

    // ---------------------------------------------------------------- missions

    public Mission startMission(Mission m) {
        if (m == null) return null;
        if (active != null && active.status == Mission.Status.ACTIVE) {
            if (queue.size() >= Math.max(1, effective.taskQueueSize)) { feed.log("mission", "Queue full (" + queue.size() + "); not queued: " + m.title); return active; }
            queue.add(m); feed.log("mission", "Queued: " + m.title); return active; }
        active = m;
        if (memory != null) memory.activeMission = m;
        return m;
    }

    public void finishMission(Mission m, String outcome) {
        feed.log("mission", "Mission " + outcome + ": " + m.title);
        if (memory != null) {
            memory.completedMissions.add(new WorldMemory.MissionRecord(m.id, m.title, outcome, System.currentTimeMillis()));
            memory.activeMission = null;
        }
        active = queue.poll();
        if (memory != null) memory.activeMission = active;
        saveMemory();
    }

    public void clearQueue() { queue.clear(); }

    public void cancelMission() {
        if (active != null) finishMission(active, "cancelled");
    }

    /** PromptDNA: text -> validated intents -> mission. Never executes model output as code. */
    public String submitPrompt(String text) {
        if (kb == null || prompts == null) return "Join a world first.";
        PromptEngine.Result r = prompts.interpret(text, config.useLocalModel);
        if (memory != null) memory.prompts.add(new WorldMemory.PromptRecord(System.currentTimeMillis(), text, r.intents().toString()));
        StringBuilder reply = new StringBuilder();
        for (String rej : r.rejected()) reply.append("Rejected: ").append(rej).append('\n');
        List<Intent> actionable = new ArrayList<>();
        for (Intent i : r.intents()) {
            switch (i.type) {
                case STOP -> { return "STOP"; }
                case SET_MODE -> { setMode(ControlMode.parse(i.arg("mode"))); reply.append("Mode set to ").append(mode().name().toLowerCase()).append('\n'); }
                case STATUS -> reply.append(statusLine()).append('\n');
                case RESUME -> reply.append(resume()).append('\n');
                case BECOME_HERO -> { setActiveHero(i.arg("hero")); actionable.add(i); }
                case UNKNOWN -> reply.append("I could not map \"").append(i.matched).append("\" to a supported action.\n");
                default -> actionable.add(i);
            }
        }
        if (!actionable.isEmpty()) {
            Mission m = factory.create(text, actionable, new MissionFactory.Context(kb, heroes, blueprints, inventory(), config.weights, activeHero()));
            if (m.objectives.isEmpty()) reply.append("Nothing to do for that request.\n");
            else {
                startMission(m);
                reply.append("Mission: ").append(m.title).append(" (").append(m.objectives.size()).append(" objectives, interpreted by ").append(r.interpreter()).append(")\n");
                int n = 0;
                for (var o : m.objectives) { if (n++ >= 6) { reply.append("  ...\n"); break; } reply.append("  - ").append(o.title).append(o.status.name().equals("BLOCKED") ? " [unavailable: " + o.lastError + "]" : "").append('\n'); }
                if (!mode().aiControlsInput) reply.append("The AI is in ").append(mode().name().toLowerCase())
                        .append(" mode, so it will only advise. Switch with /zmf mode shared (or autonomous) to let it act.\n");
            }
        }
        saveMemory();
        return reply.toString().trim();
    }

    public String resume() {
        if (active == null) return "No unfinished mission.";
        active.status = Mission.Status.ACTIVE;
        if (!mode().aiControlsInput) setMode(ControlMode.SHARED);
        return "Resuming: " + active.title;
    }

    Map<String, Integer> inventory() {
        Map<String, Integer> m = new LinkedHashMap<>();
        if (mc.player == null) return m;
        var inv = mc.player.getInventory();
        for (int i = 0; i < inv.getContainerSize(); i++) { var s = inv.getItem(i); if (!s.isEmpty()) m.merge(Agent.id(s), s.getCount(), Integer::sum); }
        return m;
    }

    public HeroLoadout loadout(HeroPreset hero) {
        if (kb == null || hero == null) return null;
        return loadoutCache.computeIfAbsent(hero.id, k -> new PowerMatcher(kb).match(hero, inventory(), config.weights));
    }
    public void invalidateLoadouts() { loadoutCache.clear(); }

    public String statusLine() {
        StringBuilder s = new StringBuilder("Mode: ").append(mode().name().toLowerCase());
        HeroPreset h = heroes.get(activeHero());
        if (h != null) s.append(" | Hero: ").append(h.name);
        if (active != null) s.append(" | Mission: ").append(active.title).append(" ").append(Math.round(active.progress() * 100)).append("%");
        if (memory != null) s.append(" | Stage: ").append(memory.heroStage);
        return s.toString();
    }

    private LocalLanguageModel localModel() {
        // V0.1.0 ships no model weights (see local-ai/README.md). The rule-based PromptDNA parser is used.
        return new LocalLanguageModel() {
            public boolean available() { return false; }
            public String name() { return "none"; }
            public String complete(String prompt, int maxTokens) { return null; }
        };
    }

    // ---------------------------------------------------------------- persistence

    public void saveMemory() {
        if (memory == null) return;
        try {
            memory.activeMission = active;
            memory.controlMode = config.mode;
            if (mc.player != null && System.currentTimeMillis() - lastSave > 60_000) {
                memory.inventoryHistory.add(new WorldMemory.InventorySnapshot(System.currentTimeMillis(), inventory()));
            }
            store.save(memory);
            lastSave = System.currentTimeMillis();
        } catch (IOException e) {
            feed.log("memory", "Could not save AI memory: " + e.getMessage());
        }
    }

    public void periodicSave() { if (System.currentTimeMillis() - lastSave > 5 * 60_000) saveMemory(); }

    private Config loadConfig() {
        Path p = root.resolve("config.json");
        try {
            if (Files.isRegularFile(p)) {
                Config c = GSON.fromJson(Files.readString(p), Config.class);
                if (c != null) { if (c.performance == null) c.performance = PerformanceSettings.preset(PerformanceSettings.Mode.BALANCED); if (c.weights == null) c.weights = new PowerWeights(); return c; }
            }
        } catch (Exception e) { feed.log("config", "config.json unreadable, using defaults: " + e.getMessage()); }
        return new Config();
    }

    public void saveConfig() {
        try {
            Path tmp = root.resolve("config.json.tmp");
            Files.writeString(tmp, GSON.toJson(config), StandardCharsets.UTF_8);
            Files.move(tmp, root.resolve("config.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {}
    }

    public void chat(String msg) {
        if (mc.gui != null) mc.gui.hud.getChat().addClientSystemMessage(Component.literal("[ZMF AI] " + msg));
    }

    // ---------------------------------------------------------------- launcher bridge

    /** Writes zmf-ai/status.json for the iOS dashboard (read-only snapshot of the AI state). */
    public void writeStatus(Brain brain) {
        statusWrites++;
        JsonObject o = new JsonObject();
        o.addProperty("version", VERSION);
        o.addProperty("time", System.currentTimeMillis());
        o.addProperty("inWorld", mc.player != null);
        o.addProperty("mode", config.mode);
        o.addProperty("hero", activeHero());
        o.addProperty("status", brain.status());
        o.addProperty("drive", brain.drive() == null ? "" : brain.drive().name());
        o.addProperty("automationAllowed", mc.player == null || automationAllowed());
        o.addProperty("fps", mc.getFps());
        o.addProperty("performanceMode", config.performanceMode);
        if (active != null) {
            o.addProperty("mission", active.title);
            o.addProperty("missionProgress", active.progress());
            var cur = active.currentObjective();
            o.addProperty("objective", cur == null ? "" : cur.title);
        }
        if (memory != null) { o.addProperty("world", memory.worldName); o.addProperty("heroStage", memory.heroStage); }
        if (kb != null) { o.addProperty("items", kb.size()); o.addProperty("recipes", kb.recipeCount()); }
        HeroPreset hero = heroes.get(activeHero());
        HeroLoadout l = kb == null || mc.player == null ? null : loadoutCache.get(hero == null ? "" : hero.id);
        if (l == null && hero != null && kb != null && mc.player != null && statusWrites % 10 == 0) l = loadout(hero);
        if (l != null) {
            JsonObject lo = new JsonObject();
            lo.addProperty("hero", l.heroName);
            var slots = new com.google.gson.JsonArray();
            l.slots.forEach((slot, cs) -> {
                JsonObject x = new JsonObject();
                x.addProperty("slot", slot); x.addProperty("item", cs.item); x.addProperty("score", cs.total);
                x.addProperty("owned", cs.inInventory); x.addProperty("feasible", cs.feasible); x.addProperty("reason", cs.reason);
                slots.add(x);
            });
            lo.add("slots", slots);
            var cov = new com.google.gson.JsonArray();
            for (var c : l.coverage) { JsonObject x = new JsonObject(); x.addProperty("ability", c.abilityName()); x.addProperty("status", c.status()); cov.add(x); }
            lo.add("coverage", cov);
            var un = new com.google.gson.JsonArray();
            l.unavailable.forEach(un::add);
            lo.add("unavailable", un);
            o.add("loadout", lo);
        }
        if (mc.player != null) {
            o.addProperty("health", mc.player.getHealth());
            o.addProperty("food", mc.player.getFoodData().getFoodLevel());
            o.addProperty("armor", mc.player.getArmorValue());
            o.addProperty("dimension", mc.level.dimension().identifier().toString());
            o.addProperty("x", mc.player.getBlockX()); o.addProperty("y", mc.player.getBlockY()); o.addProperty("z", mc.player.getBlockZ());
        }
        var arr = new com.google.gson.JsonArray();
        for (var e : feed.recent(30)) { JsonObject x = new JsonObject(); x.addProperty("t", e.time()); x.addProperty("c", e.category()); x.addProperty("m", e.message()); arr.add(x); }
        o.add("activity", arr);
        try {
            Path tmp = root.resolve("status.json.tmp");
            Files.writeString(tmp, GSON.toJson(o), StandardCharsets.UTF_8);
            Files.move(tmp, root.resolve("status.json"), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException ignored) {}
    }

    /**
     * Reads commands queued by the iOS dashboard (zmf-ai/commands.jsonl) and removes the file.
     * Only the fixed command vocabulary below is accepted.
     */
    public List<JsonObject> pollCommands() {
        Path p = root.resolve("commands.jsonl");
        List<JsonObject> out = new ArrayList<>();
        if (!Files.isRegularFile(p)) return out;
        try {
            Path claimed = root.resolve("commands.processing");
            Files.move(p, claimed, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            for (String line : Files.readAllLines(claimed, StandardCharsets.UTF_8)) {
                line = line.trim();
                if (line.isEmpty()) continue;
                try { out.add(JsonParser.parseString(line).getAsJsonObject()); } catch (Exception ignored) {}
            }
            Files.deleteIfExists(claimed);
        } catch (IOException ignored) {}
        return out;
    }
}
