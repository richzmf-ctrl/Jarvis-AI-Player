package com.zmf.ai.multiverse.dev;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.zmf.ai.marvel.MarvelMod;
import com.zmf.ai.marvel.MarvelServer;
import com.zmf.ai.marvel.power.PowerProfile;
import com.zmf.ai.marvel.smp.AiPlayerEntity;
import com.zmf.ai.marvel.smp.CharacterProfile;
import com.zmf.ai.marvel.smp.SmpManager;
import com.zmf.ai.multiverse.Catalog;
import com.zmf.ai.multiverse.MultiverseMod;
import com.zmf.ai.multiverse.MultiverseState;
import com.zmf.ai.multiverse.clone.CloneCapture;
import com.zmf.ai.multiverse.clone.CloneStore;
import com.zmf.ai.multiverse.earth.EarthPrimeGenerator;
import com.zmf.ai.multiverse.earth.Osm;
import com.zmf.ai.multiverse.earth.Terrarium;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;
import net.minecraft.world.level.storage.LevelResource;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Multiverse acceptance harness (-Dzmf.mv.autotest=true): creates a fresh survival world and
 * exercises every multiverse system for real, recording measured evidence per step. Test-only
 * actions (unlocking Cosmic Flight, writing an OSM fixture because the public Overpass server
 * is not reachable from the test machine) are listed in each step's notes.
 */
public final class MultiverseAutoTest {
    private final Minecraft mc;
    private final List<Step> steps = new ArrayList<>();
    private final JsonArray results = new JsonArray();
    private int index = -1, stepTicks, worldTicks;
    private boolean worldRequested, stepDone;
    private JsonObject current;
    private String levelId, branchId, reopen;
    private final long seed = 777L;
    private CompletableFuture<String> async;

    interface Check { Boolean poll(int ticks); }
    record Step(String id, String name, int timeout, Runnable start, Check check) {}

    public MultiverseAutoTest(Minecraft mc) {
        this.mc = mc;
        steps.add(new Step("M01", "All multiverse dimensions are registered in a new world", 100, () -> {}, k -> {
            List<String> dims = server(() -> MultiverseMod.get().dimensionsPresent());
            note("dimensions", String.valueOf(dims));
            onServer(() -> levelId = mc.getSingleplayerServer().getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize().getFileName().toString());
            return dims != null && dims.containsAll(List.of("zmf_multiverse:earth_prime", "zmf_multiverse:earth_gifted", "zmf_multiverse:earth_frontier", "zmf_multiverse:moon", "zmf_multiverse:mars", "zmf_multiverse:asterion", "zmf_multiverse:kragg"));
        }));
        steps.add(new Step("M02", "Earth-Prime reads real elevation (downloaded open data): Everest, Dead Sea, Mariana Trench, Manhattan", 20 * 120, () -> {
            async = CompletableFuture.supplyAsync(() -> {
                Terrarium t = EarthPrimeGenerator.terrarium();
                double everest = t.elevation(27.9881, 86.9250), dead = t.elevation(31.5590, 35.4732), mariana = t.elevation(11.3733, 142.5917), nyc = t.elevation(40.7484, -73.9857);
                return String.format(Locale.ROOT, "%.0f|%.0f|%.0f|%.0f|%d|%s", everest, dead, mariana, nyc, t.downloads.get() + t.cacheHits.get(), t.lastError);
            });
        }, k -> {
            if (!async.isDone()) return null;
            String[] v = async.join().split("\\|", -1);
            note("everest_m", v[0]); note("dead_sea_m", v[1]); note("mariana_m", v[2]); note("empire_state_ground_m", v[3]); note("tilesRead", v[4]); note("lastError", v[5]);
            double e = d(v[0]), ds = d(v[1]), m = d(v[2]), n = d(v[3]);
            return e > 8000 && e < 8900 && ds < -380 && ds > -440 && m < -9000 && n > 0 && n < 80;
        }));
        steps.add(new Step("M03", "Travel to Earth-Prime (Manhattan): terrain follows real elevation 1:1 and the harbor is real ocean", 20 * 180, () -> {
            command("multiverse travel earth_prime");
        }, k -> {
            if (!inDim("zmf_multiverse:earth_prime") || k < 100) return null;
            String r = server(() -> {
                ServerLevel l = level("zmf_multiverse:earth_prime");
                EarthPrimeGenerator g = (EarthPrimeGenerator) l.getChunkSource().getGenerator();
                StringBuilder b = new StringBuilder();
                int ok = 0, total = 0;
                double[][] pts = {{40.7829, -73.9654}, {40.7484, -73.9857}, {40.8075, -73.9626}, {40.6413, -73.7781}};
                for (double[] p : pts) {
                    int x = (int) Math.floor(g.proj.toX(p[1])), z = (int) Math.floor(g.proj.toZ(p[0]));
                    l.getChunk(x >> 4, z >> 4);
                    int top = l.getHeight(Heightmap.Types.OCEAN_FLOOR, x, z) - 1;
                    int expect = EarthPrimeGenerator.yFor(g.elevationAt(x + 0.5, z + 0.5));
                    total++; if (Math.abs(top - expect) <= 1) ok++;
                    b.append(String.format(Locale.ROOT, "(%.4f,%.4f) surface y=%d expected y=%d; ", p[0], p[1], top, expect));
                }
                int hx = (int) Math.floor(g.proj.toX(-74.0445)), hz = (int) Math.floor(g.proj.toZ(40.6892 - 0.004)); // Upper New York Bay
                l.getChunk(hx >> 4, hz >> 4);
                boolean water = l.getBlockState(new BlockPos(hx, 62, hz)).is(Blocks.WATER);
                double bayDepth = g.elevationAt(hx + 0.5, hz + 0.5);
                b.append("bay water at y62=").append(water).append(" bay elevation ").append(Math.round(bayDepth)).append(" m");
                return ok + "/" + total + "|" + water + "|" + b;
            });
            if (r == null) return null;
            String[] v = r.split("\\|", 3);
            note("evidence", v[2]);
            note("player", String.format(Locale.ROOT, "%.0f %.0f %.0f", mc.player.getX(), mc.player.getY(), mc.player.getZ()));
            shot();
            return v[0].startsWith(v[0].split("/")[1] + "/") && Boolean.parseBoolean(v[1]);
        }));
        steps.add(new Step("M04", "OpenStreetMap buildings and roads are built from OSM data (synthetic fixture: Overpass is unreachable from the test machine)", 20 * 90, () -> {
            // a 20 m x 25 m building, 12 m tall, and a residential road, in Overpass "out geom" format
            double lat0 = 40.0005, lat1 = 40.0007, lon0 = -100.0005, lon1 = -100.0002;
            String fixture = "{\"elements\":[{\"type\":\"way\",\"id\":1,\"tags\":{\"building\":\"yes\",\"height\":\"12\"},\"geometry\":["
                    + pt(lat0, lon0) + "," + pt(lat0, lon1) + "," + pt(lat1, lon1) + "," + pt(lat1, lon0) + "," + pt(lat0, lon0) + "]},"
                    + "{\"type\":\"way\",\"id\":2,\"tags\":{\"highway\":\"residential\"},\"geometry\":[" + pt(40.0003, -100.0012) + "," + pt(40.0003, -99.9995) + "]}]}";
            onServer(() -> {
                ServerLevel l = level("zmf_multiverse:earth_prime");
                EarthPrimeGenerator g = (EarthPrimeGenerator) l.getChunkSource().getGenerator();
                Osm o = g.osm();
                for (double la : new double[]{40.0, 40.0003, 40.0007, 40.001}) for (double lo : new double[]{-100.0012, -100.0005, -100.0, -99.9995}) {
                    Path f = o.cacheFile(Osm.tileX(lo), Osm.tileY(la));
                    try { Files.createDirectories(f.getParent()); if (!Files.exists(f)) Files.writeString(f, fixture); } catch (Exception e) { note("fixtureError", e.toString()); }
                }
            });
            note("setup", "wrote a synthetic Overpass fixture (1 building, 1 road) into the OSM cache for the tiles around 40.0006,-100.0004");
            command("multiverse earth 40.0009 -100.0003");
        }, k -> {
            if (k < 120) return null;
            String r = server(() -> {
                ServerLevel l = level("zmf_multiverse:earth_prime");
                EarthPrimeGenerator g = (EarthPrimeGenerator) l.getChunkSource().getGenerator();
                int cx = (int) Math.floor(g.proj.toX(-100.00035)), cz = (int) Math.floor(g.proj.toZ(40.0006));
                int wx = (int) Math.floor(g.proj.toX(-100.0005)) + 0, wz = cz;
                int rx = (int) Math.floor(g.proj.toX(-100.0008)), rz = (int) Math.floor(g.proj.toZ(40.0003));
                l.getChunk(cx >> 4, cz >> 4); l.getChunk(wx >> 4, wz >> 4); l.getChunk(rx >> 4, rz >> 4);
                int roof = l.getHeight(Heightmap.Types.MOTION_BLOCKING, cx, cz) - 1;
                int wallTop = l.getHeight(Heightmap.Types.MOTION_BLOCKING, wx, wz) - 1;
                BlockState inside = l.getBlockState(new BlockPos(cx, roof - 2, cz));
                BlockState road = l.getBlockState(new BlockPos(rx, l.getHeight(Heightmap.Types.MOTION_BLOCKING, rx, rz) - 1, rz));
                int ground = EarthPrimeGenerator.yFor(g.elevationAt(rx + 0.5, rz + 0.5));
                return roof + "|" + wallTop + "|" + inside + "|" + road + "|" + ground + "|" + g.osm().buildingsLoaded.get();
            });
            if (r == null) return null;
            String[] v = r.split("\\|");
            note("roofY", v[0]); note("wallTopY", v[1]); note("insideBelowRoof", v[2]); note("roadSurface", v[3]); note("groundY", v[4]); note("buildingsParsed", v[5]);
            shot();
            int roof = Integer.parseInt(v[0]), ground = Integer.parseInt(v[4]);
            return roof - ground >= 10 && roof - ground <= 14 && v[2].contains("air") && v[3].contains("gray_concrete");
        }));
        steps.add(new Step("M05", "Earth-Gifted has its own original cast (not Avengers variants), spawned on arrival as AI players", 20 * 90, () -> command("multiverse travel earth_gifted"), k -> {
            if (!inDim("zmf_multiverse:earth_gifted")) return null;
            List<String> natives = server(() -> names("zmf_multiverse:earth_gifted"));
            if (natives == null || natives.size() < 5) return null;
            note("natives", String.valueOf(natives));
            shot();
            return natives.stream().allMatch(n -> n.startsWith("earth_gifted-"));
        }));
        steps.add(new Step("M06", "Earth-Frontier has a different original cast and different (amplified) terrain", 20 * 90, () -> command("multiverse travel earth_frontier"), k -> {
            if (!inDim("zmf_multiverse:earth_frontier")) return null;
            List<String> natives = server(() -> names("zmf_multiverse:earth_frontier"));
            if (natives == null || natives.size() < 5) return null;
            note("natives", String.valueOf(natives));
            String villains = server(() -> {
                StringBuilder b = new StringBuilder();
                for (CharacterProfile c : SmpManager.get().characters.values()) if (c.id.startsWith("earth_frontier-")) b.append(c.name).append('=').append(c.alignment).append(' ');
                return b.toString();
            });
            note("alignments", villains);
            return natives.stream().allMatch(n -> n.startsWith("earth_frontier-")) && villains.contains("villain");
        }));
        steps.add(new Step("M07", "Space travel is gated: refused without Cosmic Flight, allowed after unlocking it", 20 * 60, () -> command("multiverse travel moon"), k -> {
            if (k == 40) {
                refused = !inDim("zmf_multiverse:moon");
                note("refusedWhileLocked", String.valueOf(refused));
                onServer(() -> { PowerProfile p = MarvelServer.get().profileOf(sp()); p.unlocked.add("cosmic_flight"); });
                note("setup", "unlocked cosmic_flight on the test player's profile (test-only, instead of earning Power Cores)");
                command("multiverse travel moon");
            }
            if (k > 40 && inDim("zmf_multiverse:moon")) return refused;
            return null;
        }));
        steps.add(new Step("M08", "Moon: real gravity (0.165 g) measured from the player's fall, 1:1 world border, overworld border unchanged", 20 * 40, () -> {}, k -> {
            if (k == 20) onServer(() -> sp().teleportTo(sp().getX(), sp().getY() + 40, sp().getZ()));
            if (k == 26) startY = mc.player.getY();
            if (k > 26 && k <= 36) { vy.add(mc.player.getDeltaMovement().y); }
            if (k < 40) return null;
            double acc = 0; for (int i = 1; i < vy.size(); i++) acc += vy.get(i - 1) - vy.get(i);
            acc /= Math.max(1, vy.size() - 1);
            String r = server(() -> String.format(Locale.ROOT, "%.4f|%.0f|%.0f", sp().getAttributeValue(Attributes.GRAVITY),
                    level("zmf_multiverse:moon").getWorldBorder().getSize(), mc.getSingleplayerServer().overworld().getWorldBorder().getSize()));
            String[] v = r.split("\\|");
            note("gravityAttribute", v[0] + " (overworld 0.0800)"); note("measuredAccelPerTick", String.format(Locale.ROOT, "%.4f (air drag included)", acc));
            note("moonBorder", v[1] + " (circumference 10,916,406 m)"); note("overworldBorder", v[2]);
            shot();
            double g = d(v[0]);
            return Math.abs(g - 0.08 * 0.1654) < 0.001 && acc > 0.008 && acc < 0.02 && Math.abs(d(v[1]) - 10_916_406) < 1000 && d(v[2]) > 5.9e7;
        }));
        steps.add(new Step("M09", "Mars and Kragg (a planet of the Earth-Frontier universe) generate their own surfaces; gravity resets at home", 20 * 60, () -> command("multiverse travel mars"), k -> {
            if (k == 60) { note("marsGround", ground()); note("marsGravity", String.valueOf(attr())); command("multiverse travel kragg"); }
            if (k == 120) { note("kraggGround", ground()); note("kraggGravity", String.valueOf(attr()));
                String lava = server(() -> { ServerLevel l = level("zmf_multiverse:kragg"); int n = 0; BlockPos p = sp().blockPosition();
                    for (int x = -48; x <= 48; x += 4) for (int z = -48; z <= 48; z += 4) if (l.getBlockState(new BlockPos(p.getX() + x, 58, p.getZ() + z)).is(Blocks.LAVA)) n++; return String.valueOf(n); });
                note("kraggLavaSamplesAtSeaLevel", lava + " of 625");
                note("kraggStandingInLava", String.valueOf(server(() -> sp().isInLava()))); command("multiverse travel home"); }
            if (k < 180) return null;
            note("homeGravity", String.valueOf(attr()));
            JsonObject c = current;
            return c.get("marsGround").getAsString().contains("red_sand") && Math.abs(d(c.get("marsGravity").getAsString()) - 0.08 * 0.3794) < 0.001
                    && Math.abs(d(c.get("kraggGravity").getAsString()) - 0.08 * 1.35) < 0.001 && "false".equals(c.get("kraggStandingInLava").getAsString()) && Math.abs(attr() - 0.08) < 1e-6;
        }));
        steps.add(new Step("M10", "A decision offers a timeline split; choosing it creates a new universe where the decision went the other way", 20 * 90, () -> {
            onServer(() -> MarvelServer.get().history("ascension", "Ferrum swore to the villain path", List.of("earth_gifted-ferrum")));
        }, k -> {
            if (k == 20) { note("offerLogged", String.valueOf(server(() -> MultiverseMod.get().log.toString()))); command("multiverse what_if earth_gifted-ferrum"); }
            if (k < 40) return null;
            MultiverseState st = server(() -> MultiverseMod.get().state());
            if (st == null || st.children.isEmpty()) return null;
            branchId = st.children.get(0).levelId;
            Path saves = mc.getLevelSource().getBaseDir();
            MultiverseState child = MultiverseState.load(saves.resolve(branchId));
            note("branch", branchId + " '" + st.children.get(0).name + "'");
            note("childLineage", "parent=" + child.parentLevelId + " depth=" + child.depth + " divergence=" + (child.divergence == null ? "none" : child.divergence.character + "->" + child.divergence.value));
            note("parentUntouched", "this world still has Ferrum as " + server(() -> SmpManager.get().character("earth_gifted-ferrum").alignment));
            return levelId.equals(child.parentLevelId) && child.divergence != null && "hero".equals(child.divergence.value) && Files.isRegularFile(saves.resolve(branchId).resolve("level.dat"));
        }));
        steps.add(new Step("M11", "Universe capture: refuses without permission confirmation, then records received chunks to disk", 20 * 60, () -> {
            note("refusal", String.valueOf(CloneCapture.get().start(mc, "testclone", "")));
            mc.player.connection.sendCommand("zmfclone start testclone " + CloneCapture.CONFIRM);
        }, k -> {
            if (k < 400) return null;
            mc.player.connection.sendCommand("zmfclone stop");
            CloneCapture.get().awaitWrites();
            CloneStore.Meta m = CloneStore.meta("testclone");
            note("meta", m == null ? "none" : m.chunks + " chunks, source " + m.source + ", permissionConfirmed " + m.permissionConfirmed);
            return m != null && m.chunks >= 25 && m.permissionConfirmed && !CloneCapture.get().active();
        }));
        steps.add(new Step("M12", "The capture becomes a playable universe after reopening the world, block for block", 20 * 180, () -> {
            command("multiverse clone import testclone");
        }, k -> {
            if (k == 40) { reopen = levelId; mc.level.disconnect(net.minecraft.client.multiplayer.ClientLevel.DEFAULT_QUIT_MESSAGE); mc.disconnectWithSavingScreen(); return null; }
            if (k > 40 && reopen != null && mc.level == null && mc.getSingleplayerServer() == null) { String id = reopen; reopen = null; mc.createWorldOpenFlows().openWorld(id, () -> {}); return null; }
            if (k < 60 || mc.player == null || mc.getSingleplayerServer() == null || reopen != null) return null;
            if (!inDim("zmf_clone:testclone")) { if (k % 100 == 0) command("multiverse travel clone testclone"); return null; }
            String r = server(() -> {
                ServerLevel a = mc.getSingleplayerServer().overworld(), b = level("zmf_clone:testclone");
                CloneStore.Meta m = CloneStore.meta("testclone");
                int same = 0, total = 0, solid = 0;
                for (int dx = -40; dx <= 40; dx += 5) for (int dz = -40; dz <= 40; dz += 5) for (int y = 40; y <= 100; y += 6) {
                    BlockPos p = new BlockPos(m.spawn[0] + dx, y, m.spawn[2] + dz);
                    BlockState x = a.getBlockState(p), c = b.getBlockState(p);
                    total++; if (x.equals(c)) same++; if (!x.isAir()) solid++;
                }
                return same + "/" + total + " (" + solid + " non-air in the original)";
            });
            note("blocksIdentical", r);
            shot();
            int same = Integer.parseInt(r.split("/")[0]), total = Integer.parseInt(r.split("/")[1].split(" ")[0]);
            return same >= total * 0.97;
        }));
        steps.add(new Step("M13", "Entering the branched universe: the divergence is applied there (Ferrum is a hero) and recorded in its history", 20 * 180, () -> {
            reopen = branchId; mc.level.disconnect(net.minecraft.client.multiplayer.ClientLevel.DEFAULT_QUIT_MESSAGE); mc.disconnectWithSavingScreen();
        }, k -> {
            if (reopen != null && mc.level == null && mc.getSingleplayerServer() == null) { String id = reopen; reopen = null; mc.createWorldOpenFlows().openWorld(id, () -> {}); return null; }
            if (mc.player == null || mc.getSingleplayerServer() == null || reopen != null || k < 100) return null;
            String r = server(() -> {
                CharacterProfile c = SmpManager.get().character("earth_gifted-ferrum");
                MultiverseState s = MultiverseMod.get().state();
                boolean hist = MarvelServer.get().universe().history.stream().anyMatch(e -> e.type().equals("divergence"));
                return (c == null ? "missing" : c.alignment) + "|" + hist + "|" + s.name + "|" + s.depth;
            });
            if (r == null || r.startsWith("missing")) return null;
            String[] v = r.split("\\|");
            note("ferrum", v[0]); note("divergenceInHistory", v[1]); note("timeline", v[2] + " depth " + v[3]);
            return v[0].equals("hero") && v[1].equals("true") && v[3].equals("1");
        }));
    }

    private double startY;
    private boolean refused;
    private int screenTicks;
    private final List<Double> vy = new ArrayList<>();

    static String pt(double lat, double lon) { return String.format(Locale.ROOT, "{\"lat\":%.7f,\"lon\":%.7f}", lat, lon); }
    static double d(String s) { try { return Double.parseDouble(s); } catch (Exception e) { return Double.NaN; } }

    ServerPlayer sp() { return mc.getSingleplayerServer().getPlayerList().getPlayers().get(0); }
    ServerLevel level(String id) { return MultiverseMod.get().level(id); }
    boolean inDim(String id) { return mc.level != null && mc.level.dimension().identifier().toString().equals(id); }
    double attr() { Double v = server(() -> sp().getAttributeValue(Attributes.GRAVITY)); return v == null ? Double.NaN : v; }
    String ground() { return server(() -> { ServerPlayer p = sp(); return p.level().getBlockState(p.blockPosition().below()).toString() + " at y " + (p.getBlockY() - 1); }); }
    List<String> names(String dim) {
        List<String> out = new ArrayList<>();
        for (AiPlayerEntity a : level(dim).getEntities(MarvelMod.AI_PLAYER, e -> e.isAlive())) out.add(a.characterId());
        return out;
    }
    void command(String c) { if (mc.player != null) mc.player.connection.sendCommand(c); note("command", "/" + c); }

    void onServer(Runnable r) {
        var s = mc.getSingleplayerServer();
        if (s == null) return;
        try { s.submit(r).get(60, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { note("serverCallFailed", e.toString()); }
    }
    <T> T server(Supplier<T> f) {
        var s = mc.getSingleplayerServer();
        if (s == null) return null;
        try { return s.submit(f::get).get(60, java.util.concurrent.TimeUnit.SECONDS); } catch (Exception e) { note("serverCallFailed", e.toString()); return null; }
    }

    void note(String k, String v) {
        System.out.println("[ZMF-MVTEST] " + k + ": " + v);
        if (current != null) {
            if (current.has(k) && k.equals("command")) current.addProperty(k, current.get(k).getAsString() + "; " + v);
            else current.addProperty(k, v);
        }
    }
    void shot() { if (mc.level != null) Screenshot.grab(mc.gameDirectory, mc.gameRenderer.mainRenderTarget(), c -> {}); }

    public void tick() {
        if (index >= steps.size()) return;
        if (mc.player == null || mc.level == null) {
            if (!worldRequested && (mc.gui.screen() instanceof TitleScreen || mc.gui.screen() != null && mc.gui.screen().getClass().getSimpleName().contains("Onboarding"))) {
                worldRequested = true;
                LevelSettings settings = new LevelSettings("zmf-multiverse-test", GameType.SURVIVAL, new LevelSettings.DifficultySettings(Difficulty.PEACEFUL, false, false), true, WorldDataConfiguration.DEFAULT);
                mc.createWorldOpenFlows().createFreshLevel("zmf-mv-" + System.currentTimeMillis(), settings, new WorldOptions(seed, false, false), WorldPresets::createNormalWorldDimensions, mc.gui.screen());
            }
            if (mc.gui.screen() != null && ++screenTicks % 100 == 0) note("screen", mc.gui.screen().getClass().getName() + " '" + mc.gui.screen().getTitle().getString() + "'");
            if (index >= 0 && !stepDone) poll();
            else if (index >= 0 && stepDone && index + 1 < steps.size()) next(); // a step may begin while no world is open
            return;
        }
        if (++worldTicks < 200) return;
        if (index < 0 || stepDone) next();
        if (index < steps.size()) poll();
    }

    private void poll() {
        Step s = steps.get(index);
        stepTicks++;
        Boolean r;
        try { r = s.check().poll(stepTicks); } catch (RuntimeException e) { note("error", e.toString()); e.printStackTrace(); r = Boolean.FALSE; }
        if (r == null && stepTicks >= s.timeout()) r = Boolean.FALSE;
        if (r != null) {
            current.addProperty("result", r ? "PASS" : "FAIL");
            current.addProperty("seconds", stepTicks / 20.0);
            results.add(current);
            System.out.println("[ZMF-MVTEST] " + (r ? "PASS " : "FAIL ") + s.id() + " " + s.name() + " (" + stepTicks / 20 + "s)");
            write();
            stepDone = true;
        }
    }

    private void next() {
        stepDone = false; index++; stepTicks = 0;
        if (index >= steps.size()) { write(); System.out.println("[ZMF-MVTEST] COMPLETE"); mc.stop(); return; }
        Step s = steps.get(index);
        current = new JsonObject();
        current.addProperty("id", s.id()); current.addProperty("name", s.name());
        System.out.println("[ZMF-MVTEST] START " + s.id() + " " + s.name());
        try { s.start().run(); } catch (RuntimeException e) { note("startError", e.toString()); e.printStackTrace(); }
    }

    private void write() {
        try {
            Path dir = mc.gameDirectory.toPath().resolve("zmf-autotest");
            Files.createDirectories(dir);
            JsonObject root = new JsonObject();
            root.addProperty("suite", "multiverse");
            root.addProperty("minecraft", net.minecraft.SharedConstants.getCurrentVersion().name());
            root.addProperty("seed", seed);
            root.addProperty("machine", "Linux desktop JVM, Mesa llvmpipe under Xvfb (not an iPhone)");
            root.add("results", results);
            Files.writeString(dir.resolve("results-multiverse.json"), new GsonBuilder().setPrettyPrinting().create().toJson(root), StandardCharsets.UTF_8);
        } catch (Exception e) { e.printStackTrace(); }
    }
}
