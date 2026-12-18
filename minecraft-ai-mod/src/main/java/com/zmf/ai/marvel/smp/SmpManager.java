package com.zmf.ai.marvel.smp;

import com.google.gson.reflect.TypeToken;
import com.zmf.ai.marvel.MarvelData;
import com.zmf.ai.marvel.MarvelMod;
import com.zmf.ai.marvel.MarvelServer;
import com.zmf.ai.marvel.power.PowerProfile;
import com.zmf.ai.marvel.universe.Universe;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.level.levelgen.Heightmap;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * ZMF AI SMP V1: creates the five-character cast of a preset, keeps their profiles saved inside the
 * universe, routes chat to them and respawns them after death like players. Characters inspired by
 * real people are always labelled as fictional AI simulations.
 */
public final class SmpManager {
    private static final SmpManager INSTANCE = new SmpManager();
    public static SmpManager get() { return INSTANCE; }

    public final Map<String, CharacterProfile> characters = new LinkedHashMap<>();
    private Universe universe;
    private final List<Respawn> respawns = new ArrayList<>();
    public boolean ttsEnabled = true;
    private record Respawn(ServerLevel level, String id, long at) {}

    // ------------------------------------------------------------------ persistence

    public void load(Universe u) {
        universe = u;
        characters.clear();
        respawns.clear();
        Path dir = u.charactersDir();
        if (!Files.isDirectory(dir)) return;
        try (var s = Files.list(dir)) {
            for (Path p : (Iterable<Path>) s::iterator) {
                if (!p.toString().endsWith(".json")) continue;
                CharacterProfile c = Universe.readJson(p, CharacterProfile.class);
                if (c == null || c.id == null || c.id.isEmpty()) continue;
                c.migrate();
                characters.put(c.id, c);
            }
        } catch (IOException e) {
            System.err.println("[ZMF] cannot list characters: " + e);
        }
    }

    /** World reopened: load the areas where the AI players were, so they continue instead of freezing far away. */
    public void reloadAreas(net.minecraft.server.MinecraftServer server) {
        for (CharacterProfile c : characters.values()) {
            if (c.lastPos == null || c.lastPos.length != 3) continue;
            ServerLevel l = null;
            for (ServerLevel sl : server.getAllLevels()) if (sl.dimension().identifier().toString().equals(c.lastDim)) l = sl;
            if (l == null) l = server.overworld();
            l.getChunkSource().addTicketAndLoadWithRadius(net.minecraft.server.level.TicketType.PORTAL,
                    new net.minecraft.world.level.ChunkPos(c.lastPos[0] >> 4, c.lastPos[2] >> 4), 2);
        }
    }

    public void saveAll() {
        if (universe == null) return;
        for (CharacterProfile c : characters.values()) Universe.writeJson(universe.charactersDir().resolve(Universe.safe(c.id) + ".json"), c);
    }

    public void unload() { saveAll(); characters.clear(); respawns.clear(); universe = null; }

    public CharacterProfile character(String id) { return id == null ? null : characters.get(id); }

    // ------------------------------------------------------------------ rosters

    /** Five-character casts. Original names are fictional; hero casts use the bundled hero presets. */
    static List<CharacterProfile> roster(String kind) {
        MarvelData d = MarvelData.get();
        List<CharacterProfile> out = new ArrayList<>();
        switch (kind) {
            case "avengers" -> { for (String h : List.of("iron_man", "captain_america", "thor", "hulk", "black_widow")) out.add(hero(d, h)); }
            case "mixed" -> {
                for (String h : List.of("hawkeye", "falcon", "war_machine")) out.add(hero(d, h));
                out.add(original("ava", "Ava Stone", "alex", "builder", 0.8, 0.5, 0.6, 0.7));
                out.add(original("leo", "Leo Hart", "kai", "explorer", 0.6, 0.8, 0.9, 0.4));
            }
            case "versus" -> {
                for (String h : List.of("iron_man", "thor")) out.add(hero(d, h));
                out.add(original("vex", "Vex", "efe", "superhero", 0.2, 0.9, 0.6, 0.3).alignment("villain"));
                out.add(original("nyx", "Nyx", "sunny", "magic", 0.4, 0.5, 0.8, 0.5).alignment("villain"));
                out.add(original("leo", "Leo Hart", "kai", "explorer", 0.6, 0.8, 0.9, 0.4));
            }
            case "villains" -> {
                out.add(original("vex", "Vex", "efe", "superhero", 0.2, 0.9, 0.6, 0.3).alignment("villain"));
                out.add(original("morrow", "Morrow", "noor", "builder", 0.3, 0.6, 0.5, 0.8).alignment("villain"));
                out.add(original("kestrel", "Kestrel", "zuri", "explorer", 0.3, 0.8, 0.9, 0.4).alignment("villain"));
                out.add(original("grimm", "Grimm", "steve", "miner", 0.2, 0.7, 0.3, 0.6).alignment("villain"));
                out.add(original("nyx", "Nyx", "sunny", "magic", 0.4, 0.5, 0.8, 0.5).alignment("villain"));
            }
            default -> {
                out.add(original("ava", "Ava Stone", "alex", "builder", 0.8, 0.5, 0.6, 0.7));
                out.add(original("leo", "Leo Hart", "kai", "explorer", 0.6, 0.8, 0.9, 0.4));
                out.add(original("mia", "Mia Cruz", "makena", "farmer", 0.9, 0.4, 0.5, 0.8));
                out.add(original("noah", "Noah Reed", "steve", "miner", 0.5, 0.7, 0.4, 0.6));
                out.add(original("zoe", "Zoe Park", "ari", "guardian", 0.7, 0.9, 0.6, 0.5));
            }
        }
        // Heroes and villains of a cast have already chosen their side; neutral characters decide later, by themselves.
        for (CharacterProfile c : out) c.pathChosen = !"neutral".equals(c.alignment);
        return out;
    }

    private static CharacterProfile hero(MarvelData d, String id) {
        MarvelData.HeroExt h = d.heroes.get(id);
        CharacterProfile c = new CharacterProfile();
        c.id = id; c.name = h.name(); c.username = id.replace("_", "");
        c.heroIdentity = id;
        c.traits.putAll(h.personality());
        c.startingPowers.addAll(h.suggestedPowers());
        c.skin = switch (id) { case "black_widow" -> "alex"; case "thor" -> "efe"; case "hulk" -> "kai"; case "captain_america" -> "steve"; default -> "noor"; };
        c.ambition = "superhero";
        c.origin = h.headquarters();
        c.migrate();
        return c;
    }

    private static CharacterProfile original(String id, String name, String skin, String ambition, double friendly, double courage, double curiosity, double patience) {
        CharacterProfile c = new CharacterProfile();
        c.id = id; c.name = name; c.username = name.toLowerCase(Locale.ROOT).replace(" ", "_");
        c.skin = skin; c.ambition = ambition;
        c.alignment = "neutral"; // original characters choose hero or villain themselves, from their traits, once they grow strong
        c.traits.put("friendliness", friendly); c.traits.put("courage", courage); c.traits.put("curiosity", curiosity); c.traits.put("patience", patience);
        c.traits.put("creativity", ambition.equals("builder") ? 0.9 : 0.5);
        c.traits.put("ambition", ambition.equals("miner") ? 0.8 : 0.6);
        c.migrate();
        return c;
    }

    // ------------------------------------------------------------------ start / spawn

    /** Creates an AI SMP from a preset around the host. Refuses (never overwrites) if one exists. */
    public String start(ServerLevel l, ServerPlayer host, String presetId, List<CharacterProfile> custom) {
        MarvelData.SmpPreset preset = MarvelData.get().smpPresets.get(presetId);
        if (preset == null) return "Unknown SMP preset " + presetId;
        if (universe == null) return "No universe is loaded";
        if (!characters.isEmpty()) return "This world already has an AI SMP (" + characters.size() + " characters). Dismiss it first in AI Players.";
        List<CharacterProfile> cast = preset.characters().equals("custom") ? custom : roster(preset.characters());
        if (cast == null || cast.isEmpty()) return "Create characters in the Character Creator first";
        if (cast.size() > 5) cast = cast.subList(0, 5);
        MarvelServer ms = MarvelServer.get();
        long now = System.currentTimeMillis();
        for (CharacterProfile c : cast) {
            c.universeId = universe.info.id;
            if (characters.containsKey(c.id)) c.id = c.id + "-" + UUID.randomUUID().toString().substring(0, 4);
            characters.put(c.id, c);
        }
        // Initial relationships: heroes are teammates, villains rivals, everyone knows the host.
        for (CharacterProfile a : cast) {
            for (CharacterProfile b : cast) if (a != b) {
                boolean team = a.alignment.equals(b.alignment);
                CharacterProfile.Relationship r = a.relation(b.id);
                r.type = preset.characters().equals("villains") || !a.alignment.equals(b.alignment) && !a.alignment.equals("neutral") && !b.alignment.equals("neutral") ? "rival" : team ? "teammate" : "acquaintance";
                r.affinity = r.type.equals("rival") ? -25 : team ? 25 : 0;
            }
            a.relation(AiBrain.key(host)).affinity = a.alignment.equals("villain") ? -10 : 20;
            a.relation(AiBrain.key(host)).type = a.relationToUser;
        }
        int i = 0;
        for (CharacterProfile c : cast) {
            PowerProfile pp = ms.universe().profile("ai-" + c.id, c.displayName());
            pp.mode = preset.mode().equals("god_emperor") ? "enhanced" : preset.mode();
            if (preset.powers()) {
                for (String pw : c.startingPowers) {
                    // Starting powers are a preset grant (recorded as such), not free Power Cores.
                    if (pp.unlocked.add(pw)) pp.earnings.add(new PowerProfile.Earning(l.getGameTime(), "preset grant " + pw, 0));
                    var def = MarvelData.get().power(pw);
                    if (def != null && def.active() && !pp.wheel.contains(pw)) pp.wheel.add(pw);
                    if (def != null && def.passive()) pp.enabled.add(pw);
                }
            }
            spawn(l, c, around(l, host.blockPosition(), i++));
            ms.history("join", c.displayName() + " joined the " + preset.name(), List.of(c.id));
            Collection.record(c, universe.info.name, now);
        }
        universe.info.preset = presetId;
        universe.saveInfo();
        saveAll();
        if (preset.mode().equals("god_emperor")) ms.setModeUnchecked(host, "god_emperor");
        return null;
    }

    private static BlockPos around(ServerLevel l, BlockPos c, int i) {
        double a = i * Math.PI * 2 / 5;
        BlockPos p = c.offset((int) Math.round(Math.cos(a) * 4), 0, (int) Math.round(Math.sin(a) * 4));
        return l.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, p);
    }

    public AiPlayerEntity spawn(ServerLevel l, CharacterProfile c, BlockPos at) {
        AiPlayerEntity e = MarvelMod.AI_PLAYER.create(l, EntitySpawnReason.TRIGGERED);
        if (e == null) return null;
        e.bind(c);
        e.snapTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5, l.getRandom().nextFloat() * 360, 0);
        l.addFreshEntity(e);
        return e;
    }

    public List<AiPlayerEntity> living(ServerLevel l) {
        return new ArrayList<AiPlayerEntity>(l.getEntities(MarvelMod.AI_PLAYER, e -> e.isAlive() && characters.containsKey(e.characterId())));
    }

    /** Removes the AI characters from the world. Their profiles stay in the Character Collection. */
    public int dismiss(ServerLevel l) {
        int n = 0;
        for (AiPlayerEntity e : living(l)) { e.discard(); n++; }
        saveAll();
        if (universe != null) {
            Path dir = universe.charactersDir();
            Path archive = universe.root.resolve("characters-archived-" + System.currentTimeMillis());
            try { if (Files.isDirectory(dir)) Files.move(dir, archive); } catch (IOException ex) { System.err.println("[ZMF] archive failed: " + ex); }
        }
        characters.clear();
        return n;
    }

    void scheduleRespawn(ServerLevel l, CharacterProfile c, AiPlayerEntity dead) {
        respawns.add(new Respawn(l, c.id, l.getGameTime() + 100));
    }

    public void tick(ServerLevel l) {
        long t = l.getGameTime();
        for (var it = respawns.iterator(); it.hasNext(); ) {
            Respawn r = it.next();
            if (r.level != l || r.at > t) continue;
            it.remove();
            CharacterProfile c = characters.get(r.id);
            if (c == null) continue;
            BlockPos at = c.home != null ? new BlockPos(c.home[0], c.home[1], c.home[2]) : l.getRespawnData().pos();
            at = l.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at);
            spawn(l, c, at);
            chat(l, c, "I'm back. Lost everything I was carrying though.");
        }
        if (t % 1200 == 0) saveAll();
    }

    // ------------------------------------------------------------------ chat

    public void chat(ServerLevel l, CharacterProfile c, String text) {
        Component msg = Component.literal("<").append(Component.literal(c.displayName()).withStyle(c.alignment.equals("villain") ? ChatFormatting.DARK_PURPLE : ChatFormatting.GOLD))
                .append(Component.literal("> " + text));
        l.getServer().getPlayerList().broadcastSystemMessage(msg, false);
        if (ttsEnabled && !c.voice.muted) speak(c, text);
    }

    /** Appends a line for the iOS launcher's on-device speech synthesizer (AVSpeechSynthesizer). */
    private static void speak(CharacterProfile c, String text) {
        try {
            Path f = FabricLoader.getInstance().getGameDir().resolve("zmf-ai").resolve("speech.jsonl");
            Files.createDirectories(f.getParent());
            if (Files.exists(f) && Files.size(f) > 256_000) Files.delete(f);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("t", System.currentTimeMillis()); m.put("speaker", c.displayName()); m.put("text", text);
            m.put("pitch", c.voice.pitch); m.put("rate", c.voice.rate); m.put("language", c.voice.language);
            Files.writeString(f, Universe.gson().toJson(m).replace('\n', ' ') + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) { }
    }

    private static final Pattern GIVE = Pattern.compile("(?:give me|can i have|i need|pass me)\\s+(?:some\\s+|a\\s+|an\\s+|your\\s+)?([a-z _]+?)(?:\\s+please)?[.!?]*$");

    /** Natural-language chat to validated intents. Nothing typed in chat is ever executed as code. */
    public void onPlayerChat(ServerPlayer from, String raw) {
        if (characters.isEmpty() || !(from.level() instanceof ServerLevel l)) return;
        String msg = raw.toLowerCase(Locale.ROOT).trim();
        boolean everyone = msg.matches(".*\\b(everyone|everybody|all|team|guys|avengers)\\b.*");
        List<AiPlayerEntity> targets = new ArrayList<>();
        for (AiPlayerEntity e : living(l)) {
            CharacterProfile c = characters.get(e.characterId());
            String first = c.name.toLowerCase(Locale.ROOT).split(" ")[0];
            if (everyone || msg.contains(c.name.toLowerCase(Locale.ROOT)) || msg.matches(".*\\b" + Pattern.quote(first) + "\\b.*")) targets.add(e);
        }
        if (targets.isEmpty()) return;
        String intent = intentOf(msg);
        Matcher g = GIVE.matcher(msg.replaceAll("^.*?(give me|can i have|i need|pass me)", "$1"));
        for (AiPlayerEntity e : targets) {
            AiBrain b = e.brain();
            if (b == null) continue;
            CharacterProfile c = b.ch;
            c.memory.conversations.add(from.getName().getString() + ": " + raw);
            while (c.memory.conversations.size() > 30) c.memory.conversations.remove(0);
            c.bond(AiBrain.key(from), 0.5, System.currentTimeMillis());
            String reply;
            if (g.find(0) && intent == null) reply = b.give(l, from, g.group(1).trim().replaceAll("s$", ""));
            else if (intent == null) reply = greeting(msg, c, from);
            else {
                double aff = c.relation(AiBrain.key(from)).affinity;
                if (aff <= -40 && !intent.equals("status")) reply = "You haven't exactly been a friend to me. No.";
                else reply = b.command(l, from, intent);
            }
            if (reply == null) reply = "Sorry, I can follow, protect, stay, gather wood, mine, build, find food, give items or tell you my status.";
            final String text = reply;
            MarvelServer.get().later(l, 10 + l.getRandom().nextInt(20), () -> b.say(l, text));
        }
    }

    static String intentOf(String m) {
        if (m.matches(".*\\b(follow|come with|come here|over here)\\b.*")) return "follow";
        if (m.matches(".*\\b(protect|guard|defend|help me|save me|cover me)\\b.*")) return "protect";
        if (m.matches(".*\\b(stay|wait|stop|hold on|halt)\\b.*")) return "stay";
        if (m.matches(".*\\b(wood|chop|logs?|trees?)\\b.*") && !m.contains("give")) return "gather_wood";
        if (m.matches(".*\\b(mine|mining|stone|cobble)\\b.*") && !m.contains("give")) return "mine";
        if (m.matches(".*\\b(build|house|shelter|base|cabin)\\b.*")) return "build";
        if (m.matches(".*\\b(hungry|hunt|find food|get food|farm)\\b.*")) return "food";
        if (m.matches(".*\\b(status|what are you doing|how are you|report|inventory)\\b.*")) return "status";
        if (m.matches(".*\\b(free|your own thing|dismissed|carry on|cancel)\\b.*")) return "cancel";
        return null;
    }

    private static String greeting(String m, CharacterProfile c, ServerPlayer p) {
        if (!m.matches(".*\\b(hi|hello|hey|yo|sup|morning|thanks|thank you)\\b.*")) return null;
        var r = c.relation(AiBrain.key(p));
        if (m.contains("thank")) { c.bond(AiBrain.key(p), 2, System.currentTimeMillis()); return "Anytime, " + p.getName().getString() + "."; }
        return switch (r.type) {
            case "best_friend" -> "Hey, " + p.getName().getString() + "! Always good to see you.";
            case "friend", "ally", "teammate" -> "Hi " + p.getName().getString() + ". What's the plan?";
            case "rival", "enemy" -> "Oh. It's you.";
            default -> "Hello, " + p.getName().getString() + ".";
        };
    }

    // ------------------------------------------------------------------ character creator

    /** Validates a Character Creator submission. Returns null if valid, else the problem. */
    public static String validate(CharacterProfile c) {
        if (c.name == null || c.name.isBlank() || c.name.length() > 32) return "Name must be 1-32 characters";
        if (!c.name.matches("[\\p{L}0-9 '._-]+")) return "Name contains unsupported characters";
        if (c.voice != null && c.voice.consentRecorded) return "Voice cloning is not available: only the built-in device voices are used";
        for (String p : c.startingPowers) if (MarvelData.get().power(p) == null) return "Unknown power " + p;
        return null;
    }

    public String addCharacter(ServerLevel l, ServerPlayer host, CharacterProfile c, boolean spawnNow) {
        c.migrate();
        String err = validate(c);
        if (err != null) return err;
        if (c.id == null || c.id.isBlank()) c.id = c.name.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_") + "-" + UUID.randomUUID().toString().substring(0, 4);
        Collection.record(c, universe == null ? "" : universe.info.name, System.currentTimeMillis());
        Collection.saveCreated(c);
        if (!spawnNow) return null;
        if (universe == null) return "No universe loaded";
        if (living(l).size() >= 5) return "Five AI players are already active (the V0.1.1 limit)";
        c.universeId = universe.info.id;
        c.relation(AiBrain.key(host)).type = c.relationToUser;
        c.relation(AiBrain.key(host)).affinity = 30;
        characters.put(c.id, c);
        spawn(l, c, around(l, host.blockPosition(), l.getRandom().nextInt(5)));
        MarvelServer.get().history("join", c.displayName() + " was created and joined the world", List.of(c.id));
        saveAll();
        return null;
    }

    /**
     * Adds a group of native characters (e.g. the original cast of another universe, from the
     * Multiverse addon) and spawns them around a position in the given level. Their starting
     * powers are a recorded preset grant. Does not add them to the player's created characters.
     * Returns the characters that were spawned (at most five living AI players per level).
     */
    public List<CharacterProfile> addNatives(ServerLevel l, ServerPlayer host, List<CharacterProfile> cast, BlockPos center, String origin) {
        List<CharacterProfile> out = new ArrayList<>();
        if (universe == null) return out;
        MarvelServer ms = MarvelServer.get();
        long now = System.currentTimeMillis();
        int i = 0;
        for (CharacterProfile c : cast) {
            if (living(l).size() >= 5) break;
            c.migrate();
            if (validate(c) != null) continue;
            if (characters.containsKey(c.id)) continue; // already lives in this world
            c.universeId = universe.info.id;
            c.origin = origin;
            c.pathChosen = !"neutral".equals(c.alignment);
            for (CharacterProfile o : cast) if (o != c) {
                CharacterProfile.Relationship r = c.relation(o.id);
                boolean rivals = !c.alignment.equals(o.alignment) && !"neutral".equals(c.alignment) && !"neutral".equals(o.alignment);
                r.type = rivals ? "rival" : c.alignment.equals(o.alignment) ? "teammate" : "acquaintance";
                r.affinity = rivals ? -25 : c.alignment.equals(o.alignment) ? 25 : 0;
            }
            if (host != null) {
                c.relation(AiBrain.key(host)).type = "acquaintance";
                c.relation(AiBrain.key(host)).affinity = "villain".equals(c.alignment) ? -10 : 5;
            }
            characters.put(c.id, c);
            PowerProfile pp = ms.universe().profile("ai-" + c.id, c.displayName());
            for (String pw : c.startingPowers) {
                if (pp.unlocked.add(pw)) pp.earnings.add(new PowerProfile.Earning(l.getGameTime(), "native power " + pw + " (" + origin + ")", 0));
                var def = MarvelData.get().power(pw);
                if (def != null && def.active() && !pp.wheel.contains(pw)) pp.wheel.add(pw);
                if (def != null && def.passive()) pp.enabled.add(pw);
            }
            spawn(l, c, around(l, center, i++));
            ms.history("native", c.displayName() + " (" + origin + ") appeared", List.of(c.id));
            Collection.record(c, origin, now);
            out.add(c);
        }
        saveAll();
        return out;
    }

    /** CollectionDNA (early foundation): every character created or met, kept across worlds. */
    public static final class Collection {
        public static final class Entry {
            public String id, name, hero, skin;
            public List<String> universes = new ArrayList<>();
            public long firstSeen, lastSeen;
            public int deaths, mobsKilled, blocksMined, blocksPlaced;
            public boolean inspiredByRealPerson;
        }
        static Path file() { return FabricLoader.getInstance().getGameDir().resolve("zmf-ai").resolve("collection.json"); }
        static Path createdDir() { return FabricLoader.getInstance().getGameDir().resolve("zmf-ai").resolve("characters"); }

        public static synchronized Map<String, Entry> load() {
            Map<String, Entry> m = Universe.readJson(file(), new TypeToken<LinkedHashMap<String, Entry>>() {}.getType());
            return m == null ? new LinkedHashMap<>() : m;
        }
        public static synchronized void record(CharacterProfile c, String universe, long now) {
            Map<String, Entry> m = load();
            Entry e = m.computeIfAbsent(c.id, k -> new Entry());
            e.id = c.id; e.name = c.displayName(); e.hero = c.heroIdentity; e.skin = c.skin; e.inspiredByRealPerson = c.inspiredByRealPerson;
            if (e.firstSeen == 0) e.firstSeen = now;
            e.lastSeen = now;
            if (universe != null && !universe.isEmpty() && !e.universes.contains(universe)) e.universes.add(universe);
            e.deaths = c.stats.deaths; e.mobsKilled = c.stats.mobsKilled; e.blocksMined = c.stats.blocksMined; e.blocksPlaced = c.stats.blocksPlaced;
            Universe.writeJson(file(), m);
        }
        public static void saveCreated(CharacterProfile c) {
            Universe.writeJson(createdDir().resolve(Universe.safe(c.id) + ".json"), c);
            record(c, "", System.currentTimeMillis()); // created characters join the collection before their first universe
        }
        public static List<CharacterProfile> created() {
            List<CharacterProfile> out = new ArrayList<>();
            if (!Files.isDirectory(createdDir())) return out;
            try (var s = Files.list(createdDir())) {
                for (Path p : (Iterable<Path>) s::iterator) {
                    CharacterProfile c = Universe.readJson(p, CharacterProfile.class);
                    if (c != null) { c.migrate(); out.add(c); }
                }
            } catch (IOException ignored) { }
            return out;
        }
    }

    public void updateCollection() {
        String u = universe == null ? "" : universe.info.name;
        for (CharacterProfile c : characters.values()) Collection.record(c, u, System.currentTimeMillis());
    }
}
