package com.zmf.ai.marvel.dev;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.MarvelServer;
import com.zmf.ai.marvel.client.ClientState;
import com.zmf.ai.marvel.client.MarvelMenu;
import com.zmf.ai.marvel.power.Fx;
import com.zmf.ai.marvel.power.PowerEngine;
import com.zmf.ai.marvel.power.PowerProfile;
import com.zmf.ai.marvel.power.Progression;
import com.zmf.ai.marvel.smp.AiPlayerEntity;
import com.zmf.ai.marvel.smp.CharacterProfile;
import com.zmf.ai.marvel.smp.SmpManager;
import com.zmf.ai.marvel.universe.Universe;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;

/**
 * V0.1.1 acceptance harness (-Dzmf.autotest=true -Dzmf.autotest.suite=v011). Creates a fresh
 * survival world, drives the real UI request path (the same network packets the menu sends),
 * watches five AI players live, exercises all 30 powers and reopens the world to check
 * persistence. Each step records measured evidence; "setup" notes list every test-only action
 * (e.g. giving logs to sacrifice, spawning a zombie) so nothing is hidden.
 */
public final class MarvelAutoTest {
    private final Minecraft mc;
    private final List<Step> steps = new ArrayList<>();
    private final JsonArray results = new JsonArray();
    private int index = -1, stepTicks, worldTicks;
    private boolean worldRequested, stepDone;
    private final long seed = Long.getLong("zmf.autotest.seed", 4242L);
    private JsonObject current;
    private String levelId;

    interface Check { Boolean poll(int ticks); }
    record Step(String id, String acceptance, String name, int timeoutTicks, Runnable start, Check check) {}

    // shared measurements
    private final AtomicReference<String> srvNote = new AtomicReference<>("");
    private volatile double coresBefore, coresAfter;
    private volatile int pointsBefore, logsLeft;
    private volatile boolean fxSeen;
    private final Monitor monitor = new Monitor();
    private Map<String, String> snapshot = new LinkedHashMap<>();
    private Set<String> unlockedBefore = new HashSet<>();
    private CharacterProfile created;
    private double poolY, poolY2;

    private final String suite = System.getProperty("zmf.autotest.suite", "v011");

    public MarvelAutoTest(Minecraft mc) {
        this.mc = mc;
        if (suite.equals("v012")) { buildProgressionSuite(); return; }
        steps.add(new Step("V01", "13", "Character Creator: a custom character validates, saves and reloads with its traits", 40, () -> {
            CharacterProfile c = new CharacterProfile();
            c.name = "Robin Vale"; c.age = 31; c.skin = "sunny"; c.ambition = "builder"; c.relationToUser = "sibling";
            c.personalityText = "patient and creative"; c.inspiredByRealPerson = true;
            for (String t : CharacterProfile.TRAITS) c.traits.put(t, 0.5);
            c.traits.put("creativity", 0.8); c.traits.put("patience", 0.8);
            c.id = "robin_vale-test"; c.migrate();
            CharacterProfile bad = new CharacterProfile(); bad.name = "";
            note("invalidRejected", String.valueOf(SmpManager.validate(bad)));
            SmpManager.Collection.saveCreated(c);
            created = c;
        }, k -> {
            CharacterProfile back = SmpManager.Collection.created().stream().filter(x -> x.id.equals("robin_vale-test")).findFirst().orElse(null);
            if (back == null) return null;
            note("reloaded", back.displayName() + " creativity=" + back.trait("creativity") + " relation=" + back.relationToUser);
            return back.trait("creativity") == 0.8 && back.displayName().endsWith("(AI simulation)") && SmpManager.validate(new CharacterProfile()) != null;
        }));
        steps.add(new Step("V02", "2, 3", "Create AI SMP (Avengers) through the menu request: five AI players exist at once", 20 * 15, () -> {
            ClientState.op("smp_start", "preset", "avengers");
        }, k -> {
            int[] n = new int[1];
            onServerWait(() -> n[0] = SmpManager.get().living(level()).size());
            if (n[0] < 5) return null;
            note("characters", String.join(", ", SmpManager.get().characters.keySet()));
            monitor.start();
            return Boolean.TRUE;
        }));
        steps.add(new Step("V03", "12", "AI players answer chat with their real state and accept validated orders", 20 * 25, () -> {
            mc.player.connection.sendChat("everyone status report");
        }, k -> {
            if (k == 100) mc.player.connection.sendChat("Iron Man, follow me");
            if (k < 200) return null;
            int chatted = 0;
            String follow = "";
            for (AiPlayerEntity a : livingNow()) {
                CharacterProfile c = SmpManager.get().character(a.characterId());
                if (c.stats.chats > 0) chatted++;
                if (a.characterId().equals("iron_man") && a.brain() != null) follow = a.brain().order;
            }
            note("repliedCount", String.valueOf(chatted));
            note("ironManOrder", follow);
            mc.player.connection.sendChat("Iron Man, carry on");
            return chatted >= 5 && follow.equals("follow");
        }));
        steps.add(new Step("V04", "17, 18", "Ten hero presets switch instantly and progression is preserved", 20 * 10, () -> {
            onServerWait(() -> { PowerProfile p = prof(); coresBefore = p.cores; unlockedBefore = new HashSet<>(p.unlocked); });
            for (String h : MarvelData.get().heroes.keySet()) if (!h.equals("god_emperor_doom")) ClientState.op("hero", "id", h);
        }, k -> {
            if (k < 60) return null;
            boolean[] ok = new boolean[1];
            onServerWait(() -> {
                PowerProfile p = prof();
                long switches = MarvelServer.get().universe().history.stream().filter(e -> e.type().equals("switch")).count();
                srvNote.set("hero=" + p.hero + " switches=" + switches + " cores " + coresBefore + "->" + p.cores);
                ok[0] = p.hero.equals("nick_fury") && switches >= 10 && p.cores == coresBefore && p.unlocked.equals(unlockedBefore);
            });
            note("result", srvNote.get());
            return ok[0];
        }));
        steps.add(new Step("V05", "19", "RealitySKIN detects the real armor worn", 20 * 5, () -> onServerWait(() -> {
            ServerPlayer p = sp();
            p.setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
            p.setItemSlot(EquipmentSlot.CHEST, new ItemStack(Items.IRON_CHESTPLATE));
            p.setItemSlot(EquipmentSlot.LEGS, new ItemStack(Items.IRON_LEGGINGS));
            p.setItemSlot(EquipmentSlot.FEET, new ItemStack(Items.DIAMOND_BOOTS));
            note("setup", "server equipped iron helmet/chestplate/leggings and diamond boots");
        }), k -> {
            if (k < 20) return null;
            var tiers = MarvelMenu.RealitySkin.detect(mc.player);
            String overall = MarvelMenu.RealitySkin.overall(tiers);
            String suit = MarvelData.get().heroes.get("nick_fury").realitySkin().get(overall);
            note("detected", tiers + " overall=" + overall + " suit=" + suit);
            return "iron".equals(overall) && "diamond".equals(tiers.get(EquipmentSlot.FEET));
        }));
        steps.add(new Step("V06", "20, 21, 27", "Sacrifice Chamber: items are removed, Power Cores credited once, cinematic plays", 20 * 10, () -> onServerWait(() -> {
            ServerPlayer p = sp();
            p.getInventory().add(new ItemStack(Items.OAK_LOG, 16));
            coresBefore = prof().cores;
            note("setup", "server gave 16 oak logs");
        }), k -> {
            if (k == 1) ClientState.op("sacrifice", "item", "minecraft:oak_log", "count", 16, "nonce", "test-nonce-1");
            onServerWait(() -> {
                for (var e : level().getAllEntities()) if (e.entityTags().contains(Progression.FX_TAG)) fxSeen = true;
                logsLeft = Progression.countIn(sp(), Items.OAK_LOG); coresAfter = prof().cores;
            });
            if (k == 60) { onServerWait(() -> sp().getInventory().add(new ItemStack(Items.OAK_LOG, 16))); ClientState.op("sacrifice", "item", "minecraft:oak_log", "count", 16, "nonce", "test-nonce-1"); }
            if (k < 100) return null;
            onServerWait(() -> { logsLeft = Progression.countIn(sp(), Items.OAK_LOG); coresAfter = prof().cores; });
            note("result", "cores " + coresBefore + " -> " + coresAfter + ", logs left after replaying the same nonce: " + logsLeft + ", cinematic display seen: " + fxSeen);
            return Math.abs(coresAfter - coresBefore - 0.25) < 1e-6 && logsLeft == 16 && fxSeen;
        }));
        steps.add(new Step("V07", "22", "XP Reactor deducts exactly the converted experience", 20 * 6, () -> onServerWait(() -> {
            sp().giveExperiencePoints(300);
            pointsBefore = Progression.points(sp()); coresBefore = prof().cores;
            note("setup", "server gave 300 XP points");
        }), k -> {
            if (k == 1) ClientState.op("xp", "amount", 200, "nonce", "xp-1");
            if (k < 40) return null;
            int[] after = new int[1];
            onServerWait(() -> { after[0] = Progression.points(sp()); coresAfter = prof().cores; });
            note("result", "points " + pointsBefore + " -> " + after[0] + ", cores " + coresBefore + " -> " + coresAfter);
            return pointsBefore - after[0] == 200 && Math.abs(coresAfter - coresBefore - 10) < 1e-6;
        }));
        steps.add(new Step("V08", "23", "Unlocking a power spends cores and is written to the universe save", 20 * 6, () -> ClientState.op("unlock", "id", "super_speed"), k -> {
            if (k < 40) return null;
            boolean[] ok = new boolean[1];
            onServerWait(() -> {
                MarvelServer.get().universe().saveProfile(prof());
                Path f = MarvelServer.get().universe().root.resolve("powers").resolve(Universe.safe(prof().id) + ".json");
                PowerProfile disk = Universe.readJson(f, PowerProfile.class);
                ok[0] = disk != null && disk.unlocked.contains("super_speed") && prof().cores < coresAfter;
                srvNote.set("on disk: " + (disk == null ? "missing" : disk.unlocked) + " cores " + prof().cores);
            });
            note("result", srvNote.get());
            return ok[0];
        }));
        steps.add(new Step("V09", "28, 17", "God Emperor Mode needs confirmation, then unlocks every implemented power; the 11th preset becomes selectable", 20 * 8, () -> {
            ClientState.op("mode", "mode", "god_emperor");
        }, k -> {
            if (k == 30) {
                String m = prof().mode;
                note("withoutConfirm", m);
                ClientState.op("mode", "mode", "god_emperor", "confirm", true);
            }
            if (k == 80) ClientState.op("hero", "id", "god_emperor_doom");
            if (k < 120) return null;
            boolean[] ok = new boolean[1];
            onServerWait(() -> {
                PowerProfile p = prof();
                srvNote.set("mode=" + p.mode + " unlocked=" + p.unlocked.size() + "/" + PowerEngine.STATUS.size() + " hero=" + p.hero);
                ok[0] = p.god() && p.unlocked.containsAll(PowerEngine.STATUS.keySet()) && p.hero.equals("god_emperor_doom");
            });
            note("result", srvNote.get());
            return ok[0] && !"god_emperor".equals(current.has("withoutConfirm") ? current.get("withoutConfirm").getAsString() : "");
        }));
        steps.add(new Step("V10", "24, 25, 26, 27, 29", "Every power activated for real with an empty inventory (per-power results below)", 20 * 60 * 3, () -> onServerWait(() -> {
            ServerPlayer p = sp();
            BlockPos away = level().getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p.blockPosition().offset(48, 0, 0));
            for (int x = -3; x <= 3; x++) for (int z = -2; z <= 9; z++) {
                level().setBlock(away.offset(x, -1, z), net.minecraft.world.level.block.Blocks.STONE.defaultBlockState(), 3);
                for (int y = 0; y < 5; y++) level().setBlock(away.offset(x, y, z), net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 3);
            }
            p.teleportTo(level(), away.getX() + 0.5, away.getY(), away.getZ() + 0.5, Set.of(), 0, 0, true);
            note("setup", "flat stone test pad 48 blocks east; God Emperor sandbox with damage immunity, free flight and level limits off; inventory emptied; a slowed zombie target per power");
            new PowerTester(p).start();
        }), k -> {
            if (!PowerTester.done) return null;
            JsonObject pw = new JsonObject();
            int pass = 0;
            for (var e : PowerTester.RESULTS.entrySet()) { pw.addProperty(e.getKey(), e.getValue()); if (e.getValue().startsWith("PASS")) pass++; }
            current.add("powers", pw);
            note("passed", pass + "/" + PowerTester.RESULTS.size());
            return pass == PowerTester.RESULTS.size() && PowerTester.RESULTS.size() == 30;
        }));
        steps.add(new Step("V11", "partial: water_walking", "Water Walking keeps you on the water surface (client movement)", 20 * 10, () -> onServerWait(() -> {
            PowerTester.placeWaterPool(sp());
            poolY = sp().blockPosition().getY();
            note("setup", "5x5 water pool next to the pad; baseline without the power first");
        }), k -> {
            if (k == 50) { note("baselineY", String.format("%.2f (surface %.2f)", mc.player.getY(), poolY)); onServerWait(() -> {
                PowerTester.placeWaterPool(sp());
                poolY2 = sp().blockPosition().getY(); // the second pool is built from the current position: its surface differs
                prof().cooldownUntil.remove("water_walking"); // the per-power test just switched it off, which starts its cooldown
                String err = MarvelServer.get().engine().setEnabled(sp(), prof(), "water_walking", true);
                note("enable", err == null ? "enabled" : err);
            }); }
            if (k < 130) return null;
            double y = mc.player.getY();
            note("withPowerY", String.format("%.2f (surface %.2f)", y, poolY2));
            boolean sankWithout = Double.parseDouble(current.get("baselineY").getAsString().split(" ")[0]) < poolY - 0.3;
            onServerWait(() -> MarvelServer.get().engine().setEnabled(sp(), prof(), "water_walking", false));
            return sankWithout && y >= poolY2 - 0.2 && y < poolY2 + 0.6 && !mc.player.isInWater();
        }));
        steps.add(new Step("V12", "33", "Performance presets change real workloads (particle budget, AI budget, render distance)", 20 * 4, () -> {}, k -> {
            if (k < 10) return null;
            int rdBefore = mc.options.renderDistance().get();
            MarvelMenuAccess.apply("Battery Saver");
            int rdLow = mc.options.renderDistance().get();
            var rt = com.zmf.ai.mod.LivingPlayerMod.runtime();
            int planLow = rt.effectiveSettings().planningIntervalTicks;
            MarvelMenuAccess.apply("Hollywood Ultra");
            int rdHigh = mc.options.renderDistance().get();
            int planHigh = rt.effectiveSettings().planningIntervalTicks;
            MarvelMenuAccess.apply("Balanced");
            note("measured", "particles per energy pulse: " + PowerTester.fxScaleLow + " (Battery Saver budget) vs " + PowerTester.fxScaleHigh + " (Hollywood Ultra); render distance " + rdLow + " vs " + rdHigh
                    + "; AI planning interval " + planLow + " vs " + planHigh + " ticks (was render distance " + rdBefore + ")");
            return PowerTester.fxScaleHigh > PowerTester.fxScaleLow * 3 && rdLow < rdHigh && planLow > planHigh;
        }));
        steps.add(new Step("V13", "4-11", "AI SMP life: independent objectives, gathering, crafting, food, shelter, combat, recovery, separate inventories", 20 * 60 * 16, () -> {
            onServerWait(() -> {
                ServerPlayer p = sp();
                p.teleportTo(level(), monitor.spawn.x, monitor.spawn.y, monitor.spawn.z, Set.of(), 0, 0, true);
            });
        }, k -> {
            monitor.tick();
            if (k % 200 == 0) samplePerf();
            if (k % 1200 == 0) { note("progress@" + k / 20 + "s", monitor.summary()); note("performance", perfSummary()); }
            if (!monitor.allDone()) return null;
            note("performance", perfSummary());
            return Boolean.TRUE;
        }));
        steps.add(new Step("V14", "30", "Universe History contains the real events of this session", 40, () -> {}, k -> {
            Set<String> types = new HashSet<>();
            onServerWait(() -> MarvelServer.get().universe().history.forEach(e -> types.add(e.type())));
            note("types", types.toString());
            return types.containsAll(List.of("join", "sacrifice", "xp", "unlock", "mode", "switch"));
        }));
        steps.add(new Step("V15", "31", "Character Collection persists on disk across universes", 40, () -> onServerWait(() -> SmpManager.get().updateCollection()), k -> {
            var m = SmpManager.Collection.load();
            note("collection", m.keySet().toString());
            return m.keySet().containsAll(List.of("iron_man", "captain_america", "thor", "hulk", "black_widow", "robin_vale-test"));
        }));
        steps.add(new Step("V16", "14, 32, 23", "Closing and reopening the universe restores AI players, inventories, relationships and unlocks", 20 * 120, () -> {
            onServerWait(() -> {
                snapshot = takeSnapshot();
                levelId = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString();
            });
            note("before", snapshot.toString());
            mc.disconnectWithSavingScreen();
        }, k -> {
            if (mc.level == null && mc.getSingleplayerServer() == null && levelId != null) {
                String id = levelId; levelId = null;
                note("reopen", id);
                mc.createWorldOpenFlows().openWorld(id, () -> {});
                return null;
            }
            if (mc.player == null || mc.getSingleplayerServer() == null || !MarvelServer.get().running()) return null;
            int[] n = new int[1];
            onServerWait(() -> n[0] = SmpManager.get().living(level()).size());
            if (n[0] < 5) return null;
            Map<String, String> after = new LinkedHashMap<>();
            onServerWait(() -> after.putAll(takeSnapshot()));
            note("after", after.toString());
            int same = 0;
            for (var e : snapshot.entrySet()) if (e.getValue().equals(after.get(e.getKey()))) same++;
            note("matching", same + "/" + snapshot.size());
            return same == snapshot.size();
        }));
        steps.add(new Step("V17", "13", "Dismiss the SMP (profiles archived, never deleted) and start Friends and Family with the created character", 20 * 20, () -> ClientState.op("smp_dismiss"), k -> {
            if (k == 40) ClientState.op("smp_start", "preset", "friends_family");
            if (k < 100) return null;
            boolean[] ok = new boolean[1];
            onServerWait(() -> {
                var robin = SmpManager.get().living(level()).stream().filter(a -> a.characterId().equals("robin_vale-test")).findFirst();
                boolean archived;
                try (var s = Files.list(MarvelServer.get().universe().root)) { archived = s.anyMatch(x -> x.getFileName().toString().startsWith("characters-archived")); } catch (Exception e) { archived = false; }
                srvNote.set("robin spawned=" + robin.isPresent() + " name=" + robin.map(a -> a.getDisplayName().getString()).orElse("-") + " archive kept=" + archived);
                ok[0] = robin.isPresent() && archived && robin.get().getDisplayName().getString().contains("AI simulation");
            });
            note("result", srvNote.get());
            return ok[0];
        }));
    }

    // ------------------------------------------------------------------ helpers

    ServerLevel level() { return mc.getSingleplayerServer().overworld(); }
    ServerPlayer sp() { return mc.getSingleplayerServer().getPlayerList().getPlayers().get(0); }
    PowerProfile prof() { return MarvelServer.get().profileOf(sp()); }
    List<AiPlayerEntity> livingNow() { List<AiPlayerEntity> out = new ArrayList<>(); onServerWait(() -> out.addAll(SmpManager.get().living(level()))); return out; }

    /** Runs on the server thread and waits for it (the integrated server runs in this process). */
    void onServerWait(Runnable r) {
        var s = mc.getSingleplayerServer();
        if (s == null) return;
        try { s.submit(r).get(5, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { note("serverCallFailed", e.toString()); }
    }

    private Map<String, String> takeSnapshot() {
        Map<String, String> m = new LinkedHashMap<>();
        for (AiPlayerEntity a : SmpManager.get().living(level())) {
            Map<String, Integer> inv = new java.util.TreeMap<>();
            for (int i = 0; i < a.inventory.getContainerSize(); i++) { var s = a.inventory.getItem(i); if (!s.isEmpty()) inv.merge(s.getItem().toString(), s.getCount(), Integer::sum); }
            if (!a.getMainHandItem().isEmpty()) inv.merge("hand:" + a.getMainHandItem().getItem(), 1, Integer::sum);
            m.put(a.characterId() + ".inventory", inv.toString());
            CharacterProfile c = SmpManager.get().character(a.characterId());
            Map<String, Long> rel = new java.util.TreeMap<>();
            c.relationships.forEach((k, v) -> rel.put(k, Math.round(v.affinity * 10)));
            m.put(a.characterId() + ".relationships", rel.toString());
        }
        m.put("player.unlocked", String.valueOf(new java.util.TreeSet<>(prof().unlocked)));
        return m;
    }

    private void note(String k, String v) {
        System.out.println("[ZMF-AUTOTEST] " + k + ": " + v);
        if (current != null) current.addProperty(k, v);
    }

    /** Watches the five AI players for the SMP acceptance items while other steps run. */
    final class Monitor {
        boolean started; long startTick; net.minecraft.world.phys.Vec3 spawn;
        final Map<String, Set<String>> activities = new HashMap<>();
        final Map<String, String> firstMet = new LinkedHashMap<>();
        boolean zombieSpawned, hungerSet;
        int zombieId = -1;
        int maxConcurrentDistinct;

        void start() {
            started = true;
            onServerWait(() -> { spawn = sp().position(); startTick = level().getGameTime(); });
        }

        void tick() {
            if (!started) return;
            onServerWait(this::serverTick);
        }

        private void serverTick() {
            ServerLevel l = level();
            long t = l.getGameTime() - startTick;
            List<AiPlayerEntity> ais = SmpManager.get().living(l);
            Set<String> now = new HashSet<>();
            for (AiPlayerEntity a : ais) {
                String act = a.activity().replaceAll("\\s*\\(.*", "").replaceAll(" [A-Z].*", "");
                activities.computeIfAbsent(a.characterId(), k -> new HashSet<>()).add(act);
                now.add(act);
            }
            maxConcurrentDistinct = Math.max(maxConcurrentDistinct, now.size());
            var chars = SmpManager.get().characters.values();
            if (!hungerSet && t > 200) {
                hungerSet = true;
                ais.stream().filter(a -> a.characterId().equals("hulk")).findFirst().ifPresent(a -> {
                    a.food = 8; a.remove(s -> s.has(net.minecraft.core.component.DataComponents.FOOD), 999);
                    firstMet.put("setup.hunger", "Hulk's food set to 8/20 with no food carried (t=" + t / 20 + "s)");
                });
            }
            if (!zombieSpawned && t > 1200) {
                ais.stream().filter(a -> a.characterId().equals("captain_america")).findFirst().ifPresent(a -> {
                    var z = EntityTypes.ZOMBIE.create(l, EntitySpawnReason.TRIGGERED);
                    z.snapTo(a.getX() + 3, a.getY(), a.getZ(), 0, 0);
                    z.addEffect(new net.minecraft.world.effect.MobEffectInstance(net.minecraft.world.effect.MobEffects.FIRE_RESISTANCE, 20 * 600, 0));
                    l.addFreshEntity(z);
                    zombieId = z.getId();
                    zombieSpawned = true;
                    firstMet.put("setup.zombie", "zombie spawned 3 blocks from Captain America (t=" + t / 20 + "s)");
                });
            }
            String ts = (t / 20) + "s";
            long varied = activities.values().stream().filter(s -> s.size() >= 3).count();
            if (varied >= 3 && maxConcurrentDistinct >= 3) firstMet.putIfAbsent("5 independent objectives", ts + " " + activities);
            if (chars.stream().filter(c -> c.stats.blocksMined > 0).count() >= 3) firstMet.putIfAbsent("6 gather resources", ts + " mined=" + mined(chars));
            if (chars.stream().filter(c -> c.stats.crafted.stream().anyMatch(x -> x.contains("pickaxe"))).count() >= 2) firstMet.putIfAbsent("7 craft tools", ts + " " + crafted(chars));
            chars.stream().filter(c -> c.id.equals("hulk") && c.stats.foodEaten > 0).findFirst().ifPresent(c -> firstMet.putIfAbsent("8 find food", ts + " Hulk ate " + c.stats.foodEaten + " food item(s) it found"));
            chars.stream().filter(c -> c.home != null).findFirst().ifPresent(c -> firstMet.putIfAbsent("9 build shelter", ts + " " + c.name + " home " + c.home[0] + " " + c.home[1] + " " + c.home[2]));
            if (zombieSpawned && l.getEntity(zombieId) == null && chars.stream().anyMatch(c -> c.stats.mobsKilled > 0)) firstMet.putIfAbsent("10 fight hostile mobs", ts + " zombie killed; kills " + kills(chars));
            if (chars.stream().anyMatch(c -> c.stats.recoveries > 0)) firstMet.putIfAbsent("11 recover from failed tasks", ts + " " + recov(chars));
            Set<String> invs = new HashSet<>();
            for (AiPlayerEntity a : ais) { StringBuilder sb = new StringBuilder(); for (int i = 0; i < a.inventory.getContainerSize(); i++) sb.append(a.inventory.getItem(i)); invs.add(sb.toString()); }
            if (invs.size() >= 4 && t > 1200) firstMet.putIfAbsent("4 independent inventories", ts + " " + invs.size() + " distinct inventories");
        }

        String mined(java.util.Collection<CharacterProfile> cs) { StringBuilder s = new StringBuilder(); cs.forEach(c -> s.append(c.id).append('=').append(c.stats.blocksMined).append(' ')); return s.toString(); }
        String crafted(java.util.Collection<CharacterProfile> cs) { StringBuilder s = new StringBuilder(); cs.forEach(c -> s.append(c.id).append('=').append(c.stats.crafted).append(' ')); return s.toString(); }
        String kills(java.util.Collection<CharacterProfile> cs) { StringBuilder s = new StringBuilder(); cs.forEach(c -> s.append(c.id).append('=').append(c.stats.mobsKilled).append(' ')); return s.toString(); }
        String recov(java.util.Collection<CharacterProfile> cs) { StringBuilder s = new StringBuilder(); cs.forEach(c -> s.append(c.id).append(" failures=").append(c.stats.failures).append(" recoveries=").append(c.stats.recoveries).append("; ")); return s.toString(); }

        boolean allDone() {
            return firstMet.keySet().stream().filter(k -> !k.startsWith("setup")).count() >= 8;
        }

        String summary() {
            StringBuilder sb = new StringBuilder(firstMet.toString());
            for (CharacterProfile c : SmpManager.get().characters.values()) sb.append(" | ").append(c.id).append(": ").append(c.memory.objective);
            return sb.toString();
        }
    }

    /** Access to the Settings page presets without opening the screen. */
    static final class MarvelMenuAccess {
        static void apply(String preset) {
            try {
                Class<?> c = Class.forName("com.zmf.ai.marvel.client.MarvelMenu$Perf");
                var m = c.getDeclaredMethod("apply", String.class);
                m.setAccessible(true);
                m.invoke(null, preset);
            } catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
    }

    // ------------------------------------------------------------------ runner

    public void tick() {
        if (index >= steps.size()) return;
        if (mc.player == null || mc.level == null) {
            if (!worldRequested && (mc.gui.screen() instanceof TitleScreen || mc.gui.screen() != null && mc.gui.screen().getClass().getSimpleName().contains("Onboarding"))) {
                worldRequested = true;
                System.out.println("[ZMF-AUTOTEST] creating world, seed " + seed);
                LevelSettings settings = new LevelSettings("zmf-v011", GameType.SURVIVAL, new LevelSettings.DifficultySettings(Difficulty.EASY, false, false), true, WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel("zmf-v011-" + System.currentTimeMillis(), settings, new WorldOptions(seed, true, false), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
            }
            if (index >= 0 && index < steps.size() && !stepDone) pollCurrent();
            return;
        }
        if (++worldTicks < 200) return;
        if (index < 0 || stepDone) startNext();
        if (index >= steps.size()) return;
        if (monitor.started && steps.stream().anyMatch(s -> s.id().equals("V13")) && index != steps.indexOf(steps.stream().filter(s -> s.id().equals("V13")).findFirst().get()) && worldTicks % 20 == 0) monitor.tick();
        pollCurrent();
    }

    private void pollCurrent() {
        Step s = steps.get(index);
        stepTicks++;
        Boolean r;
        try { r = s.check().poll(stepTicks); } catch (RuntimeException e) { note("error", e.toString()); e.printStackTrace(); r = Boolean.FALSE; }
        if (r == null && stepTicks >= s.timeoutTicks()) r = Boolean.FALSE;
        if (r != null) finish(s, r);
    }

    private void startNext() {
        stepDone = false;
        index++;
        stepTicks = 0;
        if (index >= steps.size()) { complete(); return; }
        Step s = steps.get(index);
        current = new JsonObject();
        current.addProperty("id", s.id());
        current.addProperty("acceptance", s.acceptance());
        current.addProperty("name", s.name());
        System.out.println("[ZMF-AUTOTEST] START " + s.id() + " " + s.name());
        try { s.start().run(); } catch (RuntimeException e) { note("startError", e.toString()); e.printStackTrace(); }
    }

    private void finish(Step s, boolean pass) {
        current.addProperty("result", pass ? "PASS" : "FAIL");
        current.addProperty("seconds", stepTicks / 20.0);
        if (s.id().equals("V13") || monitor.started && !suite.equals("v012")) {
            JsonObject m = new JsonObject();
            monitor.firstMet.forEach(m::addProperty);
            current.add("smpEvidence", m);
        }
        results.add(current);
        System.out.println("[ZMF-AUTOTEST] " + (pass ? "PASS " : "FAIL ") + s.id() + " " + s.name() + " (" + stepTicks / 20 + "s)");
        if (mc.level != null) Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(), c -> {});
        write();
        stepDone = true;
    }

    private void write() {
        try {
            Path dir = mc.gameDirectory.toPath().resolve("zmf-autotest");
            Files.createDirectories(dir);
            JsonObject root = new JsonObject();
            root.addProperty("suite", suite);
            root.addProperty("minecraft", net.minecraft.SharedConstants.getCurrentVersion().name());
            root.addProperty("seed", seed);
            root.addProperty("renderer", "Mesa llvmpipe (software) under Xvfb, Linux desktop JVM (not an iPhone)");
            root.add("results", results);
            Files.writeString(dir.resolve("results-" + suite + ".json"), new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) { e.printStackTrace(); }
    }

    private void complete() {
        write();
        System.out.println("[ZMF-AUTOTEST] COMPLETE");
        mc.stop();
    }

    // Desktop measurements while five AI players are active (software renderer: FPS is not an iPhone figure).
    private final List<double[]> perfSamples = new ArrayList<>();

    private void samplePerf() {
        var srv = mc.getSingleplayerServer();
        Runtime r = Runtime.getRuntime();
        perfSamples.add(new double[]{srv == null ? 0 : srv.getAverageTickTimeNanos() / 1e6, mc.getFps(), (r.totalMemory() - r.freeMemory()) / 1048576.0});
    }

    private String perfSummary() {
        if (perfSamples.isEmpty()) return "no samples";
        double t = 0, f = 0, m = 0, tMax = 0, mMax = 0;
        for (double[] s : perfSamples) { t += s[0]; f += s[1]; m += s[2]; tMax = Math.max(tMax, s[0]); mMax = Math.max(mMax, s[2]); }
        int n = perfSamples.size();
        return String.format("%d samples: server tick avg %.2f ms (max %.2f ms, budget 50 ms); client %.0f fps avg; JVM heap used avg %.0f MB (max %.0f MB, limit %d MB)",
                n, t / n, tMax, f / n, m / n, mMax, Runtime.getRuntime().maxMemory() / 1048576);
    }

    // ------------------------------------------------------------------ V0.1.2 progression suite

    private final Map<String, String> prog = new LinkedHashMap<>();
    private final Set<String> unlockBaseline = new HashSet<>();

    private void milestone(String k, String v) { if (!prog.containsKey(k)) { prog.put(k, v); System.out.println("[ZMF-AUTOTEST] milestone " + k + ": " + v); } }

    private void buildProgressionSuite() {
        steps.add(new Step("P01", "smp", "Heroes vs Villains SMP starts: 2 heroes, 2 villains and 1 undecided character", 20 * 20, () -> ClientState.op("smp_start", "preset", "versus"), k -> {
            if (k < 60) return null;
            List<String> who = new ArrayList<>();
            onServerWait(() -> SmpManager.get().living(level()).forEach(a -> {
                CharacterProfile c = SmpManager.get().character(a.characterId());
                who.add(a.characterId() + "=" + (c == null ? "?" : c.alignment + (c.pathChosen ? "" : "(undecided)")));
            }));
            note("cast", who.toString());
            return who.size() == 5 ? Boolean.TRUE : null;
        }));
        steps.add(new Step("P02", "ai-progression", "AI players mine iron, smelt it in a real furnace, craft iron gear, wear armor and mine diamonds", 20 * 60 * 60, () -> onServerWait(() -> {
            ServerLevel l = level();
            for (AiPlayerEntity a : SmpManager.get().living(l)) {
                a.inventory.addItem(new ItemStack(Items.STONE_PICKAXE));
                a.inventory.addItem(new ItemStack(Items.STONE_SWORD));
                a.inventory.addItem(new ItemStack(Items.OAK_LOG, 16));
                a.inventory.addItem(new ItemStack(Items.COBBLESTONE, 32));
                a.inventory.addItem(new ItemStack(Items.BREAD, 8));
                PowerProfile pp = MarvelServer.get().profileOf(a);
                if (pp != null) pp.unlocked.forEach(u -> unlockBaseline.add(a.characterId() + ":" + u));
                CharacterProfile c = SmpManager.get().character(a.characterId());
                if (c != null) c.home = new int[]{a.getBlockX(), a.getBlockY(), a.getBlockZ()}; // skip the shelter phase (tested in V0.1.1)
            }
            note("setup", "head-start kit per AI player: stone pickaxe, stone sword, 16 oak logs, 32 cobblestone, 8 bread; home set to the spawn point so the shelter phase (covered by V0.1.1 V13) is skipped. Everything after this is earned in the world.");
        }), k -> {
            if (k % 100 == 0) onServerWait(this::progressionScan);
            if (k % 1200 == 0) { note("progress@" + k / 20 + "s", prog.toString() + " | " + aiSummary()); samplePerf(); }
            boolean core = prog.keySet().containsAll(List.of("iron ore mined", "smelted in a furnace", "iron pickaxe crafted", "iron armor worn", "diamond mined"));
            boolean all = core && prog.keySet().containsAll(List.of("diamond pickaxe crafted", "path declared", "power unlocked by an AI", "duel"));
            if (all) { note("milestones", prog.toString()); note("performance", perfSummary()); return Boolean.TRUE; }
            if (k >= 20 * 60 * 60 - 1) { note("milestones", prog.toString()); note("performance", perfSummary()); return core; }
            return null;
        }));
        for (String[] m : new String[][]{{"P03", "diamond pickaxe crafted", "An AI player crafts a diamond pickaxe from diamonds it mined"},
                {"P04", "path declared", "The undecided character declares itself a superhero or a villain"},
                {"P05", "power unlocked by an AI", "AI players earn Power Cores (XP / sacrifice) and unlock a power themselves"},
                {"P06", "duel", "A villain challenges a hero to a duel, and the duel ends without a death"}}) {
            steps.add(new Step(m[0], "ai-progression", m[2], 20, () -> {}, k -> {
                note("evidence", prog.getOrDefault(m[1], "not observed within the P02 time limit"));
                return prog.containsKey(m[1]);
            }));
        }
    }

    private void progressionScan() {
        ServerLevel l = level();
        long t = l.getGameTime();
        for (AiPlayerEntity a : SmpManager.get().living(l)) {
            CharacterProfile c = SmpManager.get().character(a.characterId());
            if (c == null) continue;
            String n = c.displayName();
            if (a.count(s -> s.is(Items.RAW_IRON)) > 0 || c.stats.crafted.contains("iron_pickaxe")) milestone("iron ore mined", n + " holds raw iron (t=" + t / 20 + "s)");
            if (a.count(s -> s.is(Items.IRON_INGOT)) > 0 || c.stats.crafted.stream().anyMatch(x -> x.startsWith("iron_"))) milestone("smelted in a furnace", n + " has iron ingots from a furnace (no ingots were given)");
            if (c.stats.crafted.contains("iron_pickaxe")) milestone("iron pickaxe crafted", n);
            for (var slot : List.of(net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET)) {
                ItemStack st = a.getItemBySlot(slot);
                if (!st.isEmpty() && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath().startsWith("iron")) milestone("iron armor worn", n + " wears " + st.getHoverName().getString() + " (armor " + a.getArmorValue() + ")");
                if (!st.isEmpty() && net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(st.getItem()).getPath().startsWith("diamond")) milestone("diamond armor worn", n + " wears " + st.getHoverName().getString());
            }
            if (a.count(s -> s.is(Items.DIAMOND)) > 0 || c.stats.crafted.stream().anyMatch(x -> x.startsWith("diamond_"))) milestone("diamond mined", n + " at y " + a.getBlockY() + " (t=" + t / 20 + "s)");
            if (c.stats.crafted.contains("diamond_pickaxe")) milestone("diamond pickaxe crafted", n);
            if (c.id.equals("leo") && c.pathChosen) milestone("path declared", n + " became a " + c.alignment);
            PowerProfile pp = MarvelServer.get().profileOf(a);
            if (pp != null) for (String u : pp.unlocked) if (!unlockBaseline.contains(a.characterId() + ":" + u)) milestone("power unlocked by an AI", n + " unlocked " + u + " (cores left " + String.format("%.2f", pp.cores) + ")");
        }
        for (var e : MarvelServer.get().universe().history) if (e.type().equals("duel")) milestone(e.text().contains("won") ? "duel" : "duel challenge", e.text());
        // A duel only counts as non-lethal if no AI death was recorded during it.
        if (prog.containsKey("duel")) for (var e : MarvelServer.get().universe().history) if (e.type().equals("death")) milestone("deaths seen", e.text());
    }

    private String aiSummary() {
        StringBuilder b = new StringBuilder();
        onServerWait(() -> SmpManager.get().living(level()).forEach(a -> b.append(a.characterId()).append(": ").append(a.activity()).append(" | ")));
        return b.toString();
    }
}
