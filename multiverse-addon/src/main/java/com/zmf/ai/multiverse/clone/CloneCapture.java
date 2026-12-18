package com.zmf.ai.multiverse.clone;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Client-side "download universe" engine. While a capture is running it records the blocks of
 * every chunk this client has received from the server it is playing on, exactly as received,
 * re-recording loaded chunks periodically so later changes are kept. It never sends anything
 * to the server, never moves the player and never asks the server for extra chunks: only the
 * areas you actually visit (within the server's view distance) are captured. It refuses to
 * start unless you confirm you own the server or have its owner's permission.
 */
public final class CloneCapture {
    public static final String CONFIRM = "i-have-permission";
    private static final CloneCapture INSTANCE = new CloneCapture();
    public static CloneCapture get() { return INSTANCE; }

    private volatile String name;
    private CloneStore.Meta meta;
    private final Map<Long, CompoundTag> pending = new ConcurrentHashMap<>();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "ZMF-Multiverse-capture"); t.setDaemon(true); return t; });
    private int ticks;
    public volatile int capturedThisSession;
    public volatile String lastError = "";

    public boolean active() { return name != null; }
    public String name() { return name; }

    public String start(Minecraft mc, String newName, String confirmation) {
        if (active()) return "A capture (" + name + ") is already running. Stop it first.";
        if (!CONFIRM.equals(confirmation)) return "Cloning needs your confirmation that you own this server or have its owner's permission: add '" + CONFIRM + "'.";
        if (!CloneStore.validName(newName)) return "Use a name of 1-32 lowercase letters, digits or _.";
        if (mc.level == null || mc.player == null) return "Join a world or server first.";
        ServerData sd = mc.getCurrentServer();
        CloneStore.Meta m = CloneStore.meta(newName);
        if (m == null) m = new CloneStore.Meta();
        m.name = newName;
        m.source = sd != null ? sd.ip : mc.hasSingleplayerServer() ? "singleplayer world" : "unknown";
        m.dimension = mc.level.dimension().identifier().toString();
        m.minecraft = net.minecraft.SharedConstants.getCurrentVersion().name();
        m.permissionConfirmed = true;
        m.permissionStatement = "The player confirmed owning this server or having its owner's permission to copy the areas they visit.";
        m.minY = mc.level.getMinY(); m.height = mc.level.getHeight();
        m.spawn = new int[]{mc.player.getBlockX(), mc.player.getBlockY(), mc.player.getBlockZ()};
        try { CloneStore.writeMeta(newName, m); } catch (Exception e) { return "Could not create the capture folder: " + e; }
        meta = m; name = newName; capturedThisSession = 0;
        for (LevelChunk c : loadedChunks(mc)) capture(c);
        return null;
    }

    public String stop() {
        if (!active()) return "No capture is running.";
        String n = name;
        flush();
        name = null;
        return null == n ? null : "Capture " + n + " stopped.";
    }

    /** Records a received chunk (called on chunk load and periodically). */
    public void capture(LevelChunk chunk) {
        if (!active()) return;
        List<CloneStore.Section> secs = new ArrayList<>();
        LevelChunkSection[] sections = chunk.getSections();
        int minSection = chunk.getMinSectionY();
        for (int i = 0; i < sections.length; i++) {
            LevelChunkSection s = sections[i];
            if (s == null || s.hasOnlyAir()) continue;
            Map<BlockState, Short> ids = new HashMap<>();
            List<String> pal = new ArrayList<>();
            short[] idx = new short[4096];
            for (int y = 0; y < 16; y++) for (int z = 0; z < 16; z++) for (int x = 0; x < 16; x++) {
                BlockState st = s.getBlockState(x, y, z);
                Short id = ids.get(st);
                if (id == null) { id = (short) pal.size(); ids.put(st, id); pal.add(BlockStateParser.serialize(st)); }
                idx[y << 8 | z << 4 | x] = id;
            }
            secs.add(new CloneStore.Section(minSection + i, pal.toArray(new String[0]), idx));
        }
        if (secs.isEmpty()) return;
        var pos = chunk.getPos();
        pending.put((long) pos.x() << 32 | (pos.z() & 0xffffffffL), CloneStore.encode(new CloneStore.Chunk(pos.x(), pos.z(), secs)));
        capturedThisSession++;
    }

    public void tick(Minecraft mc) {
        if (!active()) return;
        if (mc.level == null) { stop(); return; }
        if (meta != null && !mc.level.dimension().identifier().toString().equals(meta.dimension)) return; // only the dimension it started in
        if (++ticks % 200 == 0) for (LevelChunk c : loadedChunks(mc)) capture(c); // keep later edits
        if (ticks % 300 == 0) flush();
    }

    public void flush() {
        if (pending.isEmpty() || name == null) return;
        List<CompoundTag> batch = new ArrayList<>(pending.values());
        pending.clear();
        String n = name; CloneStore.Meta m = meta;
        writer.submit(() -> {
            try {
                CloneStore.writeChunks(n, batch);
                m.chunks = CloneStore.countChunks(n);
                m.updated = System.currentTimeMillis();
                CloneStore.writeMeta(n, m);
                CloneStore.invalidate(n);
            } catch (Exception e) { lastError = e.toString(); }
        });
    }

    /** Waits until queued writes are on disk (tests, shutdown). */
    public void awaitWrites() {
        try { writer.submit(() -> {}).get(); } catch (Exception ignored) {}
    }

    static List<LevelChunk> loadedChunks(Minecraft mc) {
        List<LevelChunk> out = new ArrayList<>();
        ClientLevel l = mc.level;
        if (l == null || mc.player == null) return out;
        int r = mc.options.getEffectiveRenderDistance(), cx = mc.player.chunkPosition().x(), cz = mc.player.chunkPosition().z();
        for (int x = cx - r; x <= cx + r; x++) for (int z = cz - r; z <= cz + r; z++) {
            LevelChunk c = l.getChunkSource().getChunk(x, z, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, false);
            if (c != null) out.add(c);
        }
        return out;
    }
}
