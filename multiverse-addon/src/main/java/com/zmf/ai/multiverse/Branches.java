package com.zmf.ai.multiverse;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Timelines that split on decisions. A branch is a full copy of the world save at the moment of
 * the decision, next to the original in the saves folder, with its lineage recorded on both
 * sides. The original world is never modified or replaced (only its child list grows). A branch
 * can carry a divergence: in it, the decision went the other way.
 */
public final class Branches {
    public static final int MAX_BRANCHES_PER_WORLD = 16;

    public record Result(String levelId, String name, Path dir, long bytes) {}

    /**
     * Saves the world, then copies it (on a background thread, while saving is paused) into a
     * new save folder. {@code done} runs on the server thread with the result or an error text.
     */
    public static void split(MinecraftServer server, MultiverseState state, String decision, MultiverseState.Divergence divergence, Consumer<Object> done) {
        Path world = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path saves = world.getParent();
        String levelId = world.getFileName().toString();
        if (state.children.size() >= MAX_BRANCHES_PER_WORLD) { done.accept("This timeline already has " + MAX_BRANCHES_PER_WORLD + " branches (the limit, to protect storage)."); return; }
        server.saveEverything(true, true, true);
        List<ServerLevel> paused = new ArrayList<>();
        for (ServerLevel l : server.getAllLevels()) if (!l.noSave) { l.noSave = true; paused.add(l); }
        int n = state.children.size() + 1;
        String base = levelId.replaceAll("-branch-\\d+$", "");
        String id; int k = n;
        do { id = base + "-branch-" + k++; } while (Files.exists(saves.resolve(id)));
        final String childId = id;
        String childName = cut(decision, 40);
        Thread t = new Thread(() -> {
            Object result;
            Path target = saves.resolve(childId);
            try {
                long bytes = copy(world, target);
                // name shown in the world list
                Path dat = target.resolve("level.dat");
                if (Files.isRegularFile(dat)) {
                    CompoundTag root = NbtIo.readCompressed(dat, NbtAccounter.unlimitedHeap());
                    CompoundTag data = root.getCompoundOrEmpty("Data");
                    String parentName = data.getStringOr("LevelName", levelId);
                    data.putString("LevelName", parentName + " \u2192 " + childName);
                    root.put("Data", data);
                    NbtIo.writeCompressed(root, dat);
                }
                MultiverseState child = MultiverseState.load(target);
                child.multiverseId = state.multiverseId;
                child.timelineId = java.util.UUID.randomUUID().toString();
                child.name = childName;
                child.parentLevelId = levelId;
                child.parentName = state.name;
                child.decision = decision;
                child.depth = state.depth + 1;
                child.created = System.currentTimeMillis();
                child.children = new ArrayList<>();
                child.divergence = divergence;
                child.save(target);
                result = new Result(childId, childName, target, bytes);
            } catch (IOException | RuntimeException e) {
                result = "Could not create the branch: " + e;
            }
            Object r = result;
            server.execute(() -> {
                for (ServerLevel l : paused) l.noSave = false;
                if (r instanceof Result res) {
                    MultiverseState.Child c = new MultiverseState.Child();
                    c.levelId = res.levelId(); c.name = res.name(); c.decision = decision; c.created = System.currentTimeMillis();
                    state.children.add(c);
                    state.save(world);
                }
                done.accept(r);
            });
        }, "ZMF-Multiverse-branch");
        t.setDaemon(true);
        t.start();
    }

    static long copy(Path from, Path to) throws IOException {
        long[] bytes = {0};
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return FileVisitResult.CONTINUE;
            }
            @Override public FileVisitResult visitFile(Path file, BasicFileAttributes a) throws IOException {
                String name = file.getFileName().toString();
                if (name.equals("session.lock")) return FileVisitResult.CONTINUE;
                Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                bytes[0] += a.size();
                return FileVisitResult.CONTINUE;
            }
        });
        return bytes[0];
    }

    static String cut(String s, int n) { s = s.replaceAll("[\\r\\n]+", " ").trim(); return s.length() <= n ? s : s.substring(0, n - 1) + "\u2026"; }
}
