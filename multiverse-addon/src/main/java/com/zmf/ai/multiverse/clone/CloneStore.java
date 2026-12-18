package com.zmf.ai.multiverse.clone;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/**
 * On-disk format of a universe clone ({@code <game>/zmf-multiverse/captures/<name>/}): one
 * compressed NBT file per 32x32-chunk region holding every captured chunk's block sections
 * (palette of block-state strings + 4096 indices), plus meta.json describing where and when
 * the capture was made and the permission confirmation it was made under.
 */
public final class CloneStore {
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    public static final class Meta {
        public String name = "", source = "", dimension = "minecraft:overworld", minecraft = "";
        public boolean permissionConfirmed;
        public String permissionStatement = "";
        public long created = System.currentTimeMillis(), updated;
        public int chunks, minY = -64, height = 384;
        public int[] spawn = {0, 80, 0};
    }

    /** One section: palette and 4096 palette indices (y-major, then z, then x). */
    public record Section(int sectionY, String[] palette, short[] indices) {}
    public record Chunk(int x, int z, List<Section> sections) {}

    public static Path root() { return FabricLoader.getInstance().getGameDir().resolve("zmf-multiverse").resolve("captures"); }
    public static Path dir(String name) { return root().resolve(name); }
    public static boolean validName(String n) { return n != null && n.matches("[a-z0-9_]{1,32}"); }

    public static List<String> list() {
        if (!Files.isDirectory(root())) return List.of();
        try (Stream<Path> s = Files.list(root())) { return s.filter(p -> Files.isRegularFile(p.resolve("meta.json"))).map(p -> p.getFileName().toString()).sorted().toList(); }
        catch (IOException e) { return List.of(); }
    }

    public static Meta meta(String name) {
        try { return GSON.fromJson(Files.readString(dir(name).resolve("meta.json"), StandardCharsets.UTF_8), Meta.class); }
        catch (Exception e) { return null; }
    }

    public static void writeMeta(String name, Meta m) throws IOException {
        Path d = dir(name); Files.createDirectories(d);
        Path tmp = d.resolve("meta.json.tmp");
        Files.writeString(tmp, GSON.toJson(m), StandardCharsets.UTF_8);
        Files.move(tmp, d.resolve("meta.json"), StandardCopyOption.REPLACE_EXISTING);
    }

    static Path regionFile(String name, int rx, int rz) { return dir(name).resolve("r." + rx + "." + rz + ".nbt"); }

    // ---------------------------------------------------------------- writing

    public static CompoundTag encode(Chunk c) {
        CompoundTag t = new CompoundTag();
        t.putInt("x", c.x()); t.putInt("z", c.z());
        ListTag secs = new ListTag();
        for (Section s : c.sections()) {
            CompoundTag st = new CompoundTag();
            st.putInt("y", s.sectionY());
            ListTag pal = new ListTag();
            for (String p : s.palette()) pal.add(StringTag.valueOf(p));
            st.put("palette", pal);
            byte[] b = new byte[s.indices().length * 2];
            for (int i = 0; i < s.indices().length; i++) { b[i * 2] = (byte) (s.indices()[i] >> 8); b[i * 2 + 1] = (byte) s.indices()[i]; }
            st.putByteArray("data", b);
            secs.add(st);
        }
        t.put("sections", secs);
        return t;
    }

    /** Merges chunks into their region files (read-modify-write). Call from one thread. */
    public static void writeChunks(String name, List<CompoundTag> chunks) throws IOException {
        Map<Long, List<CompoundTag>> byRegion = new java.util.HashMap<>();
        for (CompoundTag c : chunks) {
            int x = c.getIntOr("x", 0), z = c.getIntOr("z", 0);
            byRegion.computeIfAbsent((long) (x >> 5) << 32 | ((z >> 5) & 0xffffffffL), k -> new ArrayList<>()).add(c);
        }
        for (var e : byRegion.entrySet()) {
            int rx = (int) (e.getKey() >> 32), rz = (int) (long) e.getKey();
            Path f = regionFile(name, rx, rz);
            CompoundTag reg = Files.isRegularFile(f) ? NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap()) : new CompoundTag();
            for (CompoundTag c : e.getValue()) reg.put(c.getIntOr("x", 0) + "," + c.getIntOr("z", 0), c);
            Files.createDirectories(f.getParent());
            Path tmp = f.resolveSibling(f.getFileName() + ".tmp");
            NbtIo.writeCompressed(reg, tmp);
            Files.move(tmp, f, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    public static int countChunks(String name) {
        int n = 0;
        try (Stream<Path> s = Files.list(dir(name))) {
            for (Path p : (Iterable<Path>) s.filter(p -> p.getFileName().toString().endsWith(".nbt"))::iterator)
                n += NbtIo.readCompressed(p, NbtAccounter.unlimitedHeap()).size();
        } catch (IOException e) { return n; }
        return n;
    }

    // ---------------------------------------------------------------- reading (generator side)

    private static final Map<String, Map<Long, CompoundTag>> regions = new ConcurrentHashMap<>();
    private static final Map<String, BlockState> parsed = new ConcurrentHashMap<>();

    /** Clears cached regions (after a capture changes on disk). */
    public static void invalidate(String name) { regions.remove(name); }

    public static CompoundTag chunk(String name, int x, int z) {
        Map<Long, CompoundTag> byRegion = regions.computeIfAbsent(name, k -> new ConcurrentHashMap<>());
        long key = (long) (x >> 5) << 32 | ((z >> 5) & 0xffffffffL);
        CompoundTag reg = byRegion.computeIfAbsent(key, k -> {
            Path f = regionFile(name, x >> 5, z >> 5);
            try { return Files.isRegularFile(f) ? NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap()) : new CompoundTag(); }
            catch (IOException e) { return new CompoundTag(); }
        });
        return reg.getCompound(x + "," + z).orElse(null);
    }

    public static BlockState state(String s) {
        return parsed.computeIfAbsent(s, k -> {
            try { return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, k, false).blockState(); }
            catch (CommandSyntaxException e) { return Blocks.AIR.defaultBlockState(); } // a block from a mod that is not installed
        });
    }

    public static List<Section> sections(CompoundTag chunk) {
        List<Section> out = new ArrayList<>();
        for (Tag t : chunk.getListOrEmpty("sections")) {
            CompoundTag st = (CompoundTag) t;
            ListTag pal = st.getListOrEmpty("palette");
            String[] p = new String[pal.size()];
            for (int i = 0; i < p.length; i++) p[i] = pal.getStringOr(i, "minecraft:air");
            byte[] b = st.getByteArray("data").orElse(new byte[0]);
            short[] idx = new short[b.length / 2];
            for (int i = 0; i < idx.length; i++) idx[i] = (short) ((b[i * 2] & 0xff) << 8 | b[i * 2 + 1] & 0xff);
            out.add(new Section(st.getIntOr("y", 0), p, idx));
        }
        return out;
    }
}
