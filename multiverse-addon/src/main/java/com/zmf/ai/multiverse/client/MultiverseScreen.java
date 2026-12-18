package com.zmf.ai.multiverse.client;

import com.zmf.ai.marvel.client.RowScreen;
import com.zmf.ai.multiverse.Catalog;
import com.zmf.ai.multiverse.MultiverseState;
import com.zmf.ai.multiverse.clone.CloneCapture;
import com.zmf.ai.multiverse.clone.CloneStore;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * The Multiverse screen (key U): travel between universes and planets, split the timeline,
 * enter other timelines of this multiverse, and run the permission-gated universe capture.
 * Every button sends a real command or performs the real action; nothing is simulated.
 */
public final class MultiverseScreen extends RowScreen {
    public MultiverseScreen(Screen parent) { super("Multiverse", parent); }

    @Override protected String subtitle() {
        Minecraft mc = Minecraft.getInstance();
        return mc.level == null ? "" : "You are in " + mc.level.dimension().identifier();
    }

    static void cmd(String c) { Minecraft mc = Minecraft.getInstance(); if (mc.player != null) mc.player.connection.sendCommand(c); }

    @Override
    protected List<Row> rows() {
        Minecraft mc = Minecraft.getInstance();
        List<Row> rows = new ArrayList<>();
        Catalog cat = Catalog.get();
        rows.add(header("Universes (exist before any decision)"));
        rows.add(grey("Home timeline").btn("Travel", () -> cmd("multiverse travel home")));
        for (Catalog.UniverseDef u : cat.universes.values()) {
            if (u.dimension == null) continue;
            rows.add(new Row(u.name + " - " + u.cast.size() + " natives", WHITE).btn("Travel", () -> cmd("multiverse travel " + u.id)));
            rows.add(grey("  " + u.tagline));
        }
        Catalog.UniverseDef ep = cat.universes.get("earth_prime");
        if (ep != null) {
            Row r = new Row("Earth-Prime places", GREY);
            int n = 0;
            for (String p : ep.places.keySet()) { if (n++ >= 5) break; r.btn(p.replace('_', ' '), () -> cmd("multiverse earth " + p)); }
            rows.add(r);
        }
        rows.add(header("Cosmos (1:1 surfaces, real gravity)"));
        for (Catalog.Planet p : cat.planets.values())
            rows.add(new Row(String.format(Locale.ROOT, "%s - %.2f g, %,.0f km %s%s", p.name, p.gravity, p.distanceFromEarthKm, p.real ? "(real)" : "(" + p.universe + ")", ""), p.real ? WHITE : BLUE)
                    .btn("Fly", () -> cmd("multiverse travel " + p.id)));

        rows.add(header("Timelines"));
        Path world = currentWorld(mc);
        MultiverseState here = world == null ? null : MultiverseState.load(world);
        if (here == null) rows.add(grey("Timelines are available in single-player worlds."));
        else {
            rows.add(new Row("Here: " + here.name + (here.decision.isEmpty() ? "" : " (" + here.decision + ")"), GOLD)
                    .btn("Split here", () -> cmd("multiverse split A choice made on day " + (mc.level == null ? 0 : mc.level.getGameTime() / 24000))));
            for (Timeline t : timelines(world.getParent(), here.multiverseId)) {
                if (t.dir.equals(world)) continue;
                rows.add(new Row("  " + "  ".repeat(Math.max(0, t.state.depth - 1)) + t.state.name + (t.state.decision.isEmpty() ? "" : " - " + t.state.decision), WHITE)
                        .btn("Enter", () -> enter(t.dir.getFileName().toString())));
            }
        }

        rows.add(header("Universe capture (servers you own or may copy)"));
        CloneCapture cc = CloneCapture.get();
        if (cc.active()) rows.add(new Row("Capturing '" + cc.name() + "': " + cc.capturedThisSession + " chunk snapshots this session", GREEN).btn("Stop", () -> { cc.stop(); refresh(); }));
        else rows.add(grey("Only areas you visit are captured. Start with: /zmfclone start <name> " + CloneCapture.CONFIRM));
        for (String n : CloneStore.list()) {
            CloneStore.Meta m = CloneStore.meta(n);
            rows.add(new Row("  " + n + " - " + (m == null ? "?" : m.chunks + " chunks from " + m.source), WHITE)
                    .btn("Install", () -> cmd("multiverse clone import " + n)).btn("Travel", () -> cmd("multiverse travel clone " + n)));
        }
        return rows;
    }

    record Timeline(Path dir, MultiverseState state) {}

    static Path currentWorld(Minecraft mc) {
        var s = mc.getSingleplayerServer();
        return s == null ? null : s.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).toAbsolutePath().normalize();
    }

    static List<Timeline> timelines(Path saves, String multiverseId) {
        List<Timeline> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(saves)) {
            for (Path d : (Iterable<Path>) s::iterator)
                if (Files.isRegularFile(MultiverseState.file(d))) {
                    MultiverseState st = MultiverseState.load(d);
                    if (multiverseId.equals(st.multiverseId)) out.add(new Timeline(d.toAbsolutePath().normalize(), st));
                }
        } catch (Exception ignored) {}
        out.sort((a, b) -> Integer.compare(a.state.depth, b.state.depth));
        return out;
    }

    /** Saves and leaves this world, then opens another timeline's save. */
    public static void enter(String levelId) {
        Minecraft mc = Minecraft.getInstance();
        ClientLevel l = mc.level;
        if (l != null) l.disconnect(ClientLevel.DEFAULT_QUIT_MESSAGE);
        mc.disconnectWithSavingScreen();
        MultiverseClient.pendingOpen = levelId; // opened once the integrated server has fully stopped
    }
}
